package studio.otherstuff.ambulando.linux.core.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import studio.otherstuff.ambulando.core.crypto.IdentityError
import studio.otherstuff.ambulando.core.crypto.IdentityService
import studio.otherstuff.ambulando.core.crypto.SessionKey
import studio.otherstuff.ambulando.core.crypto.SessionKeyStore
import studio.otherstuff.ambulando.core.crypto.VaultSecretStore
import studio.otherstuff.ambulando.core.nostr.Bech32
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.core.sample.SampleHosts
import studio.otherstuff.ambulando.core.sample.SampleIds
import studio.otherstuff.ambulando.core.sample.SampleTower
import java.io.File
import java.security.SecureRandom
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Linux session over Android `core`, against Android's in-process
 * SampleTower. Every request is NIP-98 signed and checked by the fixture, the
 * stores are real SQLite partitions and the outbox, event stream and identity
 * vault are Android's own. Only the network and the desktop keyring are
 * replaced. This is simulated evidence, never a live NStack result.
 */
class LinuxSessionTest {
    @get:Rule val temp = TemporaryFolder()

    private lateinit var data: File
    private lateinit var tower: SampleTower
    private lateinit var keyring: MemoryKeyring
    private lateinit var nsec: String
    private lateinit var npub: String
    private val scopes = mutableListOf<CoroutineScope>()
    private val sessions = mutableListOf<LinuxSession>()

    @Before fun setUp() {
        data = temp.newFolder("data")
        tower = SampleTower(temp.newFolder("tower"))
        keyring = MemoryKeyring()
        // A throwaway key for this run only.
        val secret = ByteArray(32)
        val random = SecureRandom()
        do { random.nextBytes(secret) } while (!NostrKeys.isValidSecret(secret))
        nsec = Bech32.encode("nsec", secret)
        npub = NostrKeys.npub(NostrKeys.publicKeyHex(secret))!!
        secret.fill(0)
        tower.prepare(npub)
    }

    @After fun tearDown(): Unit = runBlocking {
        sessions.forEach { runCatching { it.close() } }
        scopes.forEach { it.cancel() }
    }

    private fun session(store: MemoryKeyring = keyring): LinuxSession {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
        val identity = IdentityService(File(File(data, "identity"), "vault.json"), store.vault, null, store.session)
        val env = SessionEnvironment(data, identity, tower, tower.events, mainDispatcher = Dispatchers.Default)
        return LinuxSession(env, scope).also { sessions += it; it.start() }
    }

    private suspend fun LinuxSession.restart(): LinuxSession {
        close(); sessions.remove(this)
        return session()
    }

    private fun LinuxSession.await(what: String, millis: Long = 20_000, check: (SessionState) -> Boolean): SessionState = runBlocking {
        try {
            withTimeout(millis) {
                while (!check(state.value)) delay(20)
                state.value
            }
        } catch (e: Exception) {
            throw AssertionError("Timed out waiting for $what; state was ${state.value}", e)
        }
    }

    private val studioBoundary: (SessionState) -> String? = { s -> s.workspaces.firstOrNull { it.workspaceId == SampleIds.STUDIO }?.id }

    /** Signs in, connects and opens the Studio workspace and its General channel. */
    private fun signedInAtGeneral(): LinuxSession {
        val s = session()
        s.await("no identity") { it.identity == IdentityView.None }
        s.importIdentity(nsec, "4826", "4826")
        s.await("unlocked") { it.identity == IdentityView.Unlocked(npub) }
        s.connect(SampleHosts.ORIGIN)
        val connected = s.await("workspace list") { it.connect is ConnectView.Connected && studioBoundary(it) != null }
        s.openWorkspace(studioBoundary(connected)!!)
        s.await("navigation") { it.navigation.channel(SampleIds.GENERAL) != null }
        s.openChannel(SampleIds.GENERAL)
        s.await("general messages") { it.chat?.channelId == SampleIds.GENERAL && it.conversation.loaded && it.conversation.messages.isNotEmpty() }
        return s
    }

    @Test fun signInConnectsListsWorkspacesAndShowsChannels() {
        val s = signedInAtGeneral()
        val state = s.state.value
        assertEquals(setOf(SampleIds.STUDIO, SampleIds.LAB), state.workspaces.map { it.workspaceId }.toSet())
        assertEquals(studioBoundary(state), state.activeWorkspaceId)
        assertTrue(state.navigation.groups.isNotEmpty())
        assertTrue(state.navigation.groups.flatMap { it.channels }.any { it.id == SampleIds.DESIGN })
        // The key went to the keyring as a vault secret and a session; the vault file holds only the sealed key.
        assertNotNull(keyring.vaultSecret)
        assertNotNull(keyring.sessionKey)
        val vault = File(File(data, "identity"), "vault.json").readText()
        assertFalse(vault.contains(nsec))
    }

    @Test fun sendGoesThroughTheOutboxToTheServerAndLiveMessagesArrive() {
        val s = signedInAtGeneral()
        s.updateDraft("Hello from Linux")
        s.await("draft") { it.draft == "Hello from Linux" }
        s.send()
        s.await("sent message") { st -> st.draft.isEmpty() && st.conversation.pending.isEmpty() && st.conversation.messages.any { it.mine && it.body == "Hello from Linux" } }
        assertTrue("Hello from Linux" in tower.messageBodies(SampleIds.STUDIO))

        tower.postAsMember(SampleIds.GENERAL, "A live message from Ana")
        val live = s.await("live message") { st -> st.conversation.messages.any { it.body == "A live message from Ana" } }
        assertFalse(live.conversation.messages.first { it.body == "A live message from Ana" }.mine)
    }

    @Test fun aRejectedSendIsKeptUntilThePersonRemovesIt() {
        val s = signedInAtGeneral()
        tower.rejectNextSend = true
        s.updateDraft("Refused once")
        s.send()
        val failed = s.await("failed send") { st -> st.conversation.pending.any { it.state == PendingState.Failed } }
        val item = failed.conversation.pending.single()
        assertEquals("Refused once", item.body)
        // Its signed request may have reached the server, so it is not silently turned back into a draft.
        s.editPending(item.id)
        s.await("kept") { it.notice == "This message may already be sending or delivered. The saved send is kept." }
        assertEquals(1, s.state.value.conversation.pending.size)
        s.removePending(item.id)
        s.await("removed") { it.conversation.pending.isEmpty() }
        assertFalse("Refused once" in tower.messageBodies(SampleIds.STUDIO))
    }

    @Test fun aSendMadeOfflineStaysQueuedAndRefreshDeliversIt() {
        val s = signedInAtGeneral()
        tower.offline = true
        s.updateDraft("Written offline")
        s.send()
        s.await("queued while offline") { st -> st.draft.isEmpty() && st.conversation.pending.any { it.body == "Written offline" } }
        assertFalse("Written offline" in tower.messageBodies(SampleIds.STUDIO))
        tower.offline = false
        s.refresh()
        s.await("delivered after refresh") { st -> st.conversation.pending.isEmpty() && st.conversation.messages.any { it.mine && it.body == "Written offline" } }
        assertTrue("Written offline" in tower.messageBodies(SampleIds.STUDIO))
    }

    @Test fun threadsOpenAndReplyInPlace() {
        val s = signedInAtGeneral()
        val root = s.await("thread with replies") { st -> st.conversation.messages.any { it.replyCount > 0 } }
            .conversation.messages.first { it.replyCount > 0 }
        s.openThread(root.threadId!!)
        s.await("thread messages") { st -> st.chat?.threadId == root.threadId && st.conversation.loaded && st.conversation.messages.size > 1 }
        s.updateDraft("Reply from Linux")
        s.send()
        s.await("reply") { st -> st.conversation.messages.any { it.mine && it.body == "Reply from Linux" } }
        s.closeThread()
        s.await("channel again") { st -> st.chat?.threadId == null && st.conversation.loaded }
    }

    @Test fun restartRestoresTheSessionWorkspaceAndOffersTheConversation(): Unit = runBlocking {
        val s = signedInAtGeneral()
        s.updateDraft("Unsent words")
        delay(LinuxSession.DRAFT_SAVE_DELAY_MILLIS + 400)

        val again = s.restart()
        val restored = again.await("restored") { it.identity == IdentityView.Unlocked(npub) && it.activeWorkspaceId != null && it.resume != null }
        // Mac startup: Home with an offer, not the conversation reopened.
        assertNull(restored.chat)
        assertEquals(SampleIds.GENERAL, restored.resume!!.channelId)
        // Cached channels are shown from the local partition.
        assertNotNull(restored.navigation.channel(SampleIds.GENERAL))
        again.resume()
        val resumed = again.await("resumed") { it.chat?.channelId == SampleIds.GENERAL && it.conversation.loaded }
        assertEquals("Unsent words", resumed.draft)
        assertTrue(resumed.conversation.messages.isNotEmpty())
    }

    @Test fun lockRevokesTheSessionSoRestartNeedsThePin(): Unit = runBlocking {
        val s = signedInAtGeneral()
        s.lock()
        s.await("locked") { it.identity == IdentityView.Locked(npub) }
        assertNull(keyring.sessionKey)

        val again = s.restart()
        again.await("locked after restart") { it.identity == IdentityView.Locked(npub) }
        again.unlock("0000")
        val refused = again.await("wrong PIN") { it.notice != null && !it.working }
        assertEquals(IdentityError.InvalidVault.message, refused.notice)
        again.unlock("4826")
        again.await("unlocked") { it.identity == IdentityView.Unlocked(npub) && it.activeWorkspaceId != null }
        assertNotNull(keyring.sessionKey)
    }

    @Test fun withoutAKeyringNothingIsStoredAndTheIdentityIsNotCreated() {
        val broken = MemoryKeyring(available = false)
        val s = session(broken)
        s.await("no identity") { it.identity == IdentityView.None }
        s.importIdentity(nsec, "4826", "4826")
        val refused = s.await("refused") { it.notice != null && !it.working }
        assertEquals(IdentityError.KeychainUnavailable.message, refused.notice)
        assertIs<IdentityView.None>(refused.identity)
        assertFalse(File(File(data, "identity"), "vault.json").exists())
    }

    @Test fun mismatchedPinsAreRefusedBeforeAnythingIsWritten() {
        val s = session()
        s.await("no identity") { it.identity == IdentityView.None }
        s.importIdentity(nsec, "4826", "4827")
        s.await("refused") { it.notice == "The PINs do not match." }
        assertNull(keyring.vaultSecret)
    }

    /** The desktop keyring, in memory. [available] false behaves like a missing Secret Service. */
    class MemoryKeyring(private val available: Boolean = true) {
        @Volatile var vaultSecret: ByteArray? = null
        @Volatile var sessionKey: SessionKey? = null

        val vault = object : VaultSecretStore {
            override fun read(): ByteArray? {
                if (!available) throw IdentityError.KeychainUnavailable
                return vaultSecret?.copyOf()
            }
            override fun write(data: ByteArray) {
                if (!available) throw IdentityError.KeychainUnavailable
                vaultSecret = data.copyOf()
            }
        }

        val session = object : SessionKeyStore {
            override fun read(): SessionKey? = if (available) sessionKey else null
            override fun write(key: SessionKey) {
                if (!available) throw IdentityError.KeychainUnavailable
                // Stored as bytes, as the real keyring does; the caller clears its own copy.
                sessionKey = SessionKey.decode(key.encode())
            }
            override fun delete() { sessionKey = null }
        }
    }
}

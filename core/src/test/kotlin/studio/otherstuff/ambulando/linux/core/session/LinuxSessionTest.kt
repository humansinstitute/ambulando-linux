package studio.otherstuff.ambulando.linux.core.session

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
import studio.otherstuff.ambulando.core.store.OutboxState
import studio.otherstuff.ambulando.core.transport.HttpRequest
import studio.otherstuff.ambulando.core.transport.HttpResponse
import studio.otherstuff.ambulando.core.transport.HttpTransport
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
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
    private lateinit var network: StallingTransport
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
        network = StallingTransport(tower)
    }

    @After fun tearDown(): Unit = runBlocking {
        sessions.forEach { runCatching { it.close() } }
        scopes.forEach { it.cancel() }
    }

    private fun session(store: MemoryKeyring = keyring): LinuxSession {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
        val identity = IdentityService(File(File(data, "identity"), "vault.json"), store.vault, null, store.session)
        val env = SessionEnvironment(data, identity, network, tower.events, mainDispatcher = Dispatchers.Default)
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
        // Quit at once: the background revocation still completes before the app closes.
        val again = s.restart()
        assertNull(keyring.sessionKey)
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

    /** What a locked session may hold: the identity and keyring status only. */
    private fun assertSealed(state: SessionState) {
        assertEquals(IdentityView.Locked(npub), state.identity)
        assertTrue(state.workspaces.isEmpty(), "workspaces while locked: ${state.workspaces}")
        assertTrue(state.connections.isEmpty())
        assertNull(state.activeWorkspaceId)
        assertTrue(state.navigation.groups.isEmpty(), "channels while locked: ${state.navigation}")
        assertNull(state.chat)
        assertTrue(state.conversation.messages.isEmpty() && state.conversation.pending.isEmpty(), "messages while locked")
        assertEquals("", state.draft)
        assertNull(state.resume)
        assertEquals(ConnectView.Idle, state.connect)
        assertFalse(state.working)
    }

    /** Review 2, findings 2 and 3: Lock is immediate even behind a stalled request, and nothing arrives after it. */
    @Test fun lockIsImmediateWhileTheNetworkIsStalledAndLateResultsAreDiscarded(): Unit = runBlocking {
        val s = signedInAtGeneral()
        network.stall()
        // A command that waits on the network while holding the command lane.
        s.connect(SampleHosts.ORIGIN)
        withTimeout(10_000) { while (network.stalledRequests.get() == 0) delay(10) }
        delay(100)

        val started = System.nanoTime()
        s.lock()
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000
        // Sealed before lock() returned, although the stalled request ignores cancellation.
        assertSealed(s.state.value)
        assertTrue(elapsedMillis < 1_000, "lock took $elapsedMillis ms")
        // The identity itself is locked in the background, without waiting for the network.
        withTimeout(10_000) { while (keyring.sessionKey != null) delay(10) }

        // Locked: the sidebar's channel command and the composer do nothing.
        s.openChannel(SampleIds.DESIGN)
        s.updateDraft("typed while locked")
        delay(300)
        assertSealed(s.state.value)

        // The stalled request finishes late: its result is not published.
        network.release()
        delay(1_000)
        assertSealed(s.state.value)

        s.unlock("4826")
        val back = s.await("unlocked at General") { it.identity == IdentityView.Unlocked(npub) && it.chat?.channelId == SampleIds.GENERAL && it.conversation.loaded }
        assertTrue(back.workspaces.isNotEmpty())
    }

    /** Review 2, finding 1 and 4: unlock returns to the open conversation, live, with the draft typed just before Lock. */
    @Test fun unlockReturnsToTheLiveConversationWithTheDraftTypedBeforeLock(): Unit = runBlocking {
        val s = signedInAtGeneral()
        s.updateDraft("typed just before lock")
        s.lock()
        assertSealed(s.state.value)
        withTimeout(10_000) { while (keyring.sessionKey != null) delay(10) }
        tower.postAsMember(SampleIds.GENERAL, "Posted while locked")

        s.unlock("4826")
        val back = s.await("returned to General") { it.identity == IdentityView.Unlocked(npub) && it.chat?.channelId == SampleIds.GENERAL && it.conversation.loaded }
        assertNull(back.resume)
        s.await("draft kept across lock") { it.draft == "typed just before lock" }
        s.await("caught up while locked") { st -> st.conversation.messages.any { it.body == "Posted while locked" } }

        // The conversation is live again: someone else's message and our own send both appear without reopening it.
        tower.postAsMember(SampleIds.GENERAL, "Posted after unlock")
        s.await("live after unlock") { st -> st.conversation.messages.any { it.body == "Posted after unlock" } }
        s.updateDraft("Sent after unlock")
        s.await("draft") { it.draft == "Sent after unlock" }
        s.send()
        s.await("own send shown") { st -> st.conversation.pending.isEmpty() && st.conversation.messages.any { it.mine && it.body == "Sent after unlock" } }
        assertEquals(1, tower.messageBodies(SampleIds.STUDIO).count { it == "Sent after unlock" })
    }

    /** Lock in a thread: unlock reopens the thread, not its channel. */
    @Test fun unlockReturnsToTheOpenThread() {
        val s = signedInAtGeneral()
        val root = s.await("thread with replies") { st -> st.conversation.messages.any { it.replyCount > 0 } }
            .conversation.messages.first { it.replyCount > 0 }
        s.openThread(root.threadId!!)
        s.await("thread open") { st -> st.chat?.threadId == root.threadId && st.conversation.loaded }
        s.lock()
        assertSealed(s.state.value)
        s.unlock("4826")
        s.await("thread again") { st -> st.unlocked && st.chat?.threadId == root.threadId && st.conversation.loaded && st.conversation.messages.size > 1 }
    }

    /** Review 2, finding 4: text typed less than the save delay before a switch is kept with its own conversation. */
    @Test fun aDraftTypedJustBeforeAChannelSwitchIsKeptWithItsChannel(): Unit = runBlocking {
        val s = signedInAtGeneral()
        val general = s.state.value.chat!!
        s.updateDraft("quick words for General")
        s.openChannel(SampleIds.DESIGN)
        s.await("Design open") { it.chat?.channelId == SampleIds.DESIGN && it.conversation.loaded }
        assertEquals("", s.state.value.draft)
        // A keystroke still on its way from General's composer lands on General, not on Design.
        s.updateDraft("quick words for General!", typedIn = general)
        assertEquals("", s.state.value.draft)
        s.updateDraft("design note")
        s.openChannel(SampleIds.GENERAL)
        s.await("General again with its draft") { it.chat?.channelId == SampleIds.GENERAL && it.draft == "quick words for General!" }
        s.openChannel(SampleIds.DESIGN)
        s.await("Design again with its draft") { it.chat?.channelId == SampleIds.DESIGN && it.draft == "design note" }
    }

    /** Review 2, finding 5: a message queued offline and restored after restart says it is waiting to send. */
    @Test fun aSendQueuedOfflineSaysWaitingToSendAfterRestart(): Unit = runBlocking {
        val s = signedInAtGeneral()
        tower.offline = true
        s.updateDraft("Queued across restart")
        s.send()
        s.await("queued") { st -> st.conversation.pending.any { it.body == "Queued across restart" } }
        val again = s.restart()
        again.await("restored") { it.unlocked && it.resume != null }
        again.resume()
        val restored = again.await("still queued") { st -> st.chat?.channelId == SampleIds.GENERAL && st.conversation.pending.any { it.body == "Queued across restart" } }
        val item = restored.conversation.pending.single { it.body == "Queued across restart" }
        assertTrue(item.state != PendingState.Failed, "offline is not a refusal: $item")
        tower.offline = false
        again.refresh()
        again.await("delivered") { st -> st.conversation.pending.isEmpty() && st.conversation.messages.any { it.mine && it.body == "Queued across restart" } }
        assertEquals(1, tower.messageBodies(SampleIds.STUDIO).count { it == "Queued across restart" })
    }

    @Test fun anItemWaitingForItsSignatureIsDescribedAsWaitingToSend() {
        assertEquals(PendingState.Waiting, LinuxSession.pendingState(OutboxState.AWAITING_SIGNATURE))
        assertEquals(PendingState.Waiting, LinuxSession.pendingState(OutboxState.QUEUED))
        assertEquals(PendingState.Retrying, LinuxSession.pendingState(OutboxState.RETRYING))
        assertEquals(PendingState.Failed, LinuxSession.pendingState(OutboxState.FAILED))
    }

    /**
     * The network, with a switch that stalls requests. A stalled request
     * ignores cancellation (the worst case for Lock) until [release].
     */
    class StallingTransport(private val inner: HttpTransport) : HttpTransport {
        @Volatile private var gate: CompletableDeferred<Unit>? = null
        val stalledRequests = AtomicInteger()

        fun stall() { gate = CompletableDeferred() }
        fun release() { gate?.complete(Unit); gate = null }

        override suspend fun send(request: HttpRequest): HttpResponse {
            gate?.let { waiting ->
                stalledRequests.incrementAndGet()
                withContext(NonCancellable) { waiting.await() }
            }
            return inner.send(request)
        }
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

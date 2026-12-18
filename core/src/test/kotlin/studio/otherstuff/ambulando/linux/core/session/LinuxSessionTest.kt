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
import studio.otherstuff.ambulando.core.store.setState
import studio.otherstuff.ambulando.core.store.state
import studio.otherstuff.ambulando.linux.core.workspace.TabKey
import studio.otherstuff.ambulando.linux.core.workspace.WorkspaceLayout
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

    @Test fun inboxPreviewsShowTheFirstLineAndMarkMoreText() {
        assertEquals("## Build checklist…", LinuxSession.firstLine("## Build checklist\n@Ana the **native** pass\n1. Open"))
        assertEquals("Ship it", LinuxSession.firstLine("\n  Ship it  \n\n"))
        assertEquals("", LinuxSession.firstLine(""))
    }

    @Test fun theInboxListsConversationsFromTheLocalStoreAndFollowsNewMessages() {
        val s = signedInAtGeneral()
        val root = s.rootWithReplies()
        val listed = s.await("inbox") { st -> st.inbox.loaded && st.inbox.rows.any { it.threadId == root.threadId } }
        val row = listed.inbox.rows.first { it.threadId == root.threadId }
        assertEquals(SampleIds.GENERAL, row.channelId)
        assertTrue(row.replyCount > 0)
        assertTrue(row.participants.isNotEmpty())
        // Names come from the people directory; no key material is shown.
        assertTrue(row.participants.none { it.startsWith("nsec") })
        // Newest first.
        assertEquals(listed.inbox.rows.map { it.latestAt }.sortedDescending(), listed.inbox.rows.map { it.latestAt })

        tower.postAsMember(SampleIds.GENERAL, "Inbox follows this message")
        s.await("new conversation in the inbox") { st -> st.inbox.rows.firstOrNull()?.let { "Inbox follows this message" in it.excerpt || "Inbox follows this message" in it.title } == true }
    }

    @Test fun conversationSearchCoversDownloadedHistoryAndEndsWithABlankQuery() {
        val s = signedInAtGeneral()
        tower.postAsMember(SampleIds.GENERAL, "Searchable pelican sentence")
        s.await("posted") { st -> st.conversation.messages.any { it.body == "Searchable pelican sentence" } }
        s.searchConversations("pelican")
        val found = s.await("search result") { st -> st.inboxSearch?.let { it.query == "pelican" && it.loaded && it.rows.isNotEmpty() } == true }
        assertNull(found.inboxSearch?.problem)
        s.searchConversations("zzqx-no-such-words")
        s.await("no matches") { st -> st.inboxSearch?.let { it.query == "zzqx-no-such-words" && it.loaded && it.rows.isEmpty() } == true }
        s.searchConversations("")
        s.await("search ended") { it.inboxSearch == null }
    }

    @Test fun openConversationThreadBringsTheChannelForwardWithTheThreadOverIt() {
        val s = signedInAtGeneral()
        val root = s.rootWithReplies()
        s.openChannel(SampleIds.DESIGN)
        s.await("design") { it.chat?.channelId == SampleIds.DESIGN }
        s.openConversationThread(SampleIds.GENERAL, root.threadId)
        val opened = s.await("thread over general") { st -> st.chat?.channelId == SampleIds.GENERAL && st.panel?.target?.threadId == root.threadId }
        assertNull(opened.chat?.threadId, "the channel is in front; the thread is over it")
        s.closeThreadPanel()
        s.await("closed") { it.panel == null }
        // A channel post without a thread opens its channel.
        s.openConversationThread(SampleIds.DESIGN, null)
        s.await("design again") { st -> st.chat?.channelId == SampleIds.DESIGN && st.panel == null }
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
        assertTrue(state.tabs.isEmpty(), "tabs while locked: ${state.tabs}")
        assertNull(state.panel, "thread panel while locked")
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

    // MARK: M2 desktop workspace: tabs and the thread panel

    private fun SessionState.tabKeys() = tabs.map { it.key }
    private val generalTab = TabKey(SampleIds.GENERAL, null)
    private val designTab = TabKey(SampleIds.DESIGN, null)

    private fun LinuxSession.rootWithReplies(): MessageView =
        await("thread with replies") { st -> st.chat?.threadId == null && st.conversation.messages.any { it.replyCount > 0 } }
            .conversation.messages.first { it.replyCount > 0 }

    @Test fun tabsOpenSwitchMoveAndCloseWithADraftPerConversation() {
        val s = signedInAtGeneral()
        assertEquals(listOf(generalTab), s.state.value.tabKeys())
        assertTrue(s.state.value.tabs.single().active)

        s.openChannel(SampleIds.DESIGN, newTab = true)
        s.await("Design in a new tab") { it.chat?.channelId == SampleIds.DESIGN && it.conversation.loaded && it.tabKeys() == listOf(generalTab, designTab) }
        s.updateDraft("design words")
        s.selectTab(generalTab)
        val general = s.await("General in front") { it.chat?.channelId == SampleIds.GENERAL && it.conversation.loaded }
        assertEquals("", general.draft)
        assertEquals(listOf(true, false), general.tabs.map { it.active })
        // Only the conversation in front is shown: none of Design's state leaked into it.
        assertTrue(general.conversation.messages.isNotEmpty())

        s.selectTabNumber(2)
        s.await("Design again with its draft") { it.chat?.channelId == SampleIds.DESIGN && it.draft == "design words" }
        s.nextTab()
        s.await("wraps to General") { it.chat?.channelId == SampleIds.GENERAL }
        s.previousTab()
        s.await("back to Design") { it.chat?.channelId == SampleIds.DESIGN }

        s.moveTab(-1)
        s.await("Design moved left") { it.tabKeys() == listOf(designTab, generalTab) && it.tabs.first().active }

        // Opening a channel that already has a tab brings that tab forward rather than duplicating it.
        s.openChannel(SampleIds.GENERAL, newTab = true)
        s.await("existing General tab") { it.chat?.channelId == SampleIds.GENERAL && it.tabKeys() == listOf(designTab, generalTab) }

        s.closeTab()
        val closed = s.await("General closed") { it.tabKeys() == listOf(designTab) && it.chat?.channelId == SampleIds.DESIGN }
        assertEquals("design words", closed.draft)
        s.closeTab()
        val none = s.await("no tabs") { it.tabs.isEmpty() && it.chat == null }
        assertEquals("", none.draft)
        assertTrue(none.conversation.messages.isEmpty())
    }

    @Test fun theThreadPanelShowsBesideTheChannelWithItsOwnDraftAndSends(): Unit = runBlocking {
        val s = signedInAtGeneral()
        val root = s.rootWithReplies()
        s.openThreadPanel(root.threadId!!)
        val opened = s.await("thread beside General") { st ->
            st.chat?.channelId == SampleIds.GENERAL && st.chat?.threadId == null &&
                st.panel?.target?.threadId == root.threadId && st.panel!!.conversation.loaded && st.panel!!.conversation.messages.size > 1
        }
        assertTrue(opened.conversation.messages.isNotEmpty(), "the channel stays in front")
        assertTrue(opened.tabs.single().hasPanel)

        // Each composer keeps its own conversation's draft.
        s.updateDraft("channel words", opened.chat)
        s.updateDraft("thread words", opened.panel!!.target)
        s.await("both drafts") { it.draft == "channel words" && it.panel?.draft == "thread words" }

        s.send(opened.panel!!.target)
        s.await("reply in the panel") { st -> st.panel?.conversation?.messages?.any { it.mine && it.body == "thread words" } == true && st.panel?.draft == "" }
        assertEquals("channel words", s.state.value.draft)
        assertTrue("thread words" in tower.messageBodies(SampleIds.STUDIO))
        assertFalse("channel words" in tower.messageBodies(SampleIds.STUDIO))

        // The panel's thread opens in a tab of its own; the channel tab keeps no panel.
        s.openPanelThreadInTab()
        val inTab = s.await("thread tab") { it.chat?.threadId == root.threadId && it.panel == null && it.tabs.size == 2 }
        assertEquals(listOf(generalTab, TabKey(SampleIds.GENERAL, root.threadId)), inTab.tabKeys())
        assertFalse(inTab.tabs.first().hasPanel)
        s.selectTab(generalTab)
        val back = s.await("General without a panel") { it.chat?.channelId == SampleIds.GENERAL && it.chat?.threadId == null && it.conversation.loaded }
        assertNull(back.panel)
        assertEquals("channel words", back.draft)

        s.openThreadPanel(root.threadId!!)
        s.await("panel again") { it.panel?.target?.threadId == root.threadId }
        s.closeThreadPanel()
        s.await("panel closed") { it.panel == null && !it.tabs.single { t -> t.key == generalTab }.hasPanel }
    }

    @Test fun lockClosesTabsAndThePanelAndUnlockRestoresThemWithDrafts() {
        val s = signedInAtGeneral()
        s.openChannel(SampleIds.DESIGN, newTab = true)
        s.await("Design tab") { it.chat?.channelId == SampleIds.DESIGN && it.tabs.size == 2 }
        s.selectTab(generalTab)
        s.await("General") { it.chat?.channelId == SampleIds.GENERAL && it.conversation.loaded }
        val root = s.rootWithReplies()
        s.openThreadPanel(root.threadId!!)
        val opened = s.await("panel") { it.panel?.conversation?.loaded == true }
        // Typed in the panel just before Lock: no time for the debounce.
        s.updateDraft("panel words before lock", opened.panel!!.target)
        s.lock()
        assertSealed(s.state.value)
        s.await("locked") { it.identity == IdentityView.Locked(npub) }
        assertSealed(s.state.value)
        s.unlock("4826")
        val back = s.await("tabs and panel back") { st ->
            st.unlocked && st.chat?.channelId == SampleIds.GENERAL && st.tabKeys() == listOf(generalTab, designTab) &&
                st.panel?.target?.threadId == root.threadId && st.panel!!.conversation.loaded
        }
        assertEquals("panel words before lock", back.panel!!.draft)
        assertTrue(back.tabs.first().active)
        // Live again after unlock, in the channel in front.
        tower.postAsMember(SampleIds.GENERAL, "Live beside the panel")
        s.await("live after unlock") { st -> st.conversation.messages.any { it.body == "Live beside the panel" } }
    }

    @Test fun restartRestoresTheTabsFromTheWorkspacePartition(): Unit = runBlocking {
        val s = signedInAtGeneral()
        s.openChannel(SampleIds.DESIGN, newTab = true)
        s.await("Design tab") { it.chat?.channelId == SampleIds.DESIGN && it.tabs.size == 2 }
        val again = s.restart()
        // Cold start: Home with the conversation offered (Mac startup), and the tabs already listed.
        val restored = again.await("tabs restored") { it.unlocked && it.tabKeys() == listOf(generalTab, designTab) && it.resume != null }
        assertNull(restored.chat)
        assertTrue(restored.tabs.none { it.active })
        again.resume()
        again.await("Design resumed in its tab") { st -> st.chat?.channelId == SampleIds.DESIGN && st.tabs.single { it.active }.key == designTab }
    }

    @Test fun eachWorkspaceKeepsItsOwnTabsAndNothingCrossesOnASwitch() {
        val s = signedInAtGeneral()
        s.openChannel(SampleIds.DESIGN, newTab = true)
        s.await("Design tab") { it.chat?.channelId == SampleIds.DESIGN && it.tabs.size == 2 }
        val studio = s.state.value.activeWorkspaceId!!
        val lab = s.state.value.workspaces.first { it.workspaceId == SampleIds.LAB }.id
        val studioChannels = s.state.value.navigation.groups.flatMap { it.channels }.map { it.id }.toSet()

        s.openWorkspace(lab)
        // Scope groups can arrive before their channels, so wait for a channel rather than racing the navigation load.
        val atLab = s.await("Lab in front") { it.activeWorkspaceId == lab && it.navigation.loaded && it.navigation.groups.any { g -> g.channels.isNotEmpty() } }
        assertTrue(atLab.tabs.none { it.key.channelId in studioChannels }, "Studio tabs shown in Lab: ${atLab.tabs}")
        assertNull(atLab.panel)
        val labChannel = atLab.navigation.groups.flatMap { it.channels }.first().id
        s.openChannel(labChannel)
        s.await("Lab channel tab") { it.chat?.channelId == labChannel && it.tabKeys() == listOf(TabKey(labChannel, null)) }

        s.openWorkspace(studio)
        val back = s.await("Studio tabs back") { it.activeWorkspaceId == studio && it.tabKeys() == listOf(generalTab, designTab) && it.chat?.channelId == SampleIds.DESIGN }
        assertTrue(back.tabs.none { it.key.channelId == labChannel })
    }

    @Test fun anUnreadableSavedLayoutIsIgnoredAndReplaced(): Unit = runBlocking {
        val s = signedInAtGeneral()
        val boundary = s.state.value.activeWorkspaceId!!
        val runtime = s.runtimes.runtime(boundary)!!
        val key = "linux.workspace.layout.v1:${runtime.connection.id}:${runtime.workspace.id}"
        runtime.store.writer.setState(key, "{ not a layout")
        val again = s.restart()
        val restored = again.await("restored without tabs") { it.unlocked && it.activeWorkspaceId != null && it.navigation.loaded }
        assertTrue(restored.tabs.isEmpty())
        again.openChannel(SampleIds.GENERAL)
        again.await("General") { it.chat?.channelId == SampleIds.GENERAL && it.tabKeys() == listOf(generalTab) }
        // The tab is shown just before its layout is written, so wait for the write rather than racing it.
        val store = again.runtimes.runtime(boundary)!!.store
        withTimeout(10_000) { while (WorkspaceLayout.decode(store.reader.state(key)) == null) delay(20) }
        val saved = WorkspaceLayout.decode(store.reader.state(key))
        assertEquals(listOf(SampleIds.GENERAL), saved?.tabs?.map { it.channelId })
    }

    // MARK: M2 independent review: rapid switching, lock mid-switch, panel watchers, draft isolation

    private val deploysTab = TabKey(SampleIds.DEPLOYS, null)

    /** General, Design and Deploys open as tabs, General in front. */
    private fun threeTabs(): LinuxSession {
        val s = signedInAtGeneral()
        s.openChannel(SampleIds.DESIGN, newTab = true)
        s.await("Design tab") { it.chat?.channelId == SampleIds.DESIGN && it.tabs.size == 2 }
        s.openChannel(SampleIds.DEPLOYS, newTab = true)
        s.await("Deploys tab") { it.chat?.channelId == SampleIds.DEPLOYS && it.tabs.size == 3 }
        s.selectTab(generalTab)
        s.await("General in front") { it.chat?.channelId == SampleIds.GENERAL && it.conversation.loaded }
        return s
    }

    private fun assertOneConsistentFront(state: SessionState) {
        val chat = state.chat
        assertNotNull(chat)
        val fronts = state.tabs.filter { it.active }
        assertEquals(listOf(TabKey(chat.channelId, chat.threadId)), fronts.map { it.key }, "exactly the open conversation's tab is in front: ${state.tabs}")
        assertEquals(state.tabs.map { it.key }.distinct(), state.tabs.map { it.key }, "tabs are unique")
        state.panel?.let { assertEquals(chat.channelId, it.target.channelId, "the panel belongs to the channel in front") }
    }

    @Test fun rapidTabSwitchingSettlesOnTheLastRequestedTabWithEachDraftKeptWhereItWasTyped(): Unit = runBlocking {
        val s = threeTabs()
        val order = listOf(generalTab, designTab, deploysTab)
        network.stall()
        // 60 selections and keystrokes issued without waiting for any of them; the network is stalled so each
        // switch is queued behind the previous one's fetch.
        repeat(60) { i ->
            s.selectTab(order[(i + 1) % 3])
            // The composer shows the conversation in front at the moment the key is pressed.
            val shown = s.state.value.chat
            if (shown != null) s.updateDraft("draft for ${shown.channelId}", typedIn = shown)
        }
        s.selectTab(designTab)
        network.release()
        val settled = s.await("Design settles in front", millis = 90_000) { it.chat?.channelId == SampleIds.DESIGN && it.conversation.loaded && it.tabs.single { t -> t.active }.key == designTab }
        delay(500)
        val after = s.state.value
        assertEquals(SampleIds.DESIGN, after.chat?.channelId, "the last request wins: $settled")
        assertOneConsistentFront(after)
        assertEquals(settled.tabs.map { it.key }, after.tabs.map { it.key })
        // Nothing typed in one conversation ended up in another.
        for (tab in order) {
            s.selectTab(tab)
            val st = s.await("${tab.channelId} in front") { it.chat?.channelId == tab.channelId && it.conversation.loaded }
            assertTrue(st.draft == "" || st.draft == "draft for ${tab.channelId}", "draft crossed into ${tab.channelId}: '${st.draft}'")
        }
    }

    @Test fun lockInTheMiddleOfRapidSwitchingSealsAtOnceAndUnlockReturnsToOneConsistentTab(): Unit = runBlocking {
        val s = threeTabs()
        val order = listOf(generalTab, designTab, deploysTab)
        repeat(40) { i -> s.selectTab(order[(i + 1) % 3]) }
        s.lock()
        assertSealed(s.state.value)
        delay(1_000)
        assertSealed(s.state.value)
        s.await("locked") { it.identity == IdentityView.Locked(npub) }
        assertSealed(s.state.value)
        s.unlock("4826")
        val back = s.await("a conversation is in front again") { it.unlocked && it.chat != null && it.conversation.loaded && it.tabs.size == 3 }
        delay(500)
        assertOneConsistentFront(s.state.value)
        assertEquals(setOf(generalTab, designTab, deploysTab), back.tabs.map { it.key }.toSet())
    }

    @Test fun thePanelBelongsToItsOwnTabAndComesBackLiveWhileTabsSwitchRapidly(): Unit = runBlocking {
        val s = threeTabs()
        val root = s.rootWithReplies()
        s.openThreadPanel(root.threadId!!)
        s.await("panel") { it.panel?.conversation?.loaded == true }
        repeat(20) {
            s.selectTab(designTab)
            val d = s.await("Design") { it.chat?.channelId == SampleIds.DESIGN }
            assertNull(s.state.value.panel, "General's panel is not shown beside Design: ${d.panel}")
            s.selectTab(generalTab)
        }
        s.await("General with its panel again") { it.chat?.channelId == SampleIds.GENERAL && it.panel?.target?.threadId == root.threadId && it.panel?.conversation?.loaded == true }
        // A reply sent from the panel is still there after the tab has been behind another, and delivered once.
        val panel = s.state.value.panel!!
        s.updateDraft("panel reply across tabs", panel.target)
        s.send(panel.target)
        s.await("panel reply") { st -> st.panel?.conversation?.messages?.any { it.mine && it.body == "panel reply across tabs" } == true }
        repeat(5) { s.selectTab(deploysTab); s.selectTab(generalTab) }
        val again = s.await("panel back with the reply") { st -> st.chat?.channelId == SampleIds.GENERAL && st.panel?.conversation?.messages?.any { it.mine && it.body == "panel reply across tabs" } == true }
        assertEquals(1, again.panel!!.conversation.messages.count { it.body == "panel reply across tabs" })
        assertEquals(1, tower.messageBodies(SampleIds.STUDIO).count { it == "panel reply across tabs" })
        assertOneConsistentFront(s.state.value)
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

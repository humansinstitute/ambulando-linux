package studio.otherstuff.ambulando.linux.core.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import studio.otherstuff.ambulando.core.chat.MentionCodec
import studio.otherstuff.ambulando.core.chat.catchUpChannel
import studio.otherstuff.ambulando.core.chat.refreshThread
import studio.otherstuff.ambulando.core.context.WorkContext
import studio.otherstuff.ambulando.core.crypto.IdentityError
import studio.otherstuff.ambulando.core.crypto.IdentityService
import studio.otherstuff.ambulando.core.crypto.IdentityState
import studio.otherstuff.ambulando.core.crypto.VaultReadProblem
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.core.store.ChatTarget
import studio.otherstuff.ambulando.core.store.ConnectionRecord
import studio.otherstuff.ambulando.core.store.Draft
import studio.otherstuff.ambulando.core.store.FlaggedTable
import studio.otherstuff.ambulando.core.store.LocalStore
import studio.otherstuff.ambulando.core.store.OutboxRemoval
import studio.otherstuff.ambulando.core.store.OutboxState
import studio.otherstuff.ambulando.core.store.outboxItem
import studio.otherstuff.ambulando.core.store.ScreenInvalidation
import studio.otherstuff.ambulando.core.store.StoreTable
import studio.otherstuff.ambulando.core.store.WorkspaceStorePool
import studio.otherstuff.ambulando.core.store.captureDraft
import studio.otherstuff.ambulando.core.store.channelFeed
import studio.otherstuff.ambulando.core.store.connections
import studio.otherstuff.ambulando.core.store.draft
import studio.otherstuff.ambulando.core.store.isAccessRemoved
import studio.otherstuff.ambulando.core.store.liveQuery
import studio.otherstuff.ambulando.core.store.outbox
import studio.otherstuff.ambulando.core.store.people
import studio.otherstuff.ambulando.core.store.saveDraft
import studio.otherstuff.ambulando.core.store.setState
import studio.otherstuff.ambulando.core.store.state
import studio.otherstuff.ambulando.core.store.thread
import studio.otherstuff.ambulando.core.store.threadMessages
import studio.otherstuff.ambulando.core.sync.SyncEngine
import studio.otherstuff.ambulando.core.sync.SyncPriority
import studio.otherstuff.ambulando.core.sync.WorkspaceSync
import studio.otherstuff.ambulando.core.transport.ConnectionFailure
import studio.otherstuff.ambulando.core.transport.DiagnosticsLog
import studio.otherstuff.ambulando.core.transport.EventStreamTransport
import studio.otherstuff.ambulando.core.transport.HttpTransport
import studio.otherstuff.ambulando.core.transport.MessageRecord
import studio.otherstuff.ambulando.core.transport.ObservedTransport
import studio.otherstuff.ambulando.core.transport.TowerOrigin
import studio.otherstuff.ambulando.core.workspaces.NavSnapshot
import studio.otherstuff.ambulando.core.workspaces.RuntimeEnvironment
import studio.otherstuff.ambulando.core.workspaces.WorkspaceBoundary
import studio.otherstuff.ambulando.core.workspaces.WorkspaceCatalog
import studio.otherstuff.ambulando.core.workspaces.WorkspaceListing
import studio.otherstuff.ambulando.core.workspaces.WorkspacePreferences
import studio.otherstuff.ambulando.core.workspaces.WorkspaceRuntime
import studio.otherstuff.ambulando.core.workspaces.WorkspaceRuntimes
import java.io.File

/**
 * What a session needs from the computer it runs on. Production passes the
 * keyring-backed identity and real HTTPS transports; tests pass fixtures.
 */
class SessionEnvironment(
    /** The private data directory (XDG data home), holding the catalog and one partition per workspace. */
    val dataDirectory: File,
    val identity: IdentityService,
    val transport: HttpTransport,
    val events: EventStreamTransport,
    /** Reports whether the desktop keyring answers; never reads a secret. Null when the caller does not check. */
    val keyringStatus: (suspend () -> KeyringView)? = null,
    /** Where composer staging work resumes (the UI dispatcher in the app, a test dispatcher in tests). */
    val mainDispatcher: CoroutineDispatcher,
)

/**
 * The account and its workspaces on this computer: identity, NStack
 * connections, the enabled workspace runtimes and the open conversation.
 *
 * It reuses Android `core` as it is: [IdentityService] for the PIN vault and
 * trusted-device session, [WorkspaceRuntimes] for one isolated partition and
 * sync lifecycle per workspace boundary, the durable outbox for sends and the
 * event stream for live updates. This class only decides what is in front and
 * projects local state into [SessionState]. Behaviour follows the Mac app:
 * startup restores the unlocked session and the workspace, opens Home, and
 * offers the conversation left open rather than reopening it.
 */
class LinuxSession(private val env: SessionEnvironment, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val identity: IdentityService get() = env.identity
    private val storeDirectory = File(env.dataDirectory, "store")
    val catalog = LocalStore(storeDirectory)
    private val diagnostics = DiagnosticsLog(file = File(env.dataDirectory, "diagnostics/connection.json"))
    private val engine = SyncEngine(maxConcurrent = 4, reservedForeground = 1, maxPerGroup = 3, retryEvent = diagnostics::retry)
    private val transport = ObservedTransport(env.transport, diagnostics)
    private val catalogSync = WorkspaceSync(catalog, engine, identity, transport)
    private val pool = WorkspaceStorePool(catalog, File(storeDirectory, "Workspaces"))
    val runtimes = WorkspaceRuntimes(catalog, pool) { hook ->
        RuntimeEnvironment(
            engine, identity, transport, env.events, transfers = null,
            attachmentsStaging = File(env.dataDirectory, "attachments"),
            uploadsStaging = File(env.dataDirectory, "uploads"),
            composerStaging = File(env.dataDirectory, "composer-uploads"),
            // Public profiles come from Nostr relays; Linux does not contact relays in this build.
            profileSource = null,
            mainDispatcher = env.mainDispatcher,
            discovery = hook,
        )
    }

    /** One lane for commands that change identity, connections or what is in front. */
    private val lane = Mutex()
    private var listings: List<WorkspaceListing> = emptyList()
    private var preferences = WorkspacePreferences()
    private var catalogJob: Job? = null
    private var navigationJob: Job? = null
    private var conversationJob: Job? = null
    private var statusJob: Job? = null
    private var draftJob: Job? = null
    /** Startup opens Home and offers the saved conversation; later workspace switches restore it directly. */
    private var startupOffered = false

    private val signer: String? get() = (_state.value.identity as? IdentityView.Unlocked)?.npub
        ?: (_state.value.identity as? IdentityView.Locked)?.npub

    // MARK: Startup and identity

    /** Reads the vault and the trusted-device session, then restores connections and workspaces from local state. */
    fun start() = command(showWorking = false) {
        env.keyringStatus?.let { probe -> _state.update { it.copy(keyring = probe()) } }
        val restored = identity.refreshAvailability()
        publishIdentity(restored)
        restore()
        watchStatus()
    }

    /** Imports an existing Nostr key, sealed with a PIN. Refuses to replace another account's local data. */
    fun importIdentity(nsec: String, pin: String, confirm: String) = command {
        if (pin != confirm) throw UserProblem("The PINs do not match.")
        val retained = catalog.reader.connections().map { it.signerNpub }.distinct()
        val required = retained.singleOrNull()
        if (retained.size > 1) throw UserProblem("This computer holds data for several accounts. Remove it before importing another key.")
        publishIdentity(identity.importIdentity(nsec.trim(), pin, required))
        restore()
    }

    fun unlock(pin: String) = command {
        publishIdentity(identity.unlock(pin))
        restore()
        resumeEnabled()
    }

    /** Lock (Mac ⇧⌘L): every workspace pauses, the session key is revoked and the PIN is needed again. */
    fun lock() = command {
        runtimes.pauseAll()
        engine.cancelAll()
        conversationJob?.cancel()
        publishIdentity(identity.lock())
        if (identity.revocationIncomplete()) {
            _state.update { it.copy(notice = "Locked. The desktop keyring could not delete the saved session; it stays blocked and deletion is retried.") }
        }
    }

    private suspend fun publishIdentity(state: IdentityState) {
        val view = when (state) {
            IdentityState.None -> IdentityView.None
            IdentityState.Unavailable -> IdentityView.Unavailable(
                when (identity.vaultProblem()) {
                    VaultReadProblem.DAMAGED -> "The identity file on this computer could not be read. It has been kept as it is."
                    else -> "Your identity is on this computer but cannot be read right now."
                },
            )
            is IdentityState.Locked -> IdentityView.Locked(state.npub)
            is IdentityState.Unlocked -> IdentityView.Unlocked(state.npub)
        }
        _state.update { it.copy(identity = view) }
    }

    // MARK: Connections and workspaces

    /**
     * Connects to an NStack by address. Linux uses the typed Flight Deck PG
     * contract, as Android does whenever the descriptor does not offer only the
     * newer core workspace contract. The account then lists the workspaces it
     * belongs to.
     */
    fun connect(address: String) = command {
        val npub = (identity.state() as? IdentityState.Unlocked)?.npub ?: throw IdentityError.Locked
        val origin = try { TowerOrigin(address.trim()) } catch (e: Exception) {
            throw UserProblem("Enter the NStack address, for example https://nstack.example.")
        }
        _state.update { it.copy(connect = ConnectView.Checking(origin.url)) }
        try {
            val descriptor = catalogSync.checkDescriptor(origin)
            val capabilities = descriptor.tower?.capabilities.orEmpty()
            // As on Android: a backend that offers only the newer core workspace contract is not the typed path.
            if (CORE_WORKSPACES in capabilities && FLIGHTDECK_PG !in capabilities) {
                throw UserProblem("This NStack offers only the newer workspace setup ($CORE_WORKSPACES), which Ambulando for Linux does not support yet.")
            }
            val existing = catalog.reader.connections().firstOrNull { it.origin == origin.url && it.signerNpub == npub }
            if (existing == null) WorkspaceCatalog.prepareExplicitConnection(catalog)
            val connection = existing ?: catalogSync.connect(origin)
            startCatalogObserver()
            runtimes.discover(connection, SyncPriority.USER, true)
            _state.update { it.copy(connect = ConnectView.Checking(origin.url)) }
            awaitDiscovery(connection)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _state.update { it.copy(connect = ConnectView.Failed(origin.url, describe(e))) }
            throw e
        }
    }

    /** Asks the server for the account's workspace list again (Mac "Check again"). */
    fun checkAgain(connectionId: String) = command {
        val connection = catalog.reader.connections().firstOrNull { it.id == connectionId } ?: return@command
        runtimes.discover(connection, SyncPriority.USER, true)
        awaitDiscovery(connection)
    }

    fun dismissConnect() { _state.update { it.copy(connect = ConnectView.Idle) } }

    private suspend fun awaitDiscovery(connection: ConnectionRecord) {
        val key = WorkspaceSync.discoverKey(connection.id)
        while (true) {
            val snapshot = engine.snapshot()
            if (key !in snapshot.running && key !in snapshot.queued) {
                snapshot.errors[key]?.let { throw UserProblem(it) }
                break
            }
            delay(50)
        }
        applyListings()
        val server = serverName(connection.origin)
        val mine = listings.filter { it.connection.id == connection.id && !it.workspace.accessRemoved }
        _state.update {
            it.copy(connect = if (mine.isEmpty()) ConnectView.NoWorkspaces(connection.id, server, connection.signerNpub) else ConnectView.Connected(connection.id, server))
        }
        // One workspace: open it, as choosing it would. Several: the person chooses.
        if (mine.size == 1 && _state.value.activeWorkspaceId == null) openWorkspaceLocked(mine.single().id)
    }

    /** Enables (if needed) and brings a workspace to the front. Other enabled workspaces keep syncing. */
    fun openWorkspace(boundaryId: String) = command { openWorkspaceLocked(boundaryId) }

    private suspend fun openWorkspaceLocked(boundaryId: String) {
        val listing = listings.firstOrNull { it.id == boundaryId } ?: throw UserProblem("That workspace is no longer listed.")
        if (boundaryId !in preferences.enabled) {
            preferences = preferences.withEnabled(boundaryId, true)
            WorkspaceCatalog.save(catalog, preferences)
        }
        val runtime = ensureRuntime(listing) ?: return
        activate(runtime, restoreConversation = true)
        publishWorkspaces()
    }

    /** Pauses a workspace on this computer; its data stays and it can be opened again. */
    fun pauseWorkspace(boundaryId: String) = command {
        preferences = preferences.withEnabled(boundaryId, false)
        WorkspaceCatalog.save(catalog, preferences)
        runtimes.disable(boundaryId)
        if (_state.value.activeWorkspaceId == boundaryId) clearActive()
        chooseFallback()
        publishWorkspaces()
    }

    private suspend fun restore() {
        val npub = signer ?: return
        if (catalog.reader.connections().none { it.signerNpub == npub }) {
            publishWorkspaces()
            return
        }
        startCatalogObserver()
        applyListings()
        if (_state.value.unlocked) {
            catalog.reader.connections().filter { it.signerNpub == npub }.forEach { runtimes.discover(it, SyncPriority.VISIBLE, false) }
        }
    }

    private fun startCatalogObserver() {
        if (catalogJob?.isActive == true) return
        catalogJob = scope.launch {
            catalog.liveQuery({ it.table == StoreTable.WORKSPACES || it.table == StoreTable.CONNECTIONS }) {
                WorkspaceCatalog.listings(catalog, signer)
            }.collect { lane.withLock { runCatching { applyListings() } } }
        }
    }

    /** Catalog listings → enabled runtimes and the workspace in front. */
    private suspend fun applyListings() {
        val npub = signer ?: return
        listings = WorkspaceCatalog.listings(catalog, npub)
        var prefs = WorkspaceCatalog.preferences(catalog)
        if (prefs == null && listings.isNotEmpty()) {
            prefs = WorkspaceCatalog.initialPreferences(catalog, listings)
            WorkspaceCatalog.save(catalog, prefs)
        }
        preferences = prefs ?: WorkspacePreferences()
        for (listing in listings) if (listing.id in preferences.enabled) ensureRuntime(listing)
        val active = _state.value.activeWorkspaceId
        if (active == null || active !in preferences.enabled || listings.none { it.id == active }) chooseFallback()
        publishWorkspaces()
    }

    private suspend fun ensureRuntime(listing: WorkspaceListing): WorkspaceRuntime? = try {
        runtimes.enable(listing.connection, listing.workspace)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        _state.update { it.copy(notice = "Could not open ${listing.workspace.label} safely: ${describe(e)}") }
        null
    }

    private suspend fun chooseFallback() {
        val saved = WorkspaceCatalog.selected(catalog)
        val enabled = preferences.sorted(listings.map { it.id }).filter { it in preferences.enabled }
        val next = enabled.firstOrNull { it == saved } ?: enabled.firstOrNull()
        val runtime = next?.let { runtimes.runtime(it) }
        if (runtime != null) activate(runtime, restoreConversation = false) else clearActive()
    }

    private fun publishWorkspaces() {
        val ordered = preferences.sorted(listings.map { it.id }).mapNotNull { id -> listings.firstOrNull { it.id == id } }
        val connections = listings.map { it.connection }.distinctBy { it.id }
        _state.update { s ->
            s.copy(
                connections = connections.map { ConnectionView(it.id, it.origin, serverName(it.origin)) },
                workspaces = ordered.map { l ->
                    WorkspaceView(l.id, l.connection.id, l.workspace.id, l.workspace.label, serverName(l.connection.origin), l.id in preferences.enabled, l.workspace.accessRemoved)
                },
            )
        }
    }

    private fun clearActive() {
        navigationJob?.cancel(); conversationJob?.cancel()
        _state.update { it.copy(activeWorkspaceId = null, navigation = NavigationView(), chat = null, conversation = ConversationView(), draft = "", resume = null) }
    }

    /**
     * Puts [runtime] in front. Navigation is read from its partition first, so
     * the sidebar shows cached channels at once; sync runs behind it.
     */
    private suspend fun activate(runtime: WorkspaceRuntime, restoreConversation: Boolean) {
        val boundary = runtime.boundary
        if (_state.value.activeWorkspaceId == boundary.id && navigationJob?.isActive == true) return
        conversationJob?.cancel()
        val saved = WorkContext.decode(runtime.store.reader.state(WorkContext.stateKey(runtime.connection.id, runtime.workspace.id)))
        val savedThread = runtime.store.reader.state(threadStateKey(runtime))
        val first = NavSnapshot.load(runtime.store, runtime.connection, runtime.workspace)
        val navigation = navigationView(first)
        _state.update { it.copy(activeWorkspaceId = boundary.id, navigation = navigation, chat = null, conversation = ConversationView(), draft = "", resume = null) }
        WorkspaceCatalog.saveSelected(catalog, boundary.id)
        observeNavigation(runtime)
        val channel = saved?.channelId?.let { navigation.channel(it) }
        if (channel != null) {
            if (!startupOffered && !restoreConversation) {
                // Cold start: Home, with the conversation offered (Mac startup recovery).
                _state.update { it.copy(resume = ResumeOffer(runtime.workspace.id, channel.id, channel.label, savedThread)) }
            } else {
                openConversation(runtime, channel.id, savedThread)
            }
        }
        startupOffered = true
        refresh(runtime)
    }

    private fun observeNavigation(runtime: WorkspaceRuntime) {
        navigationJob?.cancel()
        navigationJob = scope.launch {
            runtime.store.liveQuery(ScreenInvalidation.navSnapshot(runtime.workspace.id)) {
                NavSnapshot.load(runtime.store, runtime.connection, runtime.workspace)
            }.collect { snapshot ->
                if (_state.value.activeWorkspaceId != runtime.boundary.id) return@collect
                val view = navigationView(snapshot)
                _state.update { s ->
                    val chat = s.chat?.let { c -> view.channel(c.channelId)?.let { c.copy(channelLabel = it.label) } ?: c }
                    s.copy(navigation = view, chat = chat)
                }
            }
        }
    }

    private fun navigationView(snapshot: NavSnapshot) = NavigationView(
        loaded = snapshot.loaded,
        groups = snapshot.groups.map { group ->
            ScopeView(
                group.scope.id, group.scope.name, group.isDirectMessages,
                group.channels.map { ChannelView(it.id, it.scopeId, snapshot.label(it), it.id in snapshot.unread) },
            )
        },
    )

    // MARK: Conversation

    /** Opens a channel of the workspace in front (its channel-level conversation). */
    fun openChannel(channelId: String) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        openConversation(runtime, channelId, null)
    }

    /** Opens a thread of the open channel. */
    fun openThread(threadId: String) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val channelId = _state.value.chat?.channelId ?: return@command
        openConversation(runtime, channelId, threadId)
    }

    /** Back from a thread to its channel. */
    fun closeThread() = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val channelId = _state.value.chat?.channelId ?: return@command
        openConversation(runtime, channelId, null)
    }

    /** Accepts the startup offer and opens the saved conversation. */
    fun resume() = command(showWorking = false) {
        val offer = _state.value.resume ?: return@command
        val runtime = activeRuntime() ?: return@command
        if (runtime.workspace.id != offer.workspaceId) return@command
        openConversation(runtime, offer.channelId, offer.threadId)
    }

    fun dismissResume() { _state.update { it.copy(resume = null) } }

    private suspend fun openConversation(runtime: WorkspaceRuntime, channelId: String, threadId: String?) {
        val w = runtime.workspace
        val label = _state.value.navigation.channel(channelId)?.label ?: return
        val thread = threadId?.let { runtime.store.reader.thread(w.id, it) }
        val target = ChatTarget(runtime.connection.id, w.id, channelId, threadId)
        val draft = runtime.store.reader.draft(target)?.text.orEmpty()
        draftJob?.cancel()
        _state.update {
            it.copy(
                chat = ChatTargetView(w.id, channelId, label, threadId, thread?.title),
                conversation = ConversationView(), draft = draft, resume = null,
            )
        }
        val scopeId = _state.value.navigation.channel(channelId)?.scopeId
        runtime.store.writer.setState(WorkContext.stateKey(runtime.connection.id, w.id), WorkContext(scopeId, channelId).encoded())
        runtime.store.writer.setState(threadStateKey(runtime), threadId)
        observeConversation(runtime, target)
        fetchConversation(runtime, target)
    }

    private fun observeConversation(runtime: WorkspaceRuntime, target: ChatTarget) {
        conversationJob?.cancel()
        val w = runtime.workspace.id
        val me = runtime.connection.signerNpub
        val matches = ScreenInvalidation.conversation(w, target.channelId)
        conversationJob = scope.launch {
            runtime.store.liveQuery({ it.table == StoreTable.OUTBOX || it.table == StoreTable.THREADS || matches(it) }) {
                val names = runtime.store.reader.people(runtime.connection.id, w).names
                val threadId = target.threadId
                val messages = if (threadId == null) {
                    runtime.store.reader.channelFeed(w, target.channelId, CONVERSATION_WINDOW).map { post ->
                        messageView(post.message, me, names, post.message.threadId.takeIf { post.replyCount > 0 }, post.replyCount)
                    }
                } else {
                    runtime.store.reader.threadMessages(w, threadId, CONVERSATION_WINDOW).map { messageView(it, me, names, null, 0) }
                }
                val pending = runtime.store.reader.outbox(target).map { item ->
                    PendingView(item.id, MentionCodec.plain(item.body), pendingState(item.state), item.lastError)
                }
                messages to pending
            }.collect { (messages, pending) ->
                if (_state.value.chat?.let { it.workspaceId == w && it.channelId == target.channelId && it.threadId == target.threadId } != true) return@collect
                _state.update { it.copy(conversation = it.conversation.copy(loaded = true, messages = messages, pending = pending)) }
            }
        }
    }

    /** A targeted read of the open conversation at user priority, ahead of background work. */
    private suspend fun fetchConversation(runtime: WorkspaceRuntime, target: ChatTarget) {
        if (!_state.value.unlocked || runtime.workspace.accessRemoved) return
        val c = runtime.connection; val w = runtime.workspace
        val threadId = target.threadId
        if (threadId == null) runtime.sync.catchUpChannel(c, w, target.channelId, SyncPriority.USER)
        else runtime.sync.refreshThread(c, w, target.channelId, threadId)
    }

    /** The composer changed. The text is kept as a durable draft of this conversation. */
    fun updateDraft(text: String) {
        val chat = _state.value.chat ?: return
        _state.update { it.copy(draft = text) }
        val runtime = activeRuntime() ?: return
        val target = ChatTarget(runtime.connection.id, chat.workspaceId, chat.channelId, chat.threadId)
        draftJob?.cancel()
        draftJob = scope.launch {
            delay(DRAFT_SAVE_DELAY_MILLIS)
            runCatching { runtime.store.writer.saveDraft(target, Draft(text, emptyList())) }
        }
    }

    /**
     * Sends the composer text. The message and its outbox entry are written in
     * one local transaction first; the outbox signs and sends it, retrying
     * with the same request after a network failure.
     */
    fun send() = command(showWorking = false) {
        val chat = _state.value.chat ?: return@command
        val text = _state.value.draft
        if (text.isBlank()) return@command
        val runtime = activeRuntime() ?: throw UserProblem("That workspace is not open on this computer.")
        val c = runtime.connection; val w = runtime.workspace
        val unlocked = identity.state() as? IdentityState.Unlocked
        if (unlocked?.npub != c.signerNpub) throw UserProblem("Unlock the account to send. Nothing was sent; your draft is kept.")
        if (w.accessRemoved) throw UserProblem("You no longer have access to this workspace. Nothing was sent; your draft is kept.")
        val target = ChatTarget(c.id, w.id, chat.channelId, chat.threadId)
        if (runtime.store.reader.isAccessRemoved(w.id, FlaggedTable.CHANNELS, chat.channelId) ||
            chat.threadId?.let { runtime.store.reader.isAccessRemoved(w.id, FlaggedTable.THREADS, it) } == true
        ) throw UserProblem("This conversation is no longer available. Nothing was sent; your draft is kept.")
        draftJob?.cancel()
        val snapshot = runtime.store.writer.captureDraft(target, Draft(text, emptyList())) ?: Draft("", emptyList(), revision = -1)
        runtime.outbox.send(text, emptyList(), target, c, w, expectedDraft = snapshot)
        if (_state.value.chat == chat) _state.update { it.copy(draft = "") }
    }

    /** Sends a failed message again with its original request. */
    fun retry(pendingId: String) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        runtime.outbox.retry(pendingId, runtime.connection)
    }

    /**
     * Takes an unsent message back into the empty composer. A message whose
     * signed request may already have reached the server stays queued (Android
     * rule); the person can retry or remove it instead.
     */
    fun editPending(pendingId: String) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val item = runtime.store.reader.outboxItem(pendingId) ?: return@command
        when (val result = runtime.outbox.discard(item.id, restoreDraft = true, confirmedRequest = item.request)) {
            is OutboxRemoval.Removed -> {
                result.draft?.let { draft -> if (_state.value.chat?.let { it.channelId == item.channelId && it.threadId == item.threadId } == true) _state.update { it.copy(draft = draft.text) } }
                if (runtime.canSend) runtime.outbox.kick(runtime.connection)
            }
            else -> throw UserProblem(removalProblem(result))
        }
    }

    /** Removes an unsent message after the person chose to. It is not sent. */
    fun removePending(pendingId: String) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val item = runtime.store.reader.outboxItem(pendingId) ?: return@command
        when (val result = runtime.outbox.discard(item.id, restoreDraft = false, confirmedRequest = item.request)) {
            is OutboxRemoval.Removed -> if (runtime.canSend) runtime.outbox.kick(runtime.connection)
            else -> throw UserProblem(removalProblem(result))
        }
    }

    private fun removalProblem(result: OutboxRemoval): String = when (result) {
        is OutboxRemoval.Removed -> ""
        OutboxRemoval.Missing -> "This send is no longer in the queue."
        OutboxRemoval.SendMayHaveStarted -> "This message may already be sending or delivered. The saved send is kept."
        OutboxRemoval.DraftOccupied -> "Finish your current draft first. Both messages are kept."
        OutboxRemoval.CannotRestore -> "This message could not be restored. The saved send is kept."
    }

    /** Refresh Data: the workspace in front and its open conversation. */
    fun refresh() = command(showWorking = false) { activeRuntime()?.let { refresh(it, force = true) } }

    private suspend fun refresh(runtime: WorkspaceRuntime, force: Boolean = false) {
        if (!_state.value.unlocked || runtime.workspace.accessRemoved) return
        val c = runtime.connection; val w = runtime.workspace
        if (force && !runtime.validated) runtime.start(foreground = true, force = true) else runtime.resumeWrites()
        runtime.sync.refreshWorkspace(c, w, force = force)
        _state.value.chat?.takeIf { it.workspaceId == w.id }?.let { chat ->
            fetchConversation(runtime, ChatTarget(c.id, w.id, chat.channelId, chat.threadId))
        }
        runtime.kickSenders()
    }

    private suspend fun resumeEnabled() {
        for (id in preferences.enabled) {
            val listing = listings.firstOrNull { it.id == id } ?: continue
            ensureRuntime(listing)?.resumeWrites()
        }
        activeRuntime()?.let { refresh(it) }
    }

    private fun watchStatus() {
        if (statusJob?.isActive == true) return
        statusJob = scope.launch {
            engine.status.collect { snapshot ->
                val chat = _state.value.chat
                val runtime = activeRuntime()
                val conversationKey = if (chat == null || runtime == null) null else if (chat.threadId == null)
                    WorkspaceSync.messagesKey(chat.workspaceId, chat.channelId) else WorkspaceSync.threadKey(chat.workspaceId, chat.threadId)
                val fetching = conversationKey != null && snapshot.running.any { it.endsWith(conversationKey) } ||
                    conversationKey != null && snapshot.queued.any { it.endsWith(conversationKey) }
                val problem = conversationKey?.let { key -> snapshot.errors.entries.firstOrNull { it.key.endsWith(key) }?.value }
                val anyProblem = snapshot.errors.values.firstOrNull()
                _state.update {
                    it.copy(
                        conversation = it.conversation.copy(fetching = fetching, fetchProblem = problem),
                        sync = SyncView(active = !snapshot.isIdle, problem = anyProblem),
                    )
                }
            }
        }
    }

    // MARK: Helpers

    fun clearNotice() { _state.update { it.copy(notice = null) } }

    private fun activeRuntime(): WorkspaceRuntime? = _state.value.activeWorkspaceId?.let { runtimes.runtime(it) }

    private fun threadStateKey(runtime: WorkspaceRuntime) = "linux.chat.thread:${runtime.connection.id}:${runtime.workspace.id}"

    private fun messageView(m: MessageRecord, me: String, names: Map<String, String>, threadId: String?, replies: Int): MessageView {
        val mine = m.senderNpub == me
        val sender = when {
            mine -> "You"
            !m.senderLabel.isNullOrBlank() -> m.senderLabel!!
            m.senderNpub != null && names[m.senderNpub] != null -> names.getValue(m.senderNpub!!)
            m.senderNpub != null -> shortNpub(m.senderNpub!!)
            else -> "Unknown sender"
        }
        return MessageView(m.id, sender, mine, MentionCodec.plain(m.body), m.createdAt, threadId, replies)
    }

    private fun pendingState(state: OutboxState) = when (state) {
        OutboxState.AWAITING_SIGNATURE -> PendingState.Locked
        OutboxState.QUEUED -> PendingState.Queued
        OutboxState.SENDING -> PendingState.Sending
        OutboxState.RETRYING -> PendingState.Retrying
        OutboxState.FAILED -> PendingState.Failed
    }

    /**
     * Runs [block] on the command lane. Expected problems become a notice;
     * nothing here is retried silently.
     */
    private fun command(showWorking: Boolean = true, block: suspend () -> Unit): Job = scope.launch {
        lane.withLock {
            if (showWorking) _state.update { it.copy(working = true, notice = null) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(notice = describe(e)) }
            } finally {
                if (showWorking) _state.update { it.copy(working = false) }
            }
        }
    }

    suspend fun close() {
        listOfNotNull(catalogJob, navigationJob, conversationJob, statusJob, draftJob).forEach { it.cancel() }
        runtimes.close()
        engine.cancelAll()
        catalog.close()
    }

    /** A refusal worded for the person; shown as it is. */
    class UserProblem(message: String) : Exception(message)

    companion object {
        const val FLIGHTDECK_PG = "flightdeck.pg"
        const val CORE_WORKSPACES = "workspaces.core.v1"
        const val CONVERSATION_WINDOW = 200
        const val DRAFT_SAVE_DELAY_MILLIS = 300L

        fun describe(e: Throwable): String = when (e) {
            is UserProblem -> e.message.orEmpty()
            is IdentityError -> e.message.orEmpty()
            else -> ConnectionFailure.userMessage(e) ?: "Something went wrong. Nothing was lost; try again."
        }

        fun serverName(origin: String): String = runCatching { java.net.URI(origin).host }.getOrNull() ?: origin

        fun shortNpub(npub: String): String = if (npub.length > 16) npub.take(10) + "…" + npub.takeLast(4) else npub

        /** The account ID for display, checked to be a valid npub. */
        fun accountId(npub: String): String? = npub.takeIf(NostrKeys::isValidNpub)
    }
}

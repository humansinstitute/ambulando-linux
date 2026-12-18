package studio.otherstuff.ambulando.linux.core.session

import studio.otherstuff.ambulando.linux.core.workspace.TabKey

/**
 * Everything the UI shows about the account, its workspaces and chat. It is
 * read from local state only (the vault file, the catalog and workspace
 * partitions); network work updates those stores and this state follows.
 *
 * While the identity is not unlocked this holds only [identity], [keyring],
 * [notice] and [working]: no workspace, channel, conversation or draft.
 */
data class SessionState(
    val identity: IdentityView = IdentityView.Loading,
    /** A command that needs a moment (vault, keyring, connect) is running; controls that start another are disabled. */
    val working: Boolean = false,
    /** A short, user-facing outcome or problem. Never contains keys or message bodies. */
    val notice: String? = null,
    val keyring: KeyringView = KeyringView.Unknown,
    val connect: ConnectView = ConnectView.Idle,
    val connections: List<ConnectionView> = emptyList(),
    val workspaces: List<WorkspaceView> = emptyList(),
    val activeWorkspaceId: String? = null,
    val navigation: NavigationView = NavigationView(),
    /** The open channel (and thread, when one is open) of the workspace in front. */
    val chat: ChatTargetView? = null,
    val conversation: ConversationView = ConversationView(),
    /** The composer text of [chat], kept as a durable draft. */
    val draft: String = "",
    /** A conversation left open in an earlier run, offered instead of reopened automatically (Mac startup behaviour). */
    val resume: ResumeOffer? = null,
    val sync: SyncView = SyncView(),
    /** The conversation tabs of the workspace in front, in order. Empty while locked or with no workspace open. */
    val tabs: List<TabView> = emptyList(),
    /** The thread open beside the channel in front (contextual thread panel), with its own messages and draft. */
    val panel: ThreadPanelView? = null,
    /** Every conversation of the workspace in front, newest first (Mac Chat inbox and Deck's Latest updates). */
    val inbox: InboxView = InboxView(),
    /** A full-text search of the downloaded conversations, while the Chat inbox has a query. */
    val inboxSearch: InboxSearchView? = null,
    /** The account's own display name in the workspace in front, when the workspace knows it. */
    val viewerName: String? = null,
) {
    val unlocked: Boolean get() = identity is IdentityView.Unlocked
    val activeWorkspace: WorkspaceView? get() = workspaces.firstOrNull { it.id == activeWorkspaceId }
}

sealed interface IdentityView {
    data object Loading : IdentityView
    /** No identity on this computer yet. */
    data object None : IdentityView
    /** An identity is here but cannot be read now (keyring locked, file unreadable). It is never replaced. */
    data class Unavailable(val reason: String) : IdentityView
    data class Locked(val npub: String) : IdentityView
    data class Unlocked(val npub: String) : IdentityView
}

sealed interface KeyringView {
    data object Unknown : KeyringView
    data object Available : KeyringView
    data class Unavailable(val reason: String) : KeyringView
}

sealed interface ConnectView {
    data object Idle : ConnectView
    data class Checking(val origin: String) : ConnectView
    /** Connected, and the account can choose from [ConnectionView.workspaces]. */
    data class Connected(val connectionId: String, val server: String) : ConnectView
    /** Connected, but this account is not a member of any workspace there yet. */
    data class NoWorkspaces(val connectionId: String, val server: String, val accountNpub: String) : ConnectView
    data class Failed(val origin: String, val message: String) : ConnectView
}

data class ConnectionView(val id: String, val origin: String, val server: String)

data class WorkspaceView(
    /** The boundary ID: server origin, account, application and workspace together. */
    val id: String,
    val connectionId: String,
    val workspaceId: String,
    val label: String,
    val server: String,
    val enabled: Boolean,
    val accessRemoved: Boolean,
)

data class NavigationView(val loaded: Boolean = false, val groups: List<ScopeView> = emptyList()) {
    fun channel(id: String): ChannelView? = groups.asSequence().flatMap { it.channels }.firstOrNull { it.id == id }
}

data class ScopeView(val id: String, val name: String, val directMessages: Boolean, val channels: List<ChannelView>)

data class ChannelView(val id: String, val scopeId: String, val label: String, val unread: Boolean)

data class ChatTargetView(
    val workspaceId: String,
    val channelId: String,
    val channelLabel: String,
    val threadId: String? = null,
    val threadTitle: String? = null,
) {
    /** The same channel or thread of the same workspace (labels may differ). */
    fun sameConversation(other: ChatTargetView): Boolean =
        workspaceId == other.workspaceId && channelId == other.channelId && threadId == other.threadId
}

data class ConversationView(
    /** True once the local store has answered for the open conversation (it may still be empty). */
    val loaded: Boolean = false,
    val messages: List<MessageView> = emptyList(),
    val pending: List<PendingView> = emptyList(),
    /** True while the server is being asked for messages of this conversation. */
    val fetching: Boolean = false,
    val fetchProblem: String? = null,
)

data class MessageView(
    val id: String,
    val sender: String,
    val mine: Boolean,
    val body: String,
    val createdAt: String,
    /** Set for a channel post that starts a thread with replies. */
    val threadId: String?,
    val replyCount: Int,
)

/** A message written here that the server has not acknowledged yet. */
data class PendingView(val id: String, val body: String, val state: PendingState, val problem: String?)

enum class PendingState {
    /** Saved here and waiting for the outbox to sign and send it (for example while offline). */
    Waiting,
    Sending,
    /** A send failed for a reason that may pass (network); the outbox tries again. */
    Retrying,
    /** The server refused it; it stays until the person retries, edits or removes it. */
    Failed,
}

data class ResumeOffer(val workspaceId: String, val channelId: String, val channelLabel: String, val threadId: String?)

data class SyncView(val active: Boolean = false, val problem: String? = null)

/** A conversation tab. [title] comes from local navigation; the tab itself holds IDs only. */
data class TabView(
    val key: TabKey,
    val title: String,
    /** This tab's conversation is the one in front. */
    val active: Boolean,
    val unread: Boolean,
    /** A thread is open in the panel beside this tab's channel. */
    val hasPanel: Boolean,
)

/** The thread panel: a thread of the channel in front, observed beside it. */
data class ThreadPanelView(
    /** Always a thread ([ChatTargetView.threadId] is set). */
    val target: ChatTargetView,
    val conversation: ConversationView = ConversationView(),
    /** The panel composer's text, kept as the thread's own durable draft. */
    val draft: String = "",
)

/** The conversation inbox of the workspace in front, read from the local store. */
data class InboxView(
    /** True once the local store has answered for the workspace in front (it may still be empty). */
    val loaded: Boolean = false,
    val rows: List<ConversationSummaryView> = emptyList(),
)

/** One conversation card: a thread (or a standalone channel message, [threadId] null) and its latest activity. */
data class ConversationSummaryView(
    val id: String,
    /** Null for a channel message that has not started a thread; it opens in its channel. */
    val threadId: String?,
    val channelId: String,
    val channelLabel: String,
    val directMessage: Boolean,
    val title: String,
    /** Display names of the people in it, oldest first, at most a few. */
    val participants: List<String>,
    val replyCount: Int,
    val excerpt: String,
    /** ISO-8601 time of the latest message. */
    val latestAt: String,
    val unread: Boolean,
    val mine: Boolean,
)

/** Results of a search of the downloaded conversations. [problem] explains a query that cannot be searched. */
data class InboxSearchView(
    val query: String,
    val loaded: Boolean = false,
    val rows: List<ConversationSummaryView> = emptyList(),
    val problem: String? = null,
)

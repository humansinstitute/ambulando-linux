package studio.otherstuff.ambulando.linux.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class ThemePreference(val label: String) {
    @SerialName("system") System("System"),
    @SerialName("light") Light("Light"),
    @SerialName("dark") Dark("Dark"),
}

/**
 * Text size steps, like the Mac's Increase/Decrease/Actual Text Size.
 * Step 0 is the default size.
 */
object TextScale {
    private val factors = listOf(0.85f, 0.92f, 1.0f, 1.1f, 1.2f, 1.35f, 1.5f)
    private const val DEFAULT_INDEX = 2
    val minStep = -DEFAULT_INDEX
    val maxStep = factors.lastIndex - DEFAULT_INDEX

    fun clamp(step: Int): Int = step.coerceIn(minStep, maxStep)
    fun factor(step: Int): Float = factors[clamp(step) + DEFAULT_INDEX]
}

/**
 * Non-secret, device-local interface preferences. Keys, tokens and grants never
 * belong here; they go to the desktop secret service.
 */
@Serializable
data class UiPreferences(
    val schema: Int = CURRENT_SCHEMA,
    val theme: ThemePreference = ThemePreference.System,
    val textScaleStep: Int = 0,
    val sidebarVisible: Boolean = true,
    val lastRoute: String? = null,
    val showChat: Boolean = true,
    val showAgents: Boolean = false,
    val showContext: Boolean = false,
    /** Inline sidebar width (dp), set by dragging or keyboard-resizing its divider. */
    val sidebarWidth: Float = PaneSizing.SIDEBAR_DEFAULT,
    /** Thread panel width (dp) beside a conversation. */
    val panelWidth: Float = PaneSizing.PANEL_DEFAULT,
    /** The thread panel is collapsed: the thread stays open and the conversation takes the width. */
    val panelCollapsed: Boolean = false,
) {
    val sections: SectionVisibility get() = SectionVisibility(chat = showChat, agents = showAgents, context = showContext)

    fun withSection(section: AppSection, visible: Boolean): UiPreferences = when (section) {
        AppSection.Chat -> copy(showChat = visible)
        AppSection.Agents -> copy(showAgents = visible)
        AppSection.Context -> copy(showContext = visible)
        else -> this
    }

    companion object {
        const val CURRENT_SCHEMA = 1

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

        fun encode(value: UiPreferences): String = json.encodeToString(serializer(), value)

        /** Decodes saved preferences. Unknown fields from newer builds are ignored. */
        fun decode(text: String): UiPreferences {
            val decoded = json.decodeFromString(serializer(), text)
            return decoded.copy(
                textScaleStep = TextScale.clamp(decoded.textScaleStep),
                sidebarWidth = PaneSizing.clampSidebar(decoded.sidebarWidth),
                panelWidth = PaneSizing.clampPanel(decoded.panelWidth),
            )
        }
    }
}

/** Loads and saves [UiPreferences]. Implementations live in `integration/`. */
interface PreferencesStore {
    fun load(): PreferencesLoad
    fun save(preferences: UiPreferences)
}

/** A load result that keeps a problem visible instead of hiding it. */
data class PreferencesLoad(val preferences: UiPreferences, val problem: String? = null)

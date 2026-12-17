package studio.otherstuff.ambulando.linux.core.artefacts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Starts sandboxed artefact viewer windows. The Linux implementation runs one
 * WebKitGTK viewer process per window (`integration/` `WebKitArtefactHost`);
 * tests use a fake. The viewer receives only the document bytes and a title:
 * never a URL, token, key, record ID or storage handle.
 */
interface ArtefactHost {
    /** Whether a viewer can run on this computer now. Never renders anything. */
    suspend fun availability(): ArtefactHostAvailability

    /**
     * Starts one viewer window for [spec] (from [ArtefactHostPolicy.hostSpec]).
     * [listener] is called from a background thread. Throws when the viewer cannot start.
     */
    fun open(spec: JsonObject, listener: ArtefactWindowListener): ArtefactWindowHandle
}

sealed interface ArtefactHostAvailability {
    data class Available(val detail: String) : ArtefactHostAvailability

    /** The viewer cannot run; nothing is shown (fail closed). [advice] says what to install, when known. */
    data class Unavailable(val reason: String, val advice: String?) : ArtefactHostAvailability
}

interface ArtefactWindowHandle {
    val alive: Boolean

    /** Closes the window and ends its process. Safe to call more than once and from any thread. */
    fun close()
}

interface ArtefactWindowListener {
    fun onEvent(event: ArtefactHostEvent)

    /** Called once, when the viewer process has ended. */
    fun onExit(exit: ArtefactHostExit)
}

/** How a viewer process ended. [requested] is true when the app asked it to close. */
data class ArtefactHostExit(val code: Int?, val requested: Boolean, val lastClosedReason: String?)

/** What a viewer reports on stdout, one JSON object per line. Unknown events are ignored. */
sealed interface ArtefactHostEvent {
    data class Ready(val webkit: String?, val display: String?) : ArtefactHostEvent
    data object Loaded : ArtefactHostEvent
    data class NavigationRefused(val url: String, val userGesture: Boolean, val newWindow: Boolean) : ArtefactHostEvent
    data class PopupRefused(val url: String) : ArtefactHostEvent
    data class PermissionDenied(val kind: String) : ArtefactHostEvent
    data object DownloadRefused : ArtefactHostEvent
    data object WebProcessTerminated : ArtefactHostEvent
    data class Closed(val reason: String) : ArtefactHostEvent
    data class Failed(val message: String) : ArtefactHostEvent
    data class SelfTest(val raw: JsonObject) : ArtefactHostEvent

    companion object {
        /** Longest line accepted from a viewer; its events are small. */
        const val MAX_LINE = 64 * 1024

        /** Parses one viewer line. Null for oversized, malformed or unknown lines. */
        fun parse(line: String): ArtefactHostEvent? {
            if (line.length > MAX_LINE) return null
            val o = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return null
            fun str(key: String, max: Int = 256): String? = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.take(max)
            fun flag(key: String): Boolean = (o[key] as? JsonPrimitive)?.booleanOrNull == true
            return when (str("event")) {
                "ready" -> Ready(str("webkit", 32), str("display", 64))
                "loaded" -> Loaded
                "navigation-refused" -> NavigationRefused(str("url", ArtefactHostPolicy.MAX_URL).orEmpty(), flag("user_gesture"), flag("new_window"))
                "popup-refused" -> PopupRefused(str("url", ArtefactHostPolicy.MAX_URL).orEmpty())
                "permission-denied" -> PermissionDenied(str("kind", 64).orEmpty())
                "download-refused" -> DownloadRefused
                "web-process-terminated" -> WebProcessTerminated
                "closed" -> Closed(str("reason", 64).orEmpty())
                "error" -> Failed(str("message", 512).orEmpty())
                "selftest" -> SelfTest(o)
                else -> null
            }
        }
    }
}

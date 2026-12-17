package studio.otherstuff.ambulando.linux.core.artefacts

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import studio.otherstuff.ambulando.core.browser.WebContentPolicy

/**
 * How Linux shows an ordinary interactive HTML artefact. Behaviour matches the Mac
 * (`ToolboxViews.swift` `htmlArtefactCSP`, a non-persistent WKWebView that may not
 * navigate) and Android (`SandboxedHtml.kt`, which mirrors sol `CANVAS_HTML_CSP`).
 *
 * The artefact runs its own inline script but gets no signer, bridge, network,
 * storage, frames, forms, popups or navigation. Product UI stays in Compose: the
 * artefact renders only in a separate, sandboxed viewer process (see
 * `integration/artefact-host/`). Three independent layers refuse network access:
 * this CSP, the viewer's built-in WebKit content filter and the viewer's
 * navigation policy. The viewer refuses any document that does not start with
 * [documentPrefix], so the CSP cannot be left out by mistake.
 */
object ArtefactHostPolicy {
    /** Byte-identical to Mac, Android and sol; `ArtefactHostPolicyTest` checks it against the sibling sources when present. */
    const val CSP = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; " +
        "connect-src 'none'; media-src data: blob:; frame-src 'none'; child-src 'none'; object-src 'none'; form-action 'none'; base-uri 'none'"

    /** Android/sol link and form guard: in-page anchors scroll, everything else is swallowed; `window.open` returns null. */
    private const val GUARD = "<script>(()=>{const stop=e=>{const l=e.target&&e.target.closest&&e.target.closest('a[href],form');if(l){e.preventDefault();" +
        "e.stopImmediatePropagation();const h=e.type==='click'&&l.getAttribute('href');if(h&&h[0]==='#'&&h.length>1){let t=null;try{t=document.getElementById(" +
        "decodeURIComponent(h.slice(1)))}catch{}if(t)t.scrollIntoView({block:'start'})}}};addEventListener('click',stop,true);addEventListener('submit',stop,true);" +
        "window.open=()=>null;})();</script>"

    /** Largest artefact handed to the viewer (the server still validates the File). */
    const val MAX_HTML_BYTES = 8 * 1024 * 1024

    /** Wayland app_id and X11 WM_CLASS of viewer windows, distinct from the main window's `ambulando`. */
    const val WINDOW_APP_ID = "studio.otherstuff.ambulando.ArtefactHost"

    /** Version of the app↔viewer JSON-lines protocol. The viewer refuses any other. */
    const val PROTOCOL = 2

    const val MAX_TITLE = 200

    /** Every document starts with exactly this; the viewer checks it before loading anything. */
    val documentPrefix: String = "<!doctype html><html><head><meta charset=\"utf-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"$CSP\">"

    /**
     * The document the viewer loads, built as Android builds it: our head (charset,
     * CSP, no-referrer, viewport, guard), then the artefact inside `<body>`.
     */
    fun document(html: String): String {
        require(html.toByteArray(Charsets.UTF_8).size <= MAX_HTML_BYTES) { "artefact too large for the viewer" }
        return documentPrefix + "<meta name=\"referrer\" content=\"no-referrer\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><style>html,body{margin:0;min-height:100%;font:14px system-ui;color:#172235;background:#fff}" +
            "*{box-sizing:border-box}</style>$GUARD</head><body>$html</body></html>"
    }

    /** A window title from an untrusted File name: no control characters, bounded length. */
    fun windowTitle(name: String): String {
        val clean = name.filterNot { it.isISOControl() || it == ' ' || it == ' ' }.trim().take(MAX_TITLE)
        return clean.ifEmpty { "Artefact" }
    }

    /**
     * The single message the viewer reads on stdin. The viewer owns every WebKit
     * setting, the content filter and the navigation policy; nothing here can loosen them.
     */
    fun hostSpec(title: String, html: String): JsonObject = buildJsonObject {
        put("protocol", PROTOCOL)
        put("title", windowTitle(title))
        put("app_id", WINDOW_APP_ID)
        put("document", document(html))
    }

    /**
     * A navigation the viewer refused. Only plain HTTPS (not FIPS, no credentials)
     * may be offered to the system browser, and only after the person confirms.
     */
    data class RefusedNavigation(val url: String, val offerExternal: String?)

    fun refused(url: String): RefusedNavigation =
        RefusedNavigation(url.take(MAX_URL), WebContentPolicy.launchURL(url)?.toString()?.takeIf { it.length <= MAX_URL })

    const val MAX_URL = 2048
}

package studio.otherstuff.ambulando.linux.core.artefacts

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.test.assertFailsWith

class ArtefactHostPolicyTest {
    private val home = System.getProperty("user.home")

    /** The CSP must stay byte-identical to the Mac and Android hosts. Read-only check of the sibling sources; skipped where they are absent. */
    @Test fun cspMatchesMacAndAndroidSources() {
        val mac = File("$home/code/ambulando/native-ip/Ambulando/Views/ToolboxViews.swift")
        val android = File("$home/code/ambulando/android/app/src/main/kotlin/studio/otherstuff/ambulando/app/web/SandboxedHtml.kt")
        assumeTrue(mac.isFile && android.isFile)
        val macCsp = Regex("htmlArtefactCSP = \"([^\"]+)\"").find(mac.readText())!!.groupValues[1]
        val androidCsp = Regex("const val CSP = \"([^\"]+)\" \\+\\s*\"([^\"]+)\"").find(android.readText())!!.let { it.groupValues[1] + it.groupValues[2] }
        assertEquals(macCsp, ArtefactHostPolicy.CSP)
        assertEquals(androidCsp, ArtefactHostPolicy.CSP)
    }

    @Test fun documentStartsWithThePrefixTheViewerRequires() {
        val doc = ArtefactHostPolicy.document("<h1 id=t>Hi</h1><script>document.title='x'</script>")
        assertTrue(doc.startsWith(ArtefactHostPolicy.documentPrefix))
        assertTrue(ArtefactHostPolicy.documentPrefix.contains("content=\"${ArtefactHostPolicy.CSP}\""))
        val body = doc.indexOf("<body>")
        assertTrue(doc.indexOf("no-referrer") in 0 until body)
        assertTrue("guard installed before artefact script", doc.indexOf("window.open=()=>null") in 0 until body)
        assertTrue(doc.endsWith("<h1 id=t>Hi</h1><script>document.title='x'</script></body></html>"))
    }

    @Test fun guardKeepsInPageAnchorsAndFormsButLeavesOtherLinksToTheViewer() {
        val head = ArtefactHostPolicy.document("").substringBefore("<body>")
        // Only '#' anchors are intercepted on click; every other link reaches the viewer, which refuses and reports it.
        assertTrue(head.contains("h[0]==='#'){e.preventDefault()"))
        assertTrue("links must not be swallowed wholesale", !head.contains("closest('a[href],form')"))
        assertTrue("forms never submit", head.contains("addEventListener('submit',e=>{e.preventDefault()"))
    }

    @Test fun artefactMarkupCannotRemoveTheHeadPolicy() {
        // Whatever the artefact contains comes after our head; the CSP meta is already parsed when it runs.
        val doc = ArtefactHostPolicy.document("</head><meta http-equiv=\"Content-Security-Policy\" content=\"default-src *\">")
        assertTrue(doc.indexOf(ArtefactHostPolicy.CSP) < doc.indexOf("default-src *"))
    }

    @Test fun refusesOversizedArtefacts() {
        assertFailsWith<IllegalArgumentException> { ArtefactHostPolicy.document("a".repeat(ArtefactHostPolicy.MAX_HTML_BYTES + 1)) }
    }

    @Test fun windowTitlesAreCleanAndBounded() {
        assertEquals("Report", ArtefactHostPolicy.windowTitle("Re\u0000po\nrt"))
        assertEquals("Artefact", ArtefactHostPolicy.windowTitle("\u0007\t "))
        assertEquals(ArtefactHostPolicy.MAX_TITLE, ArtefactHostPolicy.windowTitle("x".repeat(500)).length)
    }

    @Test fun refusedNavigationOffersOnlyPlainHttpsToTheSystemBrowser() {
        assertEquals("https://example.org/a", ArtefactHostPolicy.refused("https://example.org/a").offerExternal)
        assertNull(ArtefactHostPolicy.refused("http://example.org/").offerExternal)
        assertNull(ArtefactHostPolicy.refused("https://user:pw@example.org/").offerExternal)
        assertNull(ArtefactHostPolicy.refused("http://npub1qqq.fips/").offerExternal)
        assertNull(ArtefactHostPolicy.refused("javascript:alert(1)").offerExternal)
        assertNull(ArtefactHostPolicy.refused("file:///etc/passwd").offerExternal)
        assertEquals(2048, ArtefactHostPolicy.refused("https://e.org/" + "a".repeat(5000)).url.length)
    }

    @Test fun hostSpecCarriesOnlyProtocolTitleAndDocument() {
        val spec = ArtefactHostPolicy.hostSpec("T\u0000itle", "<p>x</p>")
        assertEquals(setOf("protocol", "title", "app_id", "document"), spec.keys)
        assertEquals("2", spec["protocol"]!!.jsonPrimitive.content)
        assertEquals("Title", spec["title"]!!.jsonPrimitive.content)
        assertEquals(ArtefactHostPolicy.WINDOW_APP_ID, spec["app_id"]!!.jsonPrimitive.content)
    }

    @Test fun parsesViewerEventsAndIgnoresAnythingElse() {
        assertEquals(ArtefactHostEvent.Loaded, ArtefactHostEvent.parse("""{"event":"loaded"}"""))
        assertEquals(
            ArtefactHostEvent.NavigationRefused("https://a.example/", userGesture = true, newWindow = false),
            ArtefactHostEvent.parse("""{"event":"navigation-refused","url":"https://a.example/","user_gesture":true,"new_window":false}"""),
        )
        assertEquals(ArtefactHostEvent.Closed("window"), ArtefactHostEvent.parse("""{"event":"closed","reason":"window"}"""))
        assertNull(ArtefactHostEvent.parse("""{"event":"unknown"}"""))
        assertNull(ArtefactHostEvent.parse("not json"))
        assertNull(ArtefactHostEvent.parse("""{"event":"loaded","x":"""" + "a".repeat(ArtefactHostEvent.MAX_LINE) + "\"}"))
        val long = ArtefactHostEvent.parse("""{"event":"navigation-refused","url":"https://a.example/${"b".repeat(5000)}"}""") as ArtefactHostEvent.NavigationRefused
        assertEquals(ArtefactHostPolicy.MAX_URL, long.url.length)
        assertEquals(false, long.userGesture)
    }
}

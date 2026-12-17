package studio.otherstuff.ambulando.linux.core.artefacts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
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
import studio.otherstuff.ambulando.core.nostr.NostrEvent
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.core.nostr.SignatureVerifier
import studio.otherstuff.ambulando.core.nostr.WireJson
import studio.otherstuff.ambulando.core.sample.SampleHosts
import studio.otherstuff.ambulando.core.sample.SampleIds
import studio.otherstuff.ambulando.core.sample.SampleTower
import studio.otherstuff.ambulando.core.store.files
import studio.otherstuff.ambulando.core.transport.HttpRequest
import studio.otherstuff.ambulando.core.transport.HttpResponse
import studio.otherstuff.ambulando.core.transport.HttpTransport
import studio.otherstuff.ambulando.linux.core.agents.AgentsProblem
import studio.otherstuff.ambulando.linux.core.agents.AutopilotControlPlane
import studio.otherstuff.ambulando.linux.core.agents.RuntimeAgentsSource
import studio.otherstuff.ambulando.linux.core.session.ConnectView
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionEnvironment
import studio.otherstuff.ambulando.linux.core.session.SessionState
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The production artefact and agent sources over a real [LinuxSession] and
 * Android `core`, against Android's in-process SampleTower (NIP-98 checked,
 * real SQLite partitions). A synthetic HTML file is seeded into the sample
 * workspace. Routes SampleTower lacks (the Autopilot connection records and
 * Autopilot itself) are served by [Overlay] with synthetic keys. Simulated
 * evidence only, never a live NStack or Autopilot result.
 */
class RuntimeSourcesFixtureTest {
    @get:Rule val temp = TemporaryFolder()

    private lateinit var tower: SampleTower
    private lateinit var overlay: Overlay
    private lateinit var identity: IdentityService
    private lateinit var session: LinuxSession
    private lateinit var nsec: String
    private lateinit var npub: String
    private lateinit var htmlId: String
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val html = "<h1>Synthetic report</h1><button onclick=\"this.textContent='1'\">0</button>"

    private val installationSecret = ByteArray(32) { 0x22 }
    private val installationNpub = NostrKeys.npub(NostrKeys.publicKeyHex(installationSecret))!!
    private val installationId = AutopilotControlPlane.installationId(installationNpub)!!
    private val botNpub = NostrKeys.npub(NostrKeys.publicKeyHex(ByteArray(32) { 0x33 }))!!

    /** SampleTower plus the routes it does not have. Every Autopilot read must carry a valid NIP-98 event of the account. */
    inner class Overlay(private val inner: SampleTower) : HttpTransport {
        var owner: String? = null
        var tamperHtml = false
        var registrationOwner: String? = null
        val autopilotRequests = CopyOnWriteArrayList<Pair<String, NostrEvent?>>()

        private fun json(status: Int, body: String) = HttpResponse(status, body.toByteArray(), mapOf("Content-Type" to "application/json"))

        override suspend fun send(request: HttpRequest): HttpResponse {
            val url = request.url
            val runtime = session.runtimes.runtime(session.state.value.activeWorkspaceId ?: "")
            if (url.startsWith("https://autopilot.example/")) {
                val auth = request.headers.entries.firstOrNull { it.key.equals("Authorization", true) }?.value
                val event = auth?.removePrefix("Nostr ")?.let { WireJson.decodeFromString(NostrEvent.serializer(), String(Base64.getDecoder().decode(it))) }
                autopilotRequests += "${request.method} ${url.removePrefix("https://autopilot.example")}" to event
                if (event == null || !SignatureVerifier.verify(event) || event.kind != 27235 ||
                    event.tags.firstOrNull { it.firstOrNull() == "u" }?.getOrNull(1) != url
                ) return json(401, """{"error":"nip98-authentication-required"}""")
                val o = owner!!
                return when (url.removePrefix("https://autopilot.example")) {
                    AutopilotControlPlane.healthPath(o) -> json(200, """{"ok":true,"installation_id":"$installationId","installation_npub":"$installationNpub","api_version":1}""")
                    AutopilotControlPlane.agentsPath(o) -> json(200, """{"installation_id":"$installationId","agents":[{"agent_id":"helper","bot_npub":"$botNpub","name":"Synthetic helper","description":"Fixture","can_instruct":false}]}""")
                    else -> json(404, "{}")
                }
            }
            if (runtime != null && url.contains("/workspaces/${runtime.workspace.id}/app-registration")) {
                val identityBlock = identityJson(runtime.workspace.id, registrationOwner ?: runtime.workspace.ownerNpub!!, runtime.workspace.appNpub, runtime.connection.towerNpub)
                return json(200, """{"identity":$identityBlock,"registration":{"installed":true,"enabled":true,"app_npub":"${runtime.workspace.appNpub}"}}""")
            }
            if (runtime != null && url.contains("/workspaces/${runtime.workspace.id}/autopilot-connections")) {
                val identityBlock = identityJson(runtime.workspace.id, runtime.workspace.ownerNpub!!, runtime.workspace.appNpub, runtime.connection.towerNpub)
                return json(200, """{"identity":$identityBlock,"autopilot_connections":[
                    {"id":"conn-1","workspace_id":"${runtime.workspace.id}","installation_id":"$installationId","display_name":"Desk Autopilot","https_endpoint":"https://autopilot.example","archived_at":null,"metadata":{"installation_npub":"$installationNpub"}},
                    {"id":"conn-old","workspace_id":"${runtime.workspace.id}","installation_id":"autopilot_old","display_name":"Old","https_endpoint":"https://old.example","archived_at":"2026-01-01T00:00:00Z"}
                  ],"next_cursor":null}""")
            }
            val response = inner.send(request)
            if (tamperHtml && url.contains("/files/$htmlId/html") && response.status == 200) {
                val o = Json.parseToJsonElement(response.body.toString(Charsets.UTF_8)).jsonObject
                val content = o["content"]!!.jsonObject
                val changed = JsonObject(o + ("content" to JsonObject(content + ("html" to JsonPrimitive("<h1>Tampered</h1>")))))
                return HttpResponse(200, changed.toString().toByteArray(), response.headers)
            }
            return response
        }

        private fun identityJson(w: String, owner: String, app: String, tower: String?) =
            """{"workspace_id":"$w","workspace_owner_npub":"$owner","app_npub":"$app"${tower?.let { ",\"tower_service_npub\":\"$it\"" } ?: ""}}"""
    }

    private class MemoryKeyring {
        @Volatile var vaultSecret: ByteArray? = null
        @Volatile var sessionKey: SessionKey? = null
        val vault = object : VaultSecretStore {
            override fun read(): ByteArray? = vaultSecret?.copyOf()
            override fun write(data: ByteArray) { vaultSecret = data.copyOf() }
        }
        val session = object : SessionKeyStore {
            override fun read(): SessionKey? = sessionKey
            override fun write(key: SessionKey) { sessionKey = SessionKey.decode(key.encode()) }
            override fun delete() { sessionKey = null }
        }
    }

    @Before fun setUp() {
        tower = SampleTower(temp.newFolder("tower"))
        val secret = ByteArray(32)
        val random = SecureRandom()
        do { random.nextBytes(secret) } while (!NostrKeys.isValidSecret(secret))
        nsec = Bech32.encode("nsec", secret)
        npub = NostrKeys.npub(NostrKeys.publicKeyHex(secret))!!
        secret.fill(0)
        tower.prepare(npub)
        htmlId = tower.work.seedFile(SampleIds.GENERAL, SampleIds.SCOPE_AMBULANDO, "Synthetic report.html", html.toByteArray(), "text/html")
        overlay = Overlay(tower)
        val keyring = MemoryKeyring()
        val data = temp.newFolder("data")
        identity = IdentityService(File(File(data, "identity"), "vault.json"), keyring.vault, null, keyring.session)
        session = LinuxSession(SessionEnvironment(data, identity, overlay, tower.events, mainDispatcher = Dispatchers.Default), scope)
        session.start()
        await("no identity") { it.identity == IdentityView.None }
        session.importIdentity(nsec, "4826", "4826")
        await("unlocked") { it.identity == IdentityView.Unlocked(npub) }
        session.connect(SampleHosts.ORIGIN)
        val connected = await("workspaces") { it.connect is ConnectView.Connected && it.workspaces.any { w -> w.workspaceId == SampleIds.STUDIO } }
        session.openWorkspace(connected.workspaces.first { it.workspaceId == SampleIds.STUDIO }.id)
        await("navigation") { it.navigation.channel(SampleIds.GENERAL) != null }
        overlay.owner = session.runtimes.runtime(boundary())!!.workspace.ownerNpub
    }

    @After fun tearDown() = runBlocking {
        runCatching { session.close() }
        scope.cancel()
    }

    private fun boundary(): String = session.state.value.activeWorkspaceId!!

    private fun await(what: String, check: (SessionState) -> Boolean): SessionState = runBlocking {
        try {
            withTimeout(20_000) {
                while (!check(session.state.value)) delay(20)
                session.state.value
            }
        } catch (e: Exception) {
            throw AssertionError("Timed out waiting for $what; state was ${session.state.value}", e)
        }
    }

    private fun listed(source: RuntimeArtefactSource): ArtefactList = runBlocking {
        source.refresh(boundary(), SampleIds.SCOPE_AMBULANDO)
        withTimeout(20_000) { source.observe(boundary(), SampleIds.GENERAL).first { list -> list.html.any { it.fileId == htmlId } } }
    }

    @Test fun listsTheSeededHtmlArtefactFromLocalStateAndOpensItsVerifiedBytes() {
        val source = RuntimeArtefactSource(session.runtimes, identity)
        val list = listed(source)
        assertEquals(listOf("Synthetic report.html"), list.html.map { it.name })
        assertTrue(list.otherArtefacts >= 1, "the sample whiteboard is counted, not offered")
        val verified = runBlocking { source.html(boundary(), htmlId) }
        assertEquals(htmlId, verified.fileId)
        assertEquals(html, verified.html)
        // Ready for the viewer: our CSP head, then the artefact.
        val document = ArtefactHostPolicy.document(verified.html)
        assertTrue(document.startsWith(ArtefactHostPolicy.documentPrefix) && document.contains(html))
    }

    @Test fun refusesBytesThatDoNotMatchTheirDigest() {
        val source = RuntimeArtefactSource(session.runtimes, identity)
        listed(source)
        overlay.tamperHtml = true
        val e = assertFailsWith<ArtefactProblem> { runBlocking { source.html(boundary(), htmlId) } }
        assertTrue(e.message!!.contains("digest"))
    }

    @Test fun refusesNonHtmlFilesAndUnknownIds() {
        val source = RuntimeArtefactSource(session.runtimes, identity)
        listed(source)
        val text = runBlocking { session.runtimes.runtime(boundary())!!.store.reader.files(SampleIds.STUDIO, SampleIds.GENERAL) }.first { it.displayName == "sync-results.txt" }
        assertFailsWith<ArtefactProblem> { runBlocking { source.html(boundary(), text.id) } }
        assertFailsWith<ArtefactProblem> { runBlocking { source.html(boundary(), "5a000000-0000-4000-8000-00000000dead") } }
    }

    @Test fun lockedAccountCannotReadArtefacts() {
        val source = RuntimeArtefactSource(session.runtimes, identity)
        listed(source)
        val boundary = boundary() // a locked session shows no workspace
        session.lock()
        await("locked") { it.identity is IdentityView.Locked }
        assertFailsWith<IdentityError> { runBlocking { source.html(boundary, htmlId) } }
    }

    /** End to end with the real session: the verified HTML reaches the viewer, and Lock closes the window. */
    @Test fun controllerOpensVerifiedHtmlAndLockClosesTheWindow() {
        val specs = CopyOnWriteArrayList<JsonObject>()
        val closed = CopyOnWriteArrayList<String>()
        val host = object : ArtefactHost {
            override suspend fun availability() = ArtefactHostAvailability.Available("WebKitGTK fixture")
            override fun open(spec: JsonObject, listener: ArtefactWindowListener): ArtefactWindowHandle {
                specs += spec
                listener.onEvent(ArtefactHostEvent.Loaded)
                return object : ArtefactWindowHandle {
                    @Volatile override var alive = true
                    override fun close() { if (alive) { alive = false; closed += "closed"; listener.onExit(ArtefactHostExit(0, true, "app-request")) } }
                }
            }
        }
        val controller = ArtefactsController(session.state, RuntimeArtefactSource(session.runtimes, identity), host, scope) { null }
        controller.start()
        runBlocking {
            withTimeout(20_000) { controller.state.first { it.loaded } }
            controller.refresh() // as the screen does when it comes to the front
            withTimeout(20_000) { controller.state.first { s -> s.items.any { it.fileId == htmlId } && s.viewer is ViewerAvailability.Available } }
            controller.open(htmlId)
            withTimeout(20_000) { controller.state.first { it.windows.size == 1 } }
        }
        val document = (specs.single()["document"] as JsonPrimitive).content
        assertTrue(document.startsWith(ArtefactHostPolicy.documentPrefix) && document == ArtefactHostPolicy.document(html), "the exact saved bytes behind the CSP")
        session.lock()
        await("locked") { it.identity is IdentityView.Locked }
        runBlocking { withTimeout(10_000) { controller.state.first { it.windows.isEmpty() && it.items.isEmpty() } } }
        assertEquals(1, closed.size)
    }

    @Test fun readsStoredConnectionsAndAutopilotStatusSignedByTheAccount() {
        val agents = RuntimeAgentsSource(session.runtimes, identity, overlay)
        val stored = runBlocking { agents.storedConnections(boundary()) }
        assertEquals(listOf("conn-1"), stored.map { it.id }, "archived connections are dropped")
        val target = AutopilotControlPlane.selectTarget(stored, null, null, emptyList()) as AutopilotControlPlane.Target.Endpoint
        val status = runBlocking { agents.status(boundary(), target) }
        assertEquals(installationId, status.installationId)
        assertEquals(listOf("Synthetic helper"), status.agents.map { it.name })
        val owner = overlay.owner!!
        assertEquals(
            listOf("GET " + AutopilotControlPlane.healthPath(owner), "GET " + AutopilotControlPlane.agentsPath(owner)),
            overlay.autopilotRequests.map { it.first },
        )
        overlay.autopilotRequests.forEach { (_, event) -> assertEquals(NostrKeys.publicKeyHex(npub), event!!.pubkey, "signed by the account, never another identity") }
    }

    @Test fun storedConnectionsMustMatchTheWorkspaceIdentity() {
        val agents = RuntimeAgentsSource(session.runtimes, identity, overlay)
        overlay.registrationOwner = NostrKeys.npub(NostrKeys.publicKeyHex(ByteArray(32) { 0x44 }))
        assertFailsWith<AgentsProblem> { runBlocking { agents.storedConnections(boundary()) } }
    }

    @Test fun lockedAccountCannotReadAutopilot() {
        val agents = RuntimeAgentsSource(session.runtimes, identity, overlay)
        val stored = runBlocking { agents.storedConnections(boundary()) }
        val target = AutopilotControlPlane.selectTarget(stored, null, null, emptyList()) as AutopilotControlPlane.Target.Endpoint
        val boundary = boundary()
        session.lock()
        await("locked") { it.identity is IdentityView.Locked }
        assertFailsWith<AgentsProblem> { runBlocking { agents.status(boundary, target) } }
        assertTrue(overlay.autopilotRequests.isEmpty())
    }
}

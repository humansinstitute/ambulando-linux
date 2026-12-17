package studio.otherstuff.ambulando.linux.core.agents

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import studio.otherstuff.ambulando.core.nostr.EventSigner
import studio.otherstuff.ambulando.core.nostr.NostrEvent
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.core.nostr.SignatureVerifier
import studio.otherstuff.ambulando.core.nostr.WireJson
import studio.otherstuff.ambulando.core.transport.OkHttpTransport
import studio.otherstuff.ambulando.core.transport.TowerOrigin
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * Ported from the M1C proof. Isolated Autopilot control-plane fixture: response shapes from Autopilot `src/control-plane/fixtures.ts` /
 * `contracts.ts`, served by MockWebServer behind the real Android `OkHttpTransport` (no redirects, no cookies).
 * Keys are synthetic constants; no real identity or service is involved.
 */
class AutopilotControlPlaneTest {
    private lateinit var server: MockWebServer
    private val userSecret = ByteArray(32) { 0x11 }
    private val installationSecret = ByteArray(32) { 0x22 }
    private val botSecret = ByteArray(32) { 0x33 }
    private val user = NostrKeys.npub(NostrKeys.publicKeyHex(userSecret))!!
    private val installationNpub = NostrKeys.npub(NostrKeys.publicKeyHex(installationSecret))!!
    private val botNpub = NostrKeys.npub(NostrKeys.publicKeyHex(botSecret))!!
    private val installationId = AutopilotControlPlane.installationId(installationNpub)!!
    private val origin = TowerOrigin("https://autopilot.example")
    private val signer = EventSigner { t -> NostrKeys.sign(t, userSecret) }

    private var health: () -> MockResponse = { json(200, """{"ok":true,"installation_id":"$installationId","installation_npub":"$installationNpub","api_version":1}""") }
    private var agents: () -> MockResponse = {
        json(200, """{"installation_id":"$installationId","agents":[
          {"agent_id":"wm21","bot_npub":"$botNpub","name":"Rick","description":"Personal agent","can_instruct":true,
           "paths":{"overview":"/api/owners/$user/control-plane/v1/agents/wm21/overview","pipelines":"x","schedules":"x","triggers":"x"}},
          {"agent_id":"reader","bot_npub":"$botNpub","name":"Reader","description":"","can_instruct":false,"paths":{"overview":"x","pipelines":"x","schedules":"x","triggers":"x"}}]}""")
    }
    private val seen = mutableListOf<Pair<String, NostrEvent?>>()

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).setHeader("Content-Type", "application/json").body(body).build()

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val auth = request.headers["Authorization"]
                val event = auth?.removePrefix("Nostr ")?.let { WireJson.decodeFromString(NostrEvent.serializer(), String(Base64.getDecoder().decode(it))) }
                synchronized(seen) { seen += "${request.method} ${request.target}" to event }
                // Autopilot's own rule: unsigned reads are refused.
                if (event == null || !SignatureVerifier.verify(event) || event.kind != 27235) return json(401, """{"error":"nip98-authentication-required"}""")
                val u = event.tags.firstOrNull { it.firstOrNull() == "u" }?.getOrNull(1)
                if (u != "https://autopilot.example" + request.target) return json(401, """{"error":"nip98-url-mismatch"}""")
                return when (request.target) {
                    AutopilotControlPlane.healthPath(user) -> health()
                    AutopilotControlPlane.agentsPath(user) -> agents()
                    else -> json(404, "{}")
                }
            }
        }
        server.start()
    }

    @After fun tearDown() = server.close()

    private fun reader(owner: String = user): AutopilotControlPlaneReader {
        val route = Interceptor { chain ->
            val r = chain.request()
            chain.proceed(r.newBuilder().url(r.url.newBuilder().scheme("http").host(server.hostName).port(server.port).build()).build())
        }
        val transport = OkHttpTransport(timeoutSeconds = 5, base = OkHttpClient.Builder().addInterceptor(route).build())
        return AutopilotControlPlaneReader(origin, owner, transport, Nip98Authorizer.of(signer))
    }

    @Test fun readsHealthAndAgentsWithExactSignedGets() = runBlocking<Unit> {
        val status = reader().status()
        assertEquals(installationId, status.installationId)
        assertEquals(installationNpub, status.installationNpub)
        assertEquals(listOf("wm21", "reader"), status.agents.map { it.agentId })
        assertEquals(listOf(true, false), status.agents.map { it.canInstruct })
        assertEquals(listOf("GET " + AutopilotControlPlane.healthPath(user), "GET " + AutopilotControlPlane.agentsPath(user)), seen.map { it.first })
        seen.forEach { (_, e) ->
            assertEquals(NostrKeys.publicKeyHex(userSecret), e!!.pubkey)
            assertEquals("GET", e.tags.first { it[0] == "method" }[1])
            assertTrue("reads carry no payload tag", e.tags.none { it[0] == "payload" })
        }
    }

    @Test fun installationIdMatchesAutopilotDerivation() {
        // Autopilot fixture convention: autopilot_<32 hex>
        assertTrue(Regex("^autopilot_[0-9a-f]{32}$").matches(installationId))
        assertEquals(null, AutopilotControlPlane.installationId("npub1notvalid"))
    }

    @Test fun refusesHealthWhoseIdDoesNotDeriveFromItsKey() = runBlocking<Unit> {
        health = { json(200, """{"ok":true,"installation_id":"autopilot_0123456789abcdef0123456789abcdef","installation_npub":"$installationNpub","api_version":1}""") }
        assertIs<AutopilotControlPlane.Failure.Malformed>(runCatching { reader().status() }.exceptionOrNull())
        assertEquals("agents never read after a bad health", 1, seen.size)
    }

    @Test fun refusesUnknownApiVersionAndNotOk() = runBlocking<Unit> {
        health = { json(200, """{"ok":true,"installation_id":"$installationId","installation_npub":"$installationNpub","api_version":2}""") }
        assertIs<AutopilotControlPlane.Failure.Malformed>(runCatching { reader().status() }.exceptionOrNull())
        health = { json(200, """{"ok":false,"installation_id":"$installationId","installation_npub":"$installationNpub","api_version":1}""") }
        assertIs<AutopilotControlPlane.Failure.Malformed>(runCatching { reader().status() }.exceptionOrNull())
    }

    @Test fun refusesDirectoryFromAnotherInstallationOrWithBadIdentity() = runBlocking<Unit> {
        agents = { json(200, """{"installation_id":"autopilot_ffffffffffffffffffffffffffffffff","agents":[]}""") }
        assertIs<AutopilotControlPlane.Failure.Malformed>(runCatching { reader().status() }.exceptionOrNull())
        agents = { json(200, """{"installation_id":"$installationId","agents":[{"agent_id":"a","bot_npub":"npub1bad","name":"x","can_instruct":true}]}""") }
        assertIs<AutopilotControlPlane.Failure.Malformed>(runCatching { reader().status() }.exceptionOrNull())
        agents = { json(200, """{"installation_id":"$installationId","agents":[{"agent_id":"a","bot_npub":"$botNpub"},{"agent_id":"a","bot_npub":"$botNpub"}]}""") }
        assertIs<AutopilotControlPlane.Failure.Malformed>(runCatching { reader().status() }.exceptionOrNull())
    }

    @Test fun mapsAuthorityFailures() = runBlocking<Unit> {
        health = { json(403, """{"error":"control-plane-read-authority-required","requiredScope":"control-plane:read"}""") }
        assertIs<AutopilotControlPlane.Failure.NoReadAuthority>(runCatching { reader().status() }.exceptionOrNull())
        health = { json(401, """{"error":"nip98-authentication-required"}""") }
        assertIs<AutopilotControlPlane.Failure.NotAuthenticated>(runCatching { reader().status() }.exceptionOrNull())
        health = { json(503, """{"error":"installation-identity-unavailable"}""") }
        assertIs<AutopilotControlPlane.Failure.Unavailable>(runCatching { reader().status() }.exceptionOrNull())
    }

    @Test fun neverFollowsARedirectWithASignedRequest() = runBlocking<Unit> {
        health = { MockResponse.Builder().code(302).setHeader("Location", "https://elsewhere.example/steal").build() }
        assertIs<AutopilotControlPlane.Failure.Redirected>(runCatching { reader().status() }.exceptionOrNull())
        assertEquals(1, server.requestCount)
    }

    @Test fun storedConnectionMustBeTheSameInstallation() = runBlocking<Unit> {
        val other = AutopilotControlPlane.StoredConnection("c1", "Autopilot", "autopilot_ffffffffffffffffffffffffffffffff", "https://autopilot.example", null)
        assertIs<AutopilotControlPlane.Failure.DifferentInstallation>(runCatching { reader().status(other) }.exceptionOrNull())
        val same = AutopilotControlPlane.StoredConnection("c1", "Autopilot", installationId, "https://autopilot.example", installationNpub)
        assertEquals(installationId, reader().status(same).installationId)
    }

    @Test fun ownerMustBeAValidNpub() {
        assertFailsWith<IllegalArgumentException> { reader("not-an-npub") }
    }

    @Test fun targetSelectionFollowsMacPrecedence() {
        val a = AutopilotControlPlane.StoredConnection("a", "A", installationId, "https://a.example", null)
        val b = AutopilotControlPlane.StoredConnection("b", "B", installationId, "https://b.example", null)
        fun sel(stored: List<AutopilotControlPlane.StoredConnection>, id: String?, addr: String?, adv: List<String>) = AutopilotControlPlane.selectTarget(stored, id, addr, adv)
        // Explicit address wins and is matched to a stored record.
        val explicit = sel(listOf(a, b), null, "https://b.example", listOf("https://hint.example"))
        assertIs<AutopilotControlPlane.Target.Endpoint>(explicit); assertEquals("b", explicit.stored?.id)
        // One stored connection is used without asking; two need a choice.
        assertEquals("https://a.example", (sel(listOf(a), null, null, emptyList()) as AutopilotControlPlane.Target.Endpoint).origin.url)
        assertIs<AutopilotControlPlane.Target.NeedsChoice>(sel(listOf(a, b), null, null, emptyList()))
        assertEquals("b", (sel(listOf(a, b), "b", null, emptyList()) as AutopilotControlPlane.Target.Endpoint).stored?.id)
        // Descriptor hint only when nothing is stored; never several.
        assertEquals("https://hint.example", (sel(emptyList(), null, null, listOf("https://hint.example")) as AutopilotControlPlane.Target.Endpoint).origin.url)
        assertIs<AutopilotControlPlane.Target.NeedsChoice>(sel(emptyList(), null, null, listOf("https://x.example", "https://y.example")))
        assertIs<AutopilotControlPlane.Target.NeedsChoice>(sel(emptyList(), null, null, emptyList()))
        // Plain HTTP and credentials are refused.
        assertIs<AutopilotControlPlane.Target.NeedsChoice>(sel(emptyList(), null, "http://insecure.example", emptyList()))
        assertIs<AutopilotControlPlane.Target.NeedsChoice>(sel(emptyList(), null, "https://u:p@a.example", emptyList()))
    }

    @Test fun recordsOnlyTheTwoReadPaths() = runBlocking<Unit> {
        reader().status()
        server.takeRequest(1, TimeUnit.SECONDS)
        assertTrue(seen.all { it.first.startsWith("GET /api/owners/$user/control-plane/v1/") })
    }
}

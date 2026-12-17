package studio.otherstuff.ambulando.linux.core.agents

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import studio.otherstuff.ambulando.core.crypto.NIP98
import studio.otherstuff.ambulando.core.nostr.EventSigner
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.core.nostr.Sha256Hex
import studio.otherstuff.ambulando.core.transport.HttpRequest
import studio.otherstuff.ambulando.core.transport.HttpTransport
import studio.otherstuff.ambulando.core.transport.TowerOrigin

/**
 * Read-only Autopilot discovery and status for the Linux Agents section.
 *
 * Contract: Autopilot `src/control-plane/contracts.ts` (InstallationHealthV1,
 * AgentDiscoveryV1) at `/api/owners/:ownerNpub/control-plane/v1/{health,agents}`
 * (GET, NIP-98; `control-plane:read` for an owner other than the signer). The
 * client rules port the Mac `NStackAgentSetup.swift` `discoverNStackAgents`:
 * installation ID derived from the installation key, stored-connection identity
 * match, at most one advertised service, the workspace owner as the profile
 * owner. Only two exact GET paths are ever signed, redirects are refused and
 * nothing is written. Starting, instructing or changing agents is out of scope.
 */
object AutopilotControlPlane {
    const val API_VERSION = 1
    const val MAX_BODY = 1_048_576
    const val MAX_AGENTS = 1000

    /** `autopilot_` + the first 32 hex of SHA-256 over the hex public key (Autopilot `installationIdForIdentity`). */
    fun installationId(installationNpub: String): String? =
        NostrKeys.publicKeyHex(installationNpub)?.let { "autopilot_" + Sha256Hex.of(it).take(32) }

    fun healthPath(owner: String) = "/api/owners/$owner/control-plane/v1/health"
    fun agentsPath(owner: String) = "/api/owners/$owner/control-plane/v1/agents"

    data class Agent(val agentId: String, val botNpub: String, val name: String, val description: String, val canInstruct: Boolean)
    data class Status(val origin: String, val installationId: String, val installationNpub: String, val agents: List<Agent>)

    sealed class Failure(message: String) : Exception(message) {
        class NotAuthenticated : Failure("Autopilot did not accept the signed request from your identity.")
        class NoReadAuthority : Failure("This Autopilot has not given your identity read access to this workspace owner's agents.")
        class Unavailable(status: Int) : Failure("Autopilot is unavailable (HTTP $status).")
        class Redirected(status: Int) : Failure("Autopilot answered with a redirect (HTTP $status). Signed requests are never sent elsewhere.")
        class Unexpected(status: Int) : Failure("Autopilot returned HTTP $status.")
        class Malformed(what: String) : Failure("Autopilot returned an unexpected $what.")
        class DifferentInstallation : Failure("This address belongs to a different Autopilot installation than the stored connection.")
        class Refused(what: String) : Failure("Refused: $what.")
    }

    /** A stored Autopilot connection of the workspace (NStack `autopilot_connections`). */
    data class StoredConnection(val id: String, val name: String, val installationId: String, val httpsEndpoint: String?, val installationNpub: String?)

    sealed interface Target {
        data class Endpoint(val origin: TowerOrigin, val stored: StoredConnection?) : Target
        data class NeedsChoice(val reason: String) : Target
    }

    const val MANUAL = "__manual__"

    /** Where discovery points, in the Mac's order: a typed address, then a stored connection, then the descriptor hint. */
    fun selectTarget(stored: List<StoredConnection>, connectionId: String?, address: String?, advertised: List<String>): Target {
        val typed = address?.trim().orEmpty()
        if (connectionId == MANUAL || (connectionId.isNullOrEmpty() && typed.isNotEmpty())) {
            if (typed.isEmpty()) return Target.NeedsChoice("Enter the Autopilot HTTPS address, then check again.")
            val origin = httpsOrigin(typed) ?: return Target.NeedsChoice("Use an HTTPS Autopilot address without a path, query or credentials.")
            val matches = stored.filter { s -> s.httpsEndpoint?.let(::httpsOrigin)?.url == origin.url }
            if (matches.size > 1) return Target.NeedsChoice("Several installations use this address. Choose a stored installation.")
            return Target.Endpoint(origin, matches.firstOrNull())
        }
        if (stored.isNotEmpty() || !connectionId.isNullOrEmpty()) {
            val chosen = (if (connectionId.isNullOrEmpty() && stored.size == 1) stored.first() else stored.firstOrNull { it.id == connectionId })
                ?: return Target.NeedsChoice("Choose a stored Autopilot installation, or enter a new HTTPS address.")
            val url = chosen.httpsEndpoint ?: return Target.NeedsChoice("This installation has no stored HTTPS address. Enter its HTTPS address.")
            val origin = httpsOrigin(url) ?: return Target.NeedsChoice("The stored HTTPS address cannot be used. Enter its HTTPS address.")
            return Target.Endpoint(origin, chosen)
        }
        if (advertised.size > 1) return Target.NeedsChoice("Several Autopilot services are advertised. Enter the intended HTTPS address.")
        val hint = advertised.firstOrNull() ?: return Target.NeedsChoice("No Autopilot is connected to this workspace. Enter an Autopilot HTTPS address to check it.")
        val origin = httpsOrigin(hint) ?: return Target.NeedsChoice("The advertised Autopilot address is not HTTPS. Enter the intended HTTPS address.")
        return Target.Endpoint(origin, null)
    }

    /** Linux reads Autopilot over HTTPS only; FIPS transport is not supported here yet. */
    fun httpsOrigin(text: String): TowerOrigin? = runCatching { TowerOrigin(text.trim()) }.getOrNull()?.takeIf { !it.isFips }

    internal fun str(o: JsonObject, k: String): String? = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/** Produces the NIP-98 `Authorization` value for one exact URL and method (no body: reads only). */
fun interface Nip98Authorizer {
    suspend fun authorize(url: String, method: String): String

    companion object {
        /** Android `core` NIP-98 with the account signer. Callers check the account is unlocked first. */
        fun of(signer: EventSigner) = Nip98Authorizer { url, method -> NIP98.authorization(url, method, null, signer) }
    }
}

/** Reads one Autopilot's health and agent directory in [owner]'s space, signing as the [authorizer]'s identity. */
class AutopilotControlPlaneReader(
    private val origin: TowerOrigin,
    private val owner: String,
    private val transport: HttpTransport,
    private val authorizer: Nip98Authorizer,
) {
    init {
        require(!origin.isFips) { "HTTPS only" }
        require(NostrKeys.isValidNpub(owner)) { "owner must be a valid npub" }
    }

    private val allowed = setOf(AutopilotControlPlane.healthPath(owner), AutopilotControlPlane.agentsPath(owner))

    private suspend fun get(path: String): JsonObject {
        if (path !in allowed) throw AutopilotControlPlane.Failure.Refused("path outside the control-plane read contract")
        val url = origin.url + path
        val auth = authorizer.authorize(url, "GET")
        val response = transport.send(HttpRequest("GET", url, mapOf("Authorization" to auth, "Accept" to "application/json")))
        when (response.status) {
            in 200..299 -> Unit
            in 300..399 -> throw AutopilotControlPlane.Failure.Redirected(response.status)
            401 -> throw AutopilotControlPlane.Failure.NotAuthenticated()
            403 -> throw AutopilotControlPlane.Failure.NoReadAuthority()
            502, 503, 504 -> throw AutopilotControlPlane.Failure.Unavailable(response.status)
            else -> throw AutopilotControlPlane.Failure.Unexpected(response.status)
        }
        if (response.body.size > AutopilotControlPlane.MAX_BODY) throw AutopilotControlPlane.Failure.Malformed("oversized response")
        return runCatching { Json.parseToJsonElement(response.body.toString(Charsets.UTF_8)).jsonObject }.getOrNull()
            ?: throw AutopilotControlPlane.Failure.Malformed("non-JSON response")
    }

    suspend fun status(stored: AutopilotControlPlane.StoredConnection? = null): AutopilotControlPlane.Status {
        val str = AutopilotControlPlane::str
        val health = get(AutopilotControlPlane.healthPath(owner))
        val npub = str(health, "installation_npub")
        val installation = str(health, "installation_id")
        if ((health["ok"] as? JsonPrimitive)?.booleanOrNull != true || (health["api_version"] as? JsonPrimitive)?.intOrNull != AutopilotControlPlane.API_VERSION ||
            npub == null || !NostrKeys.isValidNpub(npub) || installation == null || installation != AutopilotControlPlane.installationId(npub)
        ) throw AutopilotControlPlane.Failure.Malformed("installation health")
        if (stored != null && (stored.installationId != installation || (stored.installationNpub != null && stored.installationNpub != npub))) {
            throw AutopilotControlPlane.Failure.DifferentInstallation()
        }
        val directory = get(AutopilotControlPlane.agentsPath(owner))
        if (str(directory, "installation_id") != installation) throw AutopilotControlPlane.Failure.Malformed("agent directory installation")
        val rows = directory["agents"] as? JsonArray ?: throw AutopilotControlPlane.Failure.Malformed("agent directory")
        if (rows.size > AutopilotControlPlane.MAX_AGENTS) throw AutopilotControlPlane.Failure.Malformed("agent directory size")
        val agents = rows.map { element ->
            val o = element as? JsonObject ?: throw AutopilotControlPlane.Failure.Malformed("agent")
            val id = str(o, "agent_id")
            val bot = str(o, "bot_npub")
            if (id.isNullOrEmpty() || id.length > 256 || bot == null || !NostrKeys.isValidNpub(bot)) throw AutopilotControlPlane.Failure.Malformed("agent identity")
            AutopilotControlPlane.Agent(
                agentId = id, botNpub = bot,
                name = (str(o, "name") ?: "Agent").take(512),
                description = (str(o, "description") ?: "").take(4096),
                canInstruct = (o["can_instruct"] as? JsonPrimitive)?.booleanOrNull == true,
            )
        }
        if (agents.map { it.agentId }.toSet().size != agents.size) throw AutopilotControlPlane.Failure.Malformed("duplicate agents")
        return AutopilotControlPlane.Status(origin.url, installation, npub, agents)
    }
}

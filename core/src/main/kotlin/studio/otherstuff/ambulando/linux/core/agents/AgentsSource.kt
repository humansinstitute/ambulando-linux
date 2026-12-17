package studio.otherstuff.ambulando.linux.core.agents

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import studio.otherstuff.ambulando.core.crypto.IdentityService
import studio.otherstuff.ambulando.core.crypto.IdentityState
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.core.transport.HttpTransport
import studio.otherstuff.ambulando.core.transport.TowerAPI
import studio.otherstuff.ambulando.core.workspaces.WorkspaceRuntimes

/** Where the Agents section reads from. Production uses NStack and Autopilot; tests may fake it. */
interface AgentsSource {
    /** The workspace's stored Autopilot connections, checked against the workspace identity (Mac `nstackAgentConnections`). */
    suspend fun storedConnections(boundaryId: String): List<AutopilotControlPlane.StoredConnection>

    /** Autopilot service endpoints the NStack descriptor advertises (a hint only). */
    suspend fun advertised(boundaryId: String): List<String>

    /** Reads one Autopilot's health and agents in the workspace owner's space, signed by the unlocked account. */
    suspend fun status(boundaryId: String, target: AutopilotControlPlane.Target.Endpoint): AutopilotControlPlane.Status
}

/** A refusal worded for the person. */
class AgentsProblem(message: String) : Exception(message)

/**
 * Production [AgentsSource]. Stored connections come from the typed Flight Deck
 * PG routes the Mac uses (`app-registration`, then `autopilot-connections`),
 * read through Android `core`'s signed NStack client. Autopilot itself is read
 * with [AutopilotControlPlaneReader] over [transport] (Android `OkHttpTransport`:
 * HTTPS, no redirects, no cookies), signed by the unlocked account. The bot or
 * any other identity is never used. Servers that offer only the core workspace
 * contract are not supported on Linux yet, as for chat.
 */
class RuntimeAgentsSource(
    private val runtimes: WorkspaceRuntimes,
    private val identity: IdentityService,
    private val transport: HttpTransport,
) : AgentsSource {
    private fun runtime(boundaryId: String) = runtimes.runtime(boundaryId) ?: throw AgentsProblem("That workspace is not open on this computer.")

    override suspend fun storedConnections(boundaryId: String): List<AutopilotControlPlane.StoredConnection> {
        val runtime = runtime(boundaryId)
        val c = runtime.connection
        val w = runtime.workspace
        identity.requireReader(c.signerNpub)
        val owner = w.ownerNpub?.takeIf(NostrKeys::isValidNpub)
        if (owner == null || !NostrKeys.isValidNpub(w.appNpub)) throw AgentsProblem("This workspace has no verified owner, so its Autopilot connections cannot be read.")
        val client = runtime.sync.api(c).client
        val base = "/api/v4/flightdeck-pg/workspaces/" + TowerAPI.uuid(w.id)
        val registration = parse(client.request(path = "$base/app-registration", appNpub = w.appNpub))
        val regIdentity = registration["identity"] as? JsonObject
        val app = registration["registration"] as? JsonObject
        if (regIdentity == null || !identityMatches(regIdentity, w.id, owner, w.appNpub, c.towerNpub) || app == null ||
            flag(app, "installed") != true || flag(app, "enabled") != true || AutopilotControlPlane.str(app, "app_npub") != w.appNpub
        ) throw AgentsProblem("Ambulando is not registered and enabled in this workspace. Ask the workspace owner to install or enable it.")
        val listing = parse(client.request(path = "$base/autopilot-connections", appNpub = w.appNpub))
        val listIdentity = listing["identity"] as? JsonObject
        val rows = listing["autopilot_connections"] as? JsonArray
        val cursor = listing["next_cursor"]
        if (listIdentity == null || !identityMatches(listIdentity, w.id, owner, w.appNpub, c.towerNpub) || rows == null ||
            (cursor != null && cursor !is JsonNull)
        ) throw AgentsProblem("The stored Autopilot connections do not match this workspace.")
        return rows.mapNotNull { element ->
            val o = element as? JsonObject ?: throw AgentsProblem("The stored Autopilot connections do not match this workspace.")
            if (AutopilotControlPlane.str(o, "workspace_id") != w.id) throw AgentsProblem("The stored Autopilot connections do not match this workspace.")
            if (o["archived_at"] != null && o["archived_at"] !is JsonNull) return@mapNotNull null
            val id = AutopilotControlPlane.str(o, "id")?.takeIf { it.isNotEmpty() && it.length <= 128 } ?: return@mapNotNull null
            val installation = AutopilotControlPlane.str(o, "installation_id")?.takeIf { it.isNotEmpty() && it.length <= 128 } ?: return@mapNotNull null
            AutopilotControlPlane.StoredConnection(
                id = id,
                name = (AutopilotControlPlane.str(o, "display_name") ?: "Autopilot").take(200),
                installationId = installation,
                httpsEndpoint = AutopilotControlPlane.str(o, "https_endpoint"),
                installationNpub = (o["metadata"] as? JsonObject)?.let { AutopilotControlPlane.str(it, "installation_npub") },
            )
        }
    }

    override suspend fun advertised(boundaryId: String): List<String> {
        val runtime = runtime(boundaryId)
        return runtime.sync.api(runtime.connection).descriptor().services.filter { it.kind == "autopilot" }.map { it.endpoint.orEmpty() }
    }

    override suspend fun status(boundaryId: String, target: AutopilotControlPlane.Target.Endpoint): AutopilotControlPlane.Status {
        val runtime = runtime(boundaryId)
        val c = runtime.connection
        val w = runtime.workspace
        val unlocked = identity.state() as? IdentityState.Unlocked
        if (unlocked?.npub != c.signerNpub) throw AgentsProblem("Unlock the account to check Autopilot.")
        val owner = w.ownerNpub?.takeIf(NostrKeys::isValidNpub) ?: throw AgentsProblem("This workspace has no verified owner.")
        val reader = AutopilotControlPlaneReader(target.origin, owner, transport, Nip98Authorizer.of(identity))
        return reader.status(target.stored)
    }

    private fun parse(bytes: ByteArray): JsonObject = runCatching { Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject }.getOrNull()
        ?: throw AgentsProblem("NStack returned an unexpected answer.")

    private fun flag(o: JsonObject, key: String): Boolean? = (o[key] as? JsonPrimitive)?.booleanOrNull

    private fun identityMatches(o: JsonObject, workspaceId: String, owner: String, appNpub: String, towerNpub: String?): Boolean =
        AutopilotControlPlane.str(o, "workspace_id") == workspaceId &&
            AutopilotControlPlane.str(o, "workspace_owner_npub") == owner &&
            AutopilotControlPlane.str(o, "app_npub") == appNpub &&
            (towerNpub == null || AutopilotControlPlane.str(o, "tower_service_npub") == towerNpub)
}

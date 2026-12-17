package studio.otherstuff.ambulando.linux.core.artefacts

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import studio.otherstuff.ambulando.core.crypto.IdentityService
import studio.otherstuff.ambulando.core.nostr.Sha256Hex
import studio.otherstuff.ambulando.core.store.ScreenInvalidation
import studio.otherstuff.ambulando.core.store.file
import studio.otherstuff.ambulando.core.store.files
import studio.otherstuff.ambulando.core.store.liveQuery
import studio.otherstuff.ambulando.core.surfaces.ArtefactType
import studio.otherstuff.ambulando.core.surfaces.artefactHTMLPayload
import studio.otherstuff.ambulando.core.sync.SyncPriority
import studio.otherstuff.ambulando.core.sync.refreshFiles
import studio.otherstuff.ambulando.core.transport.FileRecord
import studio.otherstuff.ambulando.core.transport.TowerError
import studio.otherstuff.ambulando.core.workspaces.WorkspaceRuntimes

/** One HTML artefact as the list shows it, read from local storage. */
data class ArtefactEntry(
    val fileId: String,
    val name: String,
    val channelId: String,
    val updatedAt: String,
    val sizeBytes: Long?,
)

/** The local artefacts of a channel or workspace: HTML ones Linux can open, and a count of the others. */
data class ArtefactList(val html: List<ArtefactEntry>, val otherArtefacts: Int)

/** The exact saved HTML of one artefact version, digest-checked against what NStack recorded. */
data class VerifiedHtml(val fileId: String, val versionId: String, val versionNumber: Int, val html: String)

/** Where artefacts come from. Production reads Android `core` partitions; tests may fake it. */
interface ArtefactSource {
    /** The artefacts of [channelId] (or the whole workspace when null) in workspace [boundaryId], from local state only. */
    fun observe(boundaryId: String, channelId: String?): Flow<ArtefactList>

    /** Asks NStack for the files of [scopeId] (all scopes when null) at user priority. Returns at once; sync runs behind. */
    suspend fun refresh(boundaryId: String, scopeId: String?)

    /** Reads and verifies the HTML of one artefact for the account of [boundaryId]. Fails closed. */
    suspend fun html(boundaryId: String, fileId: String): VerifiedHtml
}

/** A refusal worded for the person. */
class ArtefactProblem(message: String) : Exception(message)

/**
 * Production [ArtefactSource] over the workspace runtimes of Android `core`. The
 * list comes from the local `files` table (kept by `refreshFiles`); the HTML is
 * read on demand through the NStack HTML route that Mac and Android use
 * (`/files/:id/html`), which re-authorises the viewer and returns digest-checked
 * bytes. Linux checks the digest again and refuses a mismatch.
 */
class RuntimeArtefactSource(
    private val runtimes: WorkspaceRuntimes,
    private val identity: IdentityService,
) : ArtefactSource {
    override fun observe(boundaryId: String, channelId: String?): Flow<ArtefactList> {
        val runtime = runtimes.runtime(boundaryId) ?: return emptyFlow()
        val w = runtime.workspace.id
        return runtime.store.liveQuery(ScreenInvalidation.files(w)) {
            classify(runtime.store.reader.files(w, channelId, limit = LIST_LIMIT))
        }
    }

    override suspend fun refresh(boundaryId: String, scopeId: String?) {
        val runtime = runtimes.runtime(boundaryId) ?: return
        if (runtime.workspace.accessRemoved) return
        runtime.sync.refreshFiles(runtime.connection, runtime.workspace, scopeId = scopeId, priority = SyncPriority.USER, force = true)
    }

    override suspend fun html(boundaryId: String, fileId: String): VerifiedHtml {
        val runtime = runtimes.runtime(boundaryId) ?: throw ArtefactProblem("That workspace is not open on this computer.")
        val c = runtime.connection
        val w = runtime.workspace
        if (w.accessRemoved) throw ArtefactProblem("You no longer have access to this workspace.")
        identity.requireReader(c.signerNpub)
        val file = runtime.store.reader.file(w.id, fileId) ?: throw ArtefactProblem("This artefact is not available on this computer yet. Refresh and try again.")
        if (file.accessRemoved) throw ArtefactProblem("This artefact is no longer available to you.")
        if (ArtefactType.of(file) != ArtefactType.HTML) throw ArtefactProblem("Only HTML artefacts open on Linux so far.")
        val payload = try {
            runtime.sync.api(c).artefactHTMLPayload(w.id, w.appNpub, file.id)
        } catch (e: TowerError.Http) {
            if (e.status == 403 || e.status == 404) throw ArtefactProblem("This artefact is no longer available to you.")
            throw e
        }
        if (payload.fileId != file.id) throw ArtefactProblem("NStack returned a different artefact. Nothing was opened.")
        verifyDigest(payload.sourceHtml, payload.digest)
        if (payload.html.toByteArray(Charsets.UTF_8).size > ArtefactHostPolicy.MAX_HTML_BYTES) {
            throw ArtefactProblem("This artefact is too large to open here.")
        }
        return VerifiedHtml(payload.fileId, payload.versionId, payload.versionNumber, payload.html)
    }

    companion object {
        const val LIST_LIMIT = 500

        fun classify(files: List<FileRecord>): ArtefactList {
            val live = files.filter { !it.archived && !it.accessRemoved }
            val typed = live.mapNotNull { f -> ArtefactType.of(f)?.let { f to it } }
            val html = typed.filter { it.second == ArtefactType.HTML }.map { (f, _) ->
                ArtefactEntry(f.id, f.displayName, f.channelId, f.updatedAt, f.sizeBytes)
            }
            return ArtefactList(html, typed.size - html.size)
        }

        private val HEX64 = Regex("^[0-9a-f]{64}$")

        /** NStack's digest is SHA-256 over the saved bytes (`htmlArtifactDigestMatches`). Missing or different: refuse. */
        fun verifyDigest(source: String, digest: String) {
            val expected = digest.lowercase()
            if (!HEX64.matches(expected) || Sha256Hex.of(source.toByteArray(Charsets.UTF_8)) != expected) {
                throw ArtefactProblem("This artefact did not match its saved digest, so it was not opened.")
            }
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import dev.lyo.callrec.core.L
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * One-shot mover: copies existing legacy (app-private) recordings into a
 * newly-picked SAF folder, then repoints the DB rows at the new `content://`
 * documents and deletes the originals. Modeled on [dev.lyo.callrec.cleanup.CleanupJob] —
 * same "only finalised rows" guard, same per-file error isolation so one
 * corrupt/unreadable file doesn't abort the batch.
 *
 * Ordering per row is copy -> verify size -> update DB -> delete originals.
 * A crash or failure at any step leaves the row pointing at a file that
 * still exists; the worst case is a stray duplicate in the target folder,
 * never a lost recording.
 */
object FolderMigrationJob {

    data class Progress(val done: Int, val total: Int, val failed: Int)

    private val _progress = MutableStateFlow<Progress?>(null)

    /** Null when no migration is in flight. Observed by Settings UI for a determinate progress indicator. */
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    suspend fun run(ctx: Context, db: RecordingsDb, treeUri: Uri): Progress = withContext(Dispatchers.IO) {
        val dao = db.calls()
        val rows = dao.selectAllFinalised().filter { row ->
            !RecordingPaths.isSaf(row.uplinkPath) ||
                row.downlinkPath?.let { !RecordingPaths.isSaf(it) } == true
        }
        val total = rows.size
        var done = 0
        var failed = 0
        _progress.value = Progress(done, total, failed)

        try {
            for (row in rows) {
                val newUp = copyOne(ctx, treeUri, row.uplinkPath)
                if (newUp == null) failed++
                val newDn = row.downlinkPath?.let { dn ->
                    copyOne(ctx, treeUri, dn).also { if (it == null) failed++ }
                }

                val finalUp = newUp ?: row.uplinkPath
                val finalDn = newDn ?: row.downlinkPath
                val copies = listOfNotNull(
                    newUp?.takeIf { it != row.uplinkPath },
                    newDn?.takeIf { it != row.downlinkPath },
                )
                if (copies.isNotEmpty()) {
                    val updated = runCatching { dao.updateOutcome(row.callId, row.mode, finalUp, finalDn) }
                        .onFailure { L.w(TAG, "DB update failed for ${row.callId}", it) }
                        .isSuccess
                    if (updated) {
                        if (finalUp != row.uplinkPath) File(row.uplinkPath).delete()
                        if (finalDn != row.downlinkPath) row.downlinkPath?.let { File(it).delete() }
                    } else {
                        // Row still points at the originals — drop the copies
                        // so a retry doesn't leave duplicates behind.
                        copies.forEach { RecordingPaths.delete(ctx, it) }
                    }
                }
                done++
                _progress.value = Progress(done, total, failed)
            }
            Progress(done, total, failed)
        } finally {
            _progress.value = null
        }
    }

    /**
     * Copies [path] into [treeUri] if it's a legacy file, without touching
     * the original. Returns the new `content://` URI string on success, the
     * path unchanged if it was already SAF (nothing to do), or null on
     * failure (source missing, tree inaccessible, copy failed or size
     * mismatch).
     */
    private fun copyOne(ctx: Context, treeUri: Uri, path: String): String? {
        if (RecordingPaths.isSaf(path)) return path
        val src = File(path)
        if (!src.exists()) return null
        var doc: DocumentFile? = null
        return runCatching {
            val tree = DocumentFile.fromTreeUri(ctx, treeUri) ?: return null
            val created = tree.createFile(RecordingPaths.mimeForExt(src.extension), src.name) ?: return null
            doc = created
            val copied = ctx.contentResolver.openOutputStream(created.uri, "w")?.use { out ->
                src.inputStream().use { it.copyTo(out) }
                true
            } ?: false
            val expected = src.length()
            check(copied && RecordingPaths.length(ctx, created.uri.toString()) == expected) {
                "copy incomplete for $path"
            }
            created.uri.toString()
        }.onFailure {
            L.w(TAG, "migrate failed for $path", it)
            doc?.let { d -> runCatching { d.delete() } }
        }.getOrNull()
    }

    private const val TAG = "FolderMigrationJob"
}

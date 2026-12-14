// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import dev.lyo.callrec.core.L
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * Every place that reads/deletes a recording works off the raw path string
 * persisted in [CallRecord.uplinkPath]/[CallRecord.downlinkPath] — not a
 * [RecordingFile] instance. This centralises the "is it a legacy absolute
 * path or a SAF `content://` document URI" branch so the ~8 call sites
 * (playback, waveform, sharing, transcription, cleanup, bulk-delete,
 * startup reconciliation) don't each reimplement it.
 */
object RecordingPaths {

    fun isSaf(path: String): Boolean = path.startsWith("content://")

    fun exists(ctx: Context, path: String): Boolean =
        if (isSaf(path)) {
            runCatching { DocumentFile.fromSingleUri(ctx, Uri.parse(path))?.exists() ?: false }
                .getOrDefault(false)
        } else {
            File(path).exists()
        }

    fun length(ctx: Context, path: String): Long =
        if (isSaf(path)) {
            runCatching { DocumentFile.fromSingleUri(ctx, Uri.parse(path))?.length() ?: 0L }
                .getOrDefault(0L)
        } else {
            runCatching { File(path).length() }.getOrDefault(0L)
        }

    /**
     * True only when we can positively tell the recording is gone. A SAF
     * document whose tree is unreachable (grant revoked, SD card unmounted)
     * is reported as *not* missing: [exists] can't distinguish that from a
     * deleted file, and startup reconciliation would otherwise wipe the DB
     * rows (notes, transcripts) of every recording on a temporarily absent
     * volume.
     */
    fun isDefinitelyMissing(ctx: Context, path: String): Boolean {
        if (!isSaf(path)) return !File(path).exists()
        return runCatching {
            val uri = Uri.parse(path)
            if (!DocumentsContract.isTreeUri(uri)) return@runCatching false
            val treeUri = DocumentsContract.buildTreeDocumentUri(
                uri.authority,
                DocumentsContract.getTreeDocumentId(uri),
            )
            val tree = DocumentFile.fromTreeUri(ctx, treeUri)
            val treeReachable = tree != null && tree.canRead() && tree.exists()
            treeReachable && DocumentFile.fromSingleUri(ctx, uri)?.exists() == false
        }.getOrDefault(false)
    }

    fun delete(ctx: Context, path: String): Boolean =
        if (isSaf(path)) {
            dropCachedCopy(ctx, path)
            runCatching { DocumentFile.fromSingleUri(ctx, Uri.parse(path))?.delete() ?: false }
                .getOrDefault(false)
        } else {
            runCatching { File(path).delete() }.getOrDefault(false)
        }

    /**
     * MIME type for a newly created SAF document. Derived from the platform
     * map so that the provider sees a MIME that agrees with the extension in
     * the display name; on a mismatch DocumentsProviders append their own
     * extension (e.g. `x.m4a` -> `x.m4a.mp4`), which breaks extension-based
     * format detection downstream.
     */
    fun mimeForExt(ext: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase(Locale.US))
            ?: "application/octet-stream"

    /** For [android.media.MediaPlayer.setDataSource] (Context, Uri) — content:// as-is, file:// for legacy. */
    fun playableUri(path: String): Uri =
        if (isSaf(path)) Uri.parse(path) else Uri.fromFile(File(path))

    /**
     * Uri suitable for an ACTION_SEND share. SAF `content://` documents are
     * already shareable as-is — the persisted permission grant we hold lets
     * us forward FLAG_GRANT_READ_URI_PERMISSION to the receiving app. Legacy
     * absolute paths need FileProvider since a raw `file://` Uri isn't
     * grantable to another app.
     */
    fun shareUri(ctx: Context, path: String): Uri? =
        if (isSaf(path)) {
            Uri.parse(path)
        } else {
            runCatching { FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File(path)) }
                .getOrNull()
        }

    fun openInputStream(ctx: Context, path: String): InputStream? =
        if (isSaf(path)) {
            runCatching { ctx.contentResolver.openInputStream(Uri.parse(path)) }.getOrNull()
        } else {
            runCatching { File(path).inputStream() }.getOrNull()
        }

    /** Display name (with extension) — the SAF document's name, or the legacy file's name. */
    fun displayName(ctx: Context, path: String): String? =
        if (isSaf(path)) {
            runCatching { DocumentFile.fromSingleUri(ctx, Uri.parse(path))?.name }.getOrNull()
        } else {
            File(path).name
        }

    /**
     * No-op passthrough for legacy paths — returns the [File] directly, zero
     * copy. For SAF paths, copies the document into `cacheDir/decode/` once
     * and reuses that cached copy on subsequent calls (a recording's audio
     * content never changes after it's finalised, so there's no staleness to
     * guard against). Named with the resolved display-name extension so
     * extension-dispatching readers (`PcmDecoder`, `AudioMixer`) keep working
     * unmodified against the materialized copy. Returns null if the source
     * can't be opened.
     */
    fun materializeToCache(ctx: Context, path: String): File? {
        if (!isSaf(path)) return File(path)
        val uri = Uri.parse(path)
        val name = displayName(ctx, path) ?: uri.lastPathSegment?.substringAfterLast('/') ?: return null
        val dir = decodeCacheDir(ctx).apply { mkdirs() }
        val out = File(dir, "${cacheKey(path)}-$name")
        if (out.exists() && out.length() > 0L) return out
        // Copy into a temp file and rename, so a copy interrupted half-way
        // (process death, I/O error) never leaves a truncated file that the
        // "exists && non-empty" check above would later trust as complete.
        val tmp = File(dir, "${out.name}.part")
        return runCatching {
            val copied = ctx.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { input.copyTo(it) }
                true
            } ?: false
            if (copied && tmp.length() > 0L && tmp.renameTo(out)) out else null
        }.onFailure { L.w(TAG, "materializeToCache failed for $path", it) }
            .getOrNull()
            .also { if (it == null) tmp.delete() }
    }

    private fun decodeCacheDir(ctx: Context): File = ctx.cacheDir.resolve("decode")

    private fun cacheKey(path: String): String = path.hashCode().toString()

    /** Deleted recordings must not linger as decoded copies in the cache. */
    private fun dropCachedCopy(ctx: Context, path: String) {
        val prefix = "${cacheKey(path)}-"
        decodeCacheDir(ctx).listFiles { f -> f.name.startsWith(prefix) }
            ?.forEach { runCatching { it.delete() } }
    }

    private const val TAG = "RecordingPaths"
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.playback

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dev.lyo.callrec.codec.AudioMixer
import dev.lyo.callrec.core.L
import dev.lyo.callrec.storage.CallRecord
import dev.lyo.callrec.storage.RecordingPaths
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Share actions for the playback screen. SAF recordings are shared by their
 * own `content://` URI (our persisted grant is forwardable); app-private ones
 * go through FileProvider. Intents are built off the main thread (MIME lookup
 * and mixing touch storage) and launched from the caller's context.
 */
internal object Sharing {

    suspend fun shareSingle(ctx: Context, rec: CallRecord) {
        val intent = withContext(Dispatchers.IO) {
            val uri = RecordingPaths.shareUri(ctx, rec.uplinkPath) ?: return@withContext null
            Intent(Intent.ACTION_SEND).apply {
                type = mimeFor(ctx, rec.uplinkPath)
                putExtra(Intent.EXTRA_STREAM, uri)
            }
        } ?: return
        launchChooser(ctx, intent)
    }

    suspend fun shareSeparate(ctx: Context, rec: CallRecord) {
        val intent = withContext(Dispatchers.IO) {
            val paths = listOfNotNull(rec.uplinkPath, rec.downlinkPath)
            val uris = paths.mapNotNull { RecordingPaths.shareUri(ctx, it) }
            when {
                uris.isEmpty() -> null

                uris.size == 1 -> Intent(Intent.ACTION_SEND).apply {
                    type = mimeFor(ctx, paths.first())
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                }

                else -> Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "audio/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                }
            }
        } ?: return
        launchChooser(ctx, intent)
    }

    /** Builds (or reuses) a stereo WAV of both sides and shares it. False if mixing failed. */
    suspend fun shareStereoMix(ctx: Context, rec: CallRecord): Boolean {
        val uri = withContext(Dispatchers.Default) {
            val mix = buildOrReuseStereoMix(ctx, rec) ?: return@withContext null
            runCatching {
                FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", mix)
            }.getOrNull()
        } ?: return false
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/wav"
            putExtra(Intent.EXTRA_STREAM, uri)
        }
        launchChooser(ctx, intent)
        return true
    }

    private fun launchChooser(ctx: Context, intent: Intent) {
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { ctx.startActivity(Intent.createChooser(intent, null)) }
    }

    /**
     * Cached under `cacheDir/export/` (exposed by the FileProvider) and rebuilt
     * when either source is newer. SAF sources are materialized first because
     * the mixer decodes via plain File I/O.
     */
    private fun buildOrReuseStereoMix(ctx: Context, rec: CallRecord): File? {
        val downlinkPath = rec.downlinkPath ?: return null
        val uplink = RecordingPaths.materializeToCache(ctx, rec.uplinkPath) ?: return null
        val downlink = RecordingPaths.materializeToCache(ctx, downlinkPath) ?: return null
        val out = File(ctx.cacheDir, "export/${rec.callId}-stereo.wav")
        if (out.exists() && out.lastModified() >= maxOf(uplink.lastModified(), downlink.lastModified())) {
            L.i(TAG, "stereo cache hit -> ${out.path}")
            return out
        }
        out.parentFile?.mkdirs()
        return AudioMixer.mixToStereoWav(uplink, downlink, out)
    }

    private fun mimeFor(ctx: Context, path: String): String {
        val name = RecordingPaths.displayName(ctx, path) ?: path
        return when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
            "wav" -> "audio/wav"
            "m4a", "mp4", "aac" -> "audio/mp4"
            "ogg", "opus" -> "audio/ogg"
            else -> "audio/*"
        }
    }

    private const val TAG = "Sharing"
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.storage

import android.content.Context
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

/**
 * @property name display name shown to the user (no extension)
 * @property tag  source tag: "uplink" / "downlink" / "voicecall_mono" / "mic"
 * @property path resolved absolute file path, or (when the user has picked a
 *   SAF recording folder) a `content://` document URI — see [RecordingStorage.create].
 */
data class RecordingFile(
    val name: String,
    val tag: String,
    val path: String,
    // Only needed for SAF destinations; legacy paths stay usable from plain
    // JVM unit tests without an Android Context.
    private val appCtx: Context? = null,
) {
    val isSaf: Boolean get() = RecordingPaths.isSaf(path)

    fun toFile(): File = File(path)

    /**
     * Write-mode FD for `AacEncoder`'s `MediaMuxer`, which only accepts a
     * path or a [java.io.FileDescriptor]. Caller owns the returned
     * descriptor and must close it.
     */
    fun openWriteFd(): ParcelFileDescriptor =
        if (isSaf) {
            openSafFd()
        } else {
            val file = File(path)
            file.parentFile?.mkdirs()
            ParcelFileDescriptor.open(
                file,
                ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE,
            )
        }

    /**
     * Seekable, truncated channel for `WavEncoder`, which rewrites the header
     * at offset 0. Closing the channel releases the underlying descriptor in
     * both cases: [ParcelFileDescriptor.AutoCloseOutputStream] closes the
     * SAF descriptor together with its stream.
     */
    fun openWriteChannel(): FileChannel {
        val channel = if (isSaf) {
            ParcelFileDescriptor.AutoCloseOutputStream(openSafFd()).channel
        } else {
            val file = File(path)
            file.parentFile?.mkdirs()
            RandomAccessFile(file, "rw").channel
        }
        return channel.also { it.truncate(0) }
    }

    private fun openSafFd(): ParcelFileDescriptor {
        val ctx = requireNotNull(appCtx) { "Context required for SAF path $path" }
        return requireNotNull(ctx.contentResolver.openFileDescriptor(android.net.Uri.parse(path), "rw")) {
            "openFileDescriptor returned null for $path"
        }
    }
}

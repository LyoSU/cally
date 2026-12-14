// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.codec

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dev.lyo.callrec.core.L
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.cancellation.CancellationException

/**
 * Single decode path for "int16 mono samples from this recording", shared by
 * [AudioMixer] and [Waveform]. WAV (RIFF PCM16, any channel count) and
 * M4A/AAC are supported; multi-channel input is downmixed by averaging.
 *
 * Everything streams: a 22-minute call is ~42 MB of PCM, so no consumer ever
 * holds a whole track in memory.
 */
object PcmDecoder {

    data class Info(val sampleRate: Int, val monoSampleCount: Int)

    /**
     * Sample rate and estimated mono sample count, read from the WAV header
     * or the MP4 container (no codec spin-up). AAC counts come from the
     * container duration and may be off by a few hundred samples.
     */
    fun probe(file: File): Info? = runCatching {
        when (file.extension.lowercase()) {
            "wav" -> RandomAccessFile(file, "r").use { raf ->
                val h = readWavHeader(raf)
                Info(h.sampleRate, h.dataLen / (2 * h.channels))
            }

            "m4a", "mp4", "aac" -> probeAac(file)

            else -> null
        }
    }.getOrNull()

    private fun probeAac(file: File): Info? {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(file.path)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") != true) continue
                val sr = runCatching { f.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrNull() ?: continue
                val durUs = runCatching { f.getLong(MediaFormat.KEY_DURATION) }.getOrNull() ?: continue
                return Info(sr, ((durUs * sr) / 1_000_000L).toInt().coerceAtLeast(0))
            }
        } finally {
            ex.release()
        }
        return null
    }

    /**
     * Decode [file] to mono int16 and hand it to [onChunk] piece by piece.
     * The array passed to the callback is reused between calls.
     *
     * Returns the number of samples delivered, or null on failure. A
     * [CancellationException] thrown from [onChunk] propagates, so a caller
     * can abort a long decode.
     */
    fun streamMono(file: File, onChunk: (samples: ShortArray, count: Int) -> Unit): Int? = runCatching {
        when (file.extension.lowercase()) {
            "wav" -> streamWavMono(file, onChunk)

            "m4a", "mp4", "aac" -> streamAacMono(file, onChunk)

            else -> {
                L.w(TAG, "unknown extension ${file.extension} — skipping")
                null
            }
        }
    }.onFailure {
        if (it is CancellationException) throw it
        L.e(TAG, "stream decode failed for ${file.name}: ${it.message}")
    }.getOrNull()

    private class WavHeader(val channels: Int, val sampleRate: Int, val dataLen: Int)

    /** Leaves [raf] positioned at the first byte of the data chunk. */
    private fun readWavHeader(raf: RandomAccessFile): WavHeader {
        val riff = ByteArray(12).also { raf.readFully(it) }
        check(String(riff, 0, 4) == "RIFF" && String(riff, 8, 4) == "WAVE") { "not RIFF/WAVE" }
        var channels = 1
        var sampleRate = 0
        while (raf.filePointer < raf.length()) {
            val tag = ByteArray(4).also { raf.readFully(it) }
            val len = readIntLe(raf)
            when (String(tag)) {
                "fmt " -> {
                    val fmt = ByteBuffer.wrap(ByteArray(len).also { raf.readFully(it) })
                        .order(ByteOrder.LITTLE_ENDIAN)
                    channels = fmt.getShort(2).toInt().coerceAtLeast(1)
                    sampleRate = fmt.getInt(4)
                }

                "data" -> {
                    check(len > 0) { "empty data chunk" }
                    return WavHeader(channels, sampleRate, len)
                }

                else -> raf.skipBytes(len)
            }
        }
        error("no data chunk")
    }

    private fun readIntLe(raf: RandomAccessFile): Int {
        val b = ByteArray(4).also { raf.readFully(it) }
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).int
    }

    private fun streamWavMono(file: File, onChunk: (ShortArray, Int) -> Unit): Int {
        RandomAccessFile(file, "r").use { raf ->
            val h = readWavHeader(raf)
            val frameBytes = 2 * h.channels
            val byteBuf = ByteArray(STREAM_BUF_BYTES - STREAM_BUF_BYTES % frameBytes)
            val out = ShortArray(byteBuf.size / frameBytes)
            var emitted = 0
            var remaining = h.dataLen
            var carry = 0 // bytes of a partial frame left at the head of byteBuf
            while (remaining > 0) {
                val read = raf.read(byteBuf, carry, minOf(byteBuf.size - carry, remaining))
                if (read <= 0) break
                remaining -= read
                val avail = carry + read
                val frames = avail / frameBytes
                val bb = ByteBuffer.wrap(byteBuf, 0, frames * frameBytes).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until frames) {
                    var sum = 0
                    repeat(h.channels) { sum += bb.short.toInt() }
                    out[i] = (sum / h.channels).toShort()
                }
                carry = avail - frames * frameBytes
                if (carry > 0) System.arraycopy(byteBuf, frames * frameBytes, byteBuf, 0, carry)
                if (frames > 0) {
                    onChunk(out, frames)
                    emitted += frames
                }
            }
            return emitted
        }
    }

    private fun streamAacMono(file: File, onChunk: (ShortArray, Int) -> Unit): Int {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(file.path)
            val trackIndex = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("no audio track")
            val format = ex.getTrackFormat(trackIndex)
            ex.selectTrack(trackIndex)
            var channels = runCatching { format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(1)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()

            val info = MediaCodec.BufferInfo()
            var sawInputEos = false
            var idleAfterEos = 0
            var emitted = 0
            var scratch = ShortArray(STREAM_BUF_BYTES / 2)
            while (true) {
                if (!sawInputEos) {
                    val ii = c.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                    if (ii >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(ii)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                        } else {
                            c.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
                when {
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        // HE-AAC with parametric stereo can report mono in the
                        // container but decode to stereo.
                        channels = runCatching { c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                            .getOrDefault(channels)
                    }

                    oi >= 0 -> {
                        idleAfterEos = 0
                        val sb = c.getOutputBuffer(oi)!!.apply { position(info.offset) }
                            .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val ch = channels.coerceAtLeast(1)
                        val frames = info.size / 2 / ch
                        if (scratch.size < frames) scratch = ShortArray(frames)
                        if (ch == 1) {
                            sb.get(scratch, 0, frames)
                        } else {
                            for (i in 0 until frames) {
                                var sum = 0
                                repeat(ch) { sum += sb.get().toInt() }
                                scratch[i] = (sum / ch).toShort()
                            }
                        }
                        c.releaseOutputBuffer(oi, false)
                        if (frames > 0) {
                            onChunk(scratch, frames)
                            emitted += frames
                        }
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }

                    sawInputEos && ++idleAfterEos > MAX_IDLE_POLLS_AFTER_EOS -> {
                        L.w(TAG, "decoder never signalled EOS for ${file.name}; stopping")
                        break
                    }
                }
            }
            return emitted
        } finally {
            codec?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            ex.release()
        }
    }

    private const val TAG = "PcmDecoder"
    private const val STREAM_BUF_BYTES = 16 * 1024
    private const val DEQUEUE_TIMEOUT_US = 10_000L

    // 10 ms per poll → give up ~5 s after the last input if no EOS arrives.
    private const val MAX_IDLE_POLLS_AFTER_EOS = 500
}

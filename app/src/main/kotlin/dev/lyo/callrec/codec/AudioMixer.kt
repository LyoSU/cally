// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.codec

import dev.lyo.callrec.core.L
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Mixes the two halves of a dual-stream call into one file:
 *
 *  - [mixToStereoWav]: soft-pan (≈75/25) stereo for listening/sharing. Each
 *    side stays audible in the other ear, so pulling one earbud doesn't lose
 *    half the conversation.
 *  - [mixNormalizedMonoForStt]: RMS-levelled mono for cloud transcription.
 *    Audio LLMs downmix to mono anyway, and the uplink is typically ~12 dB
 *    louder than the downlink, so an unlevelled sum lets one side drown out
 *    the other and diarization collapses onto a single speaker.
 *
 * Both stream: each side is decoded to a raw PCM scratch file next to the
 * output and the two are mixed in lockstep, so memory stays flat however long
 * the call. Output is written to a `.part` file and renamed, so an
 * interrupted mix never leaves a truncated file that a cache check would
 * later trust. Output is truncated to the shorter side.
 */
object AudioMixer {

    private const val DOMINANT = 0.75f
    private const val BLEED = 1f - DOMINANT
    private const val DEFAULT_SAMPLE_RATE = 16_000
    private const val WAV_HEADER_BYTES = 44
    private const val IO_BUF = 16 * 1024

    // ~−18 dBFS. Two sides levelled here sum to ≈ −15 dBFS RMS, leaving
    // ~15 dB of headroom for peaks before int16 clipping.
    private const val TARGET_RMS = 4128.0

    // Don't amplify near-silent sides into noise, or a barely audible side
    // by 30+ dB.
    private const val MIN_RMS_FOR_GAIN = 50.0
    private const val MAX_GAIN = 8.0

    private const val TAG = "Mixer"

    /** Returns [out], or null if either input fails to decode. */
    fun mixToStereoWav(uplink: File, downlink: File, out: File): File? = mix(uplink, downlink, out, channels = 2) { _, _ ->
        { u: Int, d: Int, dst: ByteBuffer ->
            dst.putShort(clamp(u * DOMINANT + d * BLEED))
            dst.putShort(clamp(u * BLEED + d * DOMINANT))
        }
    }

    /** Returns [out], or null if either input fails to decode. */
    fun mixNormalizedMonoForStt(uplink: File, downlink: File, out: File): File? = mix(uplink, downlink, out, channels = 1) { upRms, dnRms ->
        val upGain = gainFor(upRms)
        val dnGain = gainFor(dnRms)
        L.i(TAG, "stt-mix upRms=${upRms.toInt()}×%.2f dnRms=${dnRms.toInt()}×%.2f".format(upGain, dnGain))
        val mixFrame: (Int, Int, ByteBuffer) -> Unit = { u, d, dst -> dst.putShort(clamp(u * upGain + d * dnGain)) }
        mixFrame
    }

    private fun gainFor(rms: Double): Double = if (rms < MIN_RMS_FOR_GAIN) 1.0 else (TARGET_RMS / rms).coerceAtMost(MAX_GAIN)

    private fun clamp(v: Float): Short = v.toInt().coerceIn(-32768, 32767).toShort()
    private fun clamp(v: Double): Short = v.toInt().coerceIn(-32768, 32767).toShort()

    private fun mix(
        uplink: File,
        downlink: File,
        out: File,
        channels: Int,
        mixerFor: (upRms: Double, dnRms: Double) -> (u: Int, d: Int, dst: ByteBuffer) -> Unit,
    ): File? {
        out.parentFile?.mkdirs()
        val sampleRate = PcmDecoder.probe(uplink)?.sampleRate?.takeIf { it > 0 } ?: DEFAULT_SAMPLE_RATE
        val upRaw = File(out.path + ".up.pcm")
        val dnRaw = File(out.path + ".dn.pcm")
        val part = File(out.path + ".part")
        try {
            val upRms = decodeToRaw(uplink, upRaw) ?: return null
            val dnRms = decodeToRaw(downlink, dnRaw) ?: return null
            val mixFrame = mixerFor(upRms, dnRms)
            val frameBytes = 2 * channels

            var frames = 0L
            BufferedInputStream(upRaw.inputStream(), IO_BUF).use { upIn ->
                BufferedInputStream(dnRaw.inputStream(), IO_BUF).use { dnIn ->
                    BufferedOutputStream(part.outputStream(), IO_BUF).use { os ->
                        os.write(wavHeader(sampleRate, channels, dataLen = 0))
                        val upBuf = ByteArray(IO_BUF)
                        val dnBuf = ByteArray(IO_BUF)
                        val dst = ByteBuffer.allocate(IO_BUF / 2 * frameBytes).order(ByteOrder.LITTLE_ENDIAN)
                        while (true) {
                            val n = minOf(readFully(upIn, upBuf), readFully(dnIn, dnBuf)) / 2
                            if (n == 0) break
                            dst.clear()
                            for (k in 0 until n) mixFrame(sampleAt(upBuf, k), sampleAt(dnBuf, k), dst)
                            os.write(dst.array(), 0, dst.position())
                            frames += n
                            if (n < IO_BUF / 2) break
                        }
                    }
                }
            }

            val dataLen = (frames * frameBytes).coerceAtMost(0xFFFFFFFFL - 36).toInt()
            RandomAccessFile(part, "rw").use { it.write(wavHeader(sampleRate, channels, dataLen)) }
            out.delete()
            if (!part.renameTo(out)) return null
            L.i(TAG, "mix → ${out.path} ch=$channels frames=$frames @${sampleRate}Hz")
            return out
        } catch (t: Exception) {
            L.e(TAG, "mix failed: ${t.message}")
            return null
        } finally {
            upRaw.delete()
            dnRaw.delete()
            part.delete()
        }
    }

    /** Decodes [src] to raw int16 LE mono at [raw]; returns its RMS, or null on failure. */
    private fun decodeToRaw(src: File, raw: File): Double? {
        var sumSq = 0.0
        var count = 0L
        BufferedOutputStream(raw.outputStream(), IO_BUF).use { os ->
            val bytes = ByteArray(IO_BUF)
            PcmDecoder.streamMono(src) { samples, n ->
                var i = 0
                while (i < n) {
                    val m = minOf(n - i, bytes.size / 2)
                    for (k in 0 until m) {
                        val s = samples[i + k].toInt()
                        sumSq += s.toDouble() * s
                        bytes[2 * k] = s.toByte()
                        bytes[2 * k + 1] = (s shr 8).toByte()
                    }
                    os.write(bytes, 0, m * 2)
                    i += m
                }
                count += n
            } ?: return null
        }
        return if (count == 0L) 0.0 else sqrt(sumSq / count)
    }

    private fun sampleAt(buf: ByteArray, i: Int): Int = (buf[2 * i].toInt() and 0xFF) or (buf[2 * i + 1].toInt() shl 8)

    private fun readFully(input: BufferedInputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n <= 0) break
            off += n
        }
        return off
    }

    internal fun wavHeader(sampleRate: Int, channels: Int, dataLen: Int): ByteArray {
        val blockAlign = channels * 2
        return ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataLen)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * blockAlign)
            putShort(blockAlign.toShort())
            putShort(16)
            put("data".toByteArray())
            putInt(dataLen)
        }.array()
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.codec

import kotlin.math.sqrt

/**
 * Running RMS over 16-bit little-endian PCM. Cheap; runs on every pump tick.
 * Drives the live UI meter and the controller's audibility decision via an
 * adaptive noise floor, and [isAudible] is true iff the latest RMS is
 * meaningfully above that floor.
 *
 * RMS is normalised to int16 full-scale → returns Float in [0.0, 1.0].
 *
 * Noise floor: the pump reads ~8 KB per call (≈256 ms at 16 kHz), so a floor
 * taken from per-call RMS sees only a handful of coarse values, and a median
 * of those lands on voice whenever ringback or speech starts inside the
 * window — real conversation then reads as silence. Instead the floor is the
 * [FLOOR_PERCENTILE] of ~20 ms sub-block levels over the first
 * [WARMUP_MS], which only needs a few quiet gaps between syllables to land on
 * the true noise floor.
 */
class AudioLevelMeter(private val sampleRate: Int = 16_000) {

    @Volatile var lastRms: Float = 0f
        private set

    @Volatile var maxRms: Float = 0f
        private set

    @Volatile var totalFrames: Long = 0L
        private set

    @Volatile var silentFrames: Long = 0L
        private set

    /** Low-percentile sub-block RMS of the warmup window. INITIAL_FLOOR until warmup completes. */
    @Volatile var calibratedFloor: Float = INITIAL_FLOOR
        private set

    private val subBlockFrames: Int = (sampleRate / SUB_BLOCKS_PER_SECOND).coerceAtLeast(1)
    private val warmupFrameBudget: Long = sampleRate.toLong() * WARMUP_MS / 1_000L
    private val warmupLevels = ArrayList<Float>(WARMUP_MS.toInt() / 20 + 1)
    private var warmupComplete = false
    private var subSumSq = 0.0
    private var subFrames = 0

    /** True when the latest RMS sample exceeds the calibrated noise floor by [AUDIBLE_DELTA]. */
    val isAudible: Boolean get() = lastRms > calibratedFloor + AUDIBLE_DELTA

    /** True if any chunk so far rose above the (final) floor — post-mortem "was this track ever live". */
    val wasEverAudible: Boolean get() = maxRms > calibratedFloor + AUDIBLE_DELTA

    fun update(buf: ByteArray, off: Int, len: Int) {
        if (len < 2) return
        val frames = len / 2
        var sumSq = 0.0
        var i = off
        val end = off + frames * 2
        while (i < end) {
            val low = buf[i].toInt() and 0xFF
            val high = buf[i + 1].toInt()
            val v = ((high shl 8) or low).toDouble()
            sumSq += v * v
            if (!warmupComplete) accumulateSubBlock(v * v)
            i += 2
        }
        val rms = (sqrt(sumSq / frames) / FULL_SCALE).toFloat().coerceIn(0f, 1f)
        lastRms = rms
        if (rms > maxRms) maxRms = rms
        totalFrames += frames
        if (rms < SILENCE_FLOOR) silentFrames += frames else silentFrames = 0

        if (!warmupComplete && totalFrames >= warmupFrameBudget) lockFloor()
    }

    private fun accumulateSubBlock(sq: Double) {
        subSumSq += sq
        subFrames++
        if (subFrames >= subBlockFrames) {
            warmupLevels += (sqrt(subSumSq / subFrames) / FULL_SCALE).toFloat()
            subSumSq = 0.0
            subFrames = 0
        }
    }

    private fun lockFloor() {
        if (subFrames > 0) {
            warmupLevels += (sqrt(subSumSq / subFrames) / FULL_SCALE).toFloat()
            subSumSq = 0.0
            subFrames = 0
        }
        if (warmupLevels.isNotEmpty()) {
            val sorted = warmupLevels.sorted()
            val idx = ((sorted.size - 1) * FLOOR_PERCENTILE).toInt()
            calibratedFloor = sorted[idx].coerceAtLeast(INITIAL_FLOOR)
        }
        warmupLevels.clear()
        warmupComplete = true
    }

    fun reset() {
        lastRms = 0f
        maxRms = 0f
        totalFrames = 0L
        silentFrames = 0L
        calibratedFloor = INITIAL_FLOOR
        warmupLevels.clear()
        warmupComplete = false
        subSumSq = 0.0
        subFrames = 0
    }

    fun isSilent(sampleRate: Int = this.sampleRate, windowMs: Long = 2_000): Boolean = silentFrames * 1_000L / sampleRate >= windowMs

    companion object {
        private const val FULL_SCALE = 32_768.0

        /** -60 dBFS — quieter than ambient room noise. */
        private const val SILENCE_FLOOR = 0.001f

        /** Bootstrap floor before warmup completes. */
        private const val INITIAL_FLOOR = 0.001f

        /** ~+6 dB above floor — empirical voice-vs-drift discriminator. */
        private const val AUDIBLE_DELTA = 0.008f

        /** 20 ms sub-blocks. */
        private const val SUB_BLOCKS_PER_SECOND = 50
        private const val WARMUP_MS = 1_500L
        private const val FLOOR_PERCENTILE = 0.10
    }
}

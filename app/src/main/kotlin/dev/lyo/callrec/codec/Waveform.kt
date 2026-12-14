// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.codec

import dev.lyo.callrec.core.L
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Static waveform for the playback UI: each bin is the peak |sample|/32768
 * within its window. Peak rather than RMS so the talk-vs-silence pattern of
 * a call stays legible; RMS smooths silences into a flat ribbon.
 */
object Waveform {

    /**
     * Stream-decode [file] into [binCount] peak bins in `[0,1]`. Returns null
     * on decode failure or if the track has fewer than [binCount] samples.
     * Stops early when the calling coroutine is cancelled.
     */
    suspend fun buildBins(file: File, binCount: Int = 200): FloatArray? {
        val job = currentCoroutineContext()[Job]
        val totalEstimate = PcmDecoder.probe(file)?.monoSampleCount ?: return null
        if (totalEstimate < binCount) return null

        val bins = FloatArray(binCount)
        // Bin width is fixed from the up-front estimate; AAC container
        // durations are close enough that the last bin just absorbs the slack.
        val windowSize = totalEstimate.toDouble() / binCount
        var sampleIndex = 0L
        var peak = 0
        var bin = 0

        val emitted = PcmDecoder.streamMono(file) { samples, count ->
            job?.ensureActive()
            for (i in 0 until count) {
                val v = abs(samples[i].toInt())
                if (v > peak) peak = v
                sampleIndex++
                if (bin < binCount - 1 && sampleIndex >= ((bin + 1) * windowSize).toLong()) {
                    bins[bin] = peak / 32_768f
                    peak = 0
                    bin++
                }
            }
        } ?: return null

        bins[binCount - 1] = max(bins[binCount - 1], peak / 32_768f)
        return if (emitted == 0) null else bins
    }

    /** Scales [bins] in place so the loudest maps to 1.0; returns the same array. */
    fun normalize(bins: FloatArray): FloatArray {
        val peak = bins.maxOrNull() ?: return bins
        if (peak < 1e-3f) {
            L.w("Waveform", "track is essentially silent — leaving bins unscaled")
            return bins
        }
        val scale = 1f / peak
        for (i in bins.indices) bins[i] = (bins[i] * scale).coerceIn(0f, 1f)
        return bins
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.userservice

/**
 * Bookkeeping that keeps a track usable when its AudioRecord dies mid-call
 * (typically because the call moved to another audio device): how often to
 * reopen it, and how much silence keeps it aligned with the other track.
 * Free of Android types so it can be unit-tested.
 */
internal class TrackContinuity(
    sampleRate: Int,
    channels: Int,
    startedAtMs: Long,
) {
    private val bytesPerFrame = 2L * channels
    private val framesPerSecond = sampleRate.toLong()

    /** Wall position up to which the track has content, real or padded. */
    private var coveredUntilMs = startedAtMs
    private var openedAtMs = startedAtMs
    private var attempts = 0

    var restarts = 0
        private set

    fun onData(nowMs: Long) {
        coveredUntilMs = nowMs
        if (nowMs - openedAtMs >= HEALTHY_MS) attempts = 0
    }

    /**
     * Takes one reopen attempt. False once [MAX_ATTEMPTS] were used without a
     * healthy stretch in between: when both tracks share one hardware input,
     * endless reopening could keep knocking out the healthy one.
     */
    fun tryReopen(): Boolean {
        if (attempts >= MAX_ATTEMPTS) return false
        attempts++
        return true
    }

    fun onReopened(nowMs: Long) {
        openedAtMs = nowMs
        restarts++
    }

    /** Bytes of silence (whole frames) that cover the gap up to [nowMs]; marks it covered. */
    fun takeGapBytes(nowMs: Long): Long {
        val gapMs = (nowMs - coveredUntilMs).coerceAtLeast(0)
        coveredUntilMs = maxOf(coveredUntilMs, nowMs)
        return gapMs * framesPerSecond / 1_000 * bytesPerFrame
    }

    companion object {
        const val MAX_ATTEMPTS = 3

        /** An AudioRecord that lasted this long earns a fresh set of attempts. */
        const val HEALTHY_MS = 5_000L
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.userservice

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TrackContinuityTest {

    @Test fun `gap is padded once and in whole frames`() {
        val mono = TrackContinuity(sampleRate = 16_000, channels = 1, startedAtMs = 0)
        mono.onData(1_000)
        assertThat(mono.takeGapBytes(1_500)).isEqualTo(16_000)
        assertThat(mono.takeGapBytes(1_500)).isEqualTo(0)

        val stereo = TrackContinuity(sampleRate = 16_000, channels = 2, startedAtMs = 0)
        assertThat(stereo.takeGapBytes(333) % 4).isEqualTo(0)
    }

    @Test fun `clock going backwards pads nothing`() {
        val t = TrackContinuity(16_000, 1, startedAtMs = 1_000)
        assertThat(t.takeGapBytes(500)).isEqualTo(0)
        assertThat(t.takeGapBytes(1_000)).isEqualTo(0)
    }

    @Test fun `gives up when reopened records keep dying`() {
        val t = TrackContinuity(16_000, 1, startedAtMs = 0)
        repeat(TrackContinuity.MAX_ATTEMPTS) { i ->
            assertThat(t.tryReopen()).isTrue()
            t.onReopened(i * 600L)
            t.onData(i * 600L + 100)
        }
        assertThat(t.tryReopen()).isFalse()
    }

    @Test fun `a healthy stretch restores the attempts`() {
        val t = TrackContinuity(16_000, 1, startedAtMs = 0)
        repeat(TrackContinuity.MAX_ATTEMPTS) { t.tryReopen() }
        t.onReopened(1_000)
        t.onData(1_000 + TrackContinuity.HEALTHY_MS)
        assertThat(t.tryReopen()).isTrue()
    }
}

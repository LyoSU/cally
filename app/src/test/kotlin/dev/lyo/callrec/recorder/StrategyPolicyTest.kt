// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.recorder

import com.google.common.truth.Truth.assertThat
import dev.lyo.callrec.recorder.Strategy.DualMicDownlink
import dev.lyo.callrec.recorder.Strategy.DualUplinkDownlink
import dev.lyo.callrec.recorder.Strategy.SingleMic
import dev.lyo.callrec.recorder.Strategy.SingleVoiceCallMono
import dev.lyo.callrec.recorder.Strategy.SingleVoiceCallStereo
import org.junit.Test

class StrategyPolicyTest {

    private fun caps(
        preferred: Strategy? = null,
        silent: Set<Strategy> = emptySet(),
        failed: Set<Strategy> = emptySet(),
        strikes: Map<Strategy, Int> = emptyMap(),
        calls: Int = 0,
        since: Long = 0L,
    ) = Capabilities("fp", preferred, silent, failed, strikes, calls, since)

    @Test fun `empty cache yields the natural ladder`() {
        assertThat(StrategyPolicy.orderedLadder(caps())).containsExactly(
            DualUplinkDownlink,
            DualMicDownlink,
            SingleVoiceCallStereo,
            SingleVoiceCallMono,
            SingleMic,
        ).inOrder()
    }

    @Test fun `preferred goes first and the rest keep ladder order`() {
        assertThat(StrategyPolicy.orderedLadder(caps(preferred = SingleVoiceCallMono))).containsExactly(
            SingleVoiceCallMono,
            DualUplinkDownlink,
            DualMicDownlink,
            SingleVoiceCallStereo,
            SingleMic,
        ).inOrder()
    }

    @Test fun `known silent and failed init are skipped`() {
        val ladder = StrategyPolicy.orderedLadder(
            caps(silent = setOf(DualUplinkDownlink), failed = setOf(SingleVoiceCallStereo)),
        )
        assertThat(ladder).containsExactly(DualMicDownlink, SingleVoiceCallMono, SingleMic).inOrder()
    }

    @Test fun `all survivors known silent get another chance`() {
        val ladder = StrategyPolicy.orderedLadder(
            caps(
                silent = setOf(DualUplinkDownlink, SingleMic),
                failed = setOf(DualMicDownlink, SingleVoiceCallStereo, SingleVoiceCallMono),
            ),
        )
        assertThat(ladder).containsExactly(DualUplinkDownlink, SingleMic).inOrder()
    }

    @Test fun `everything failed init yields empty`() {
        assertThat(StrategyPolicy.orderedLadder(caps(failed = Strategy.entries.toSet()))).isEmpty()
    }

    @Test fun `silent probes are discarded when nothing was audible`() {
        val before = caps(preferred = DualUplinkDownlink)
        val after = StrategyPolicy.commitRun(before, listOf(DualUplinkDownlink, DualMicDownlink), null, true)
        assertThat(after).isEqualTo(before)
    }

    @Test fun `silent probes become strikes when a later strategy was audible`() {
        val after = StrategyPolicy.commitRun(
            caps(),
            listOf(DualUplinkDownlink, DualMicDownlink),
            SingleVoiceCallStereo,
            heardCallPath = true,
        )
        assertThat(after.silentStrikes).containsExactly(DualUplinkDownlink, 1, DualMicDownlink, 1)
        assertThat(after.knownSilent).isEmpty()
        assertThat(after.preferredStrategy).isEqualTo(SingleVoiceCallStereo)
        assertThat(after.successfulCallsSinceReset).isEqualTo(1)
    }

    @Test fun `third strike blacklists`() {
        val after = StrategyPolicy.commitRun(
            caps(strikes = mapOf(DualUplinkDownlink to 2)),
            listOf(DualUplinkDownlink),
            SingleMic,
            true,
        )
        assertThat(after.knownSilent).containsExactly(DualUplinkDownlink)
    }

    @Test fun `audible via call path clears own strikes`() {
        val after = StrategyPolicy.commitRun(
            caps(silent = setOf(SingleVoiceCallMono), strikes = mapOf(SingleVoiceCallMono to 3)),
            emptyList(),
            SingleVoiceCallMono,
            heardCallPath = true,
        )
        assertThat(after.knownSilent).isEmpty()
        assertThat(after.silentStrikes).isEmpty()
    }

    @Test fun `dual audible only via uplink keeps its strikes`() {
        val after = StrategyPolicy.commitRun(
            caps(strikes = mapOf(DualMicDownlink to 1)),
            emptyList(),
            DualMicDownlink,
            heardCallPath = false,
        )
        assertThat(after.silentStrikes).containsExactly(DualMicDownlink, 1)
        assertThat(after.preferredStrategy).isEqualTo(DualMicDownlink)
    }

    @Test fun `dual ending with silent downlink counts a strike`() {
        val after = StrategyPolicy.commitDualEndOfCall(caps(), DualMicDownlink, uplinkAudible = true, downlinkAudible = false)
        assertThat(after.silentStrikes).containsExactly(DualMicDownlink, 1)
    }

    @Test fun `dual ending with live downlink clears strikes`() {
        val after = StrategyPolicy.commitDualEndOfCall(
            caps(strikes = mapOf(DualMicDownlink to 2)),
            DualMicDownlink,
            uplinkAudible = true,
            downlinkAudible = true,
        )
        assertThat(after.silentStrikes).isEmpty()
    }

    @Test fun `dual ending fully silent is no evidence`() {
        val before = caps(strikes = mapOf(DualMicDownlink to 1))
        assertThat(StrategyPolicy.commitDualEndOfCall(before, DualMicDownlink, false, false)).isEqualTo(before)
    }

    @Test fun `end of call verdict ignores single strategies`() {
        val before = caps()
        assertThat(StrategyPolicy.commitDualEndOfCall(before, SingleMic, true, false)).isEqualTo(before)
    }

    @Test fun `decay stamps an unstamped cache without clearing`() {
        val before = caps(silent = setOf(DualUplinkDownlink))
        val after = StrategyPolicy.decay(before, nowMs = 1_000L)
        assertThat(after.negativeCacheSince).isEqualTo(1_000L)
        assertThat(after.knownSilent).containsExactly(DualUplinkDownlink)
    }

    @Test fun `decay clears negative cache after enough successful calls`() {
        val after = StrategyPolicy.decay(
            caps(
                preferred = SingleMic,
                silent = setOf(DualUplinkDownlink),
                failed = setOf(DualMicDownlink),
                strikes = mapOf(DualUplinkDownlink to 3),
                calls = StrategyPolicy.DECAY_AFTER_CALLS,
                since = 1_000L,
            ),
            nowMs = 2_000L,
        )
        assertThat(after.knownSilent).isEmpty()
        assertThat(after.knownFailedInit).isEmpty()
        assertThat(after.silentStrikes).isEmpty()
        assertThat(after.successfulCallsSinceReset).isEqualTo(0)
        assertThat(after.negativeCacheSince).isEqualTo(2_000L)
        assertThat(after.preferredStrategy).isEqualTo(SingleMic)
    }

    @Test fun `decay clears negative cache after thirty days`() {
        val after = StrategyPolicy.decay(
            caps(silent = setOf(DualUplinkDownlink), since = 1_000L),
            nowMs = 1_000L + StrategyPolicy.DECAY_AFTER_MS,
        )
        assertThat(after.knownSilent).isEmpty()
    }

    @Test fun `decay leaves a fresh cache alone`() {
        val before = caps(silent = setOf(DualUplinkDownlink), calls = 3, since = 1_000L)
        assertThat(StrategyPolicy.decay(before, nowMs = 5_000L)).isEqualTo(before)
    }
}

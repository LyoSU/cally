// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.lyo.callrec.R
import dev.lyo.callrec.recorder.FailureReason
import dev.lyo.callrec.recorder.Strategy

/** Maps the recorder's internal strategy to user-facing copy, so UI never shows enum names. */
@Composable
fun strategyQuality(strategy: Strategy): String = when (strategy) {
    Strategy.DualUplinkDownlink -> stringResource(R.string.rec_quality_excellent)

    Strategy.DualMicDownlink, Strategy.SingleVoiceCallStereo, Strategy.SingleVoiceCallMono ->
        stringResource(R.string.rec_quality_good)

    Strategy.SingleMic -> stringResource(R.string.rec_quality_partial)

    Strategy.Messenger -> stringResource(R.string.rec_quality_good)
}

/** User-facing message for a recorder failure or setup stage. */
@StringRes
fun FailureReason.messageRes(): Int = when (this) {
    FailureReason.Starting -> R.string.rec_reason_starting
    FailureReason.Probing -> R.string.rec_reason_probing
    FailureReason.DaemonUnavailable -> R.string.rec_reason_daemon_unavailable
    FailureReason.BypassBroken -> R.string.rec_reason_bypass_broken
    FailureReason.SignatureMismatch -> R.string.rec_reason_signature_mismatch
    FailureReason.InitFailed -> R.string.rec_reason_init_failed
    FailureReason.AllSilent -> R.string.rec_reason_all_silent
    FailureReason.MessengerUnsupported -> R.string.rec_reason_messenger_unsupported
    FailureReason.Unknown -> R.string.rec_reason_unknown
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.primary

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.lyo.callrec.R
import dev.lyo.callrec.recorder.DaemonHealth
import dev.lyo.callrec.recorder.FailureReason
import dev.lyo.callrec.recorder.RecorderController.Levels
import dev.lyo.callrec.recorder.RecorderController.Outcome
import dev.lyo.callrec.recorder.RecorderController.RecordingState
import dev.lyo.callrec.recorder.Strategy
import dev.lyo.callrec.ui.components.LiveLevelMeter
import dev.lyo.callrec.ui.components.QualityPill
import dev.lyo.callrec.ui.components.messageRes
import dev.lyo.callrec.ui.components.strategyQuality
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/**
 * [levelsFlow] is collected here rather than in the screen so the frequent
 * level ticks only recompose the banner, not the whole list.
 */
@Composable
internal fun StatusBanner(
    daemonHealth: DaemonHealth,
    recState: RecordingState,
    levelsFlow: StateFlow<Levels>,
    onStopRecord: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val levels by levelsFlow.collectAsState()
    val strategy = when (val o = (recState as? RecordingState.Active)?.outcome) {
        is Outcome.Dual -> o.strategy
        is Outcome.Single -> o.strategy
        is Outcome.Failed, null -> null
    }
    val recording = recState is RecordingState.Active || recState is RecordingState.Probing

    val (containerColor, onColor, primaryLabel) = when {
        recState is RecordingState.Active -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            humanStatus(strategy, levels.voiceMemo),
        )

        recState is RecordingState.Probing -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            stringResource(FailureReason.Probing.messageRes()),
        )

        recState is RecordingState.Failed -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            stringResource(recState.kind.messageRes()),
        )

        daemonHealth.isFault -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            stringResource(R.string.home_status_no_shizuku),
        )

        else -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurface,
            stringResource(R.string.rec_status_idle),
        )
    }

    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledIconButton(
                    onClick = {},
                    enabled = false,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = onColor.copy(alpha = 0.15f),
                        contentColor = onColor,
                        disabledContainerColor = onColor.copy(alpha = 0.15f),
                        disabledContentColor = onColor,
                    ),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.size(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = primaryLabel,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) },
                        label = "primary",
                    ) { label ->
                        Text(
                            label,
                            style = MaterialTheme.typography.titleMedium,
                            color = onColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (recState is RecordingState.Active) {
                        RecTimer(startedAt = recState.startedAt, color = onColor)
                    }
                    if (strategy != null && !levels.voiceMemo) {
                        QualityPill(text = strategyQuality(strategy), color = onColor)
                    }
                }
                // Stop sits inside the banner so it is anchored to the
                // "recording" message the user is already looking at.
                AnimatedVisibility(
                    visible = recording,
                    enter = scaleIn() + fadeIn(),
                    exit = scaleOut() + fadeOut(),
                ) {
                    FilledIconButton(
                        onClick = onStopRecord,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Stop,
                            contentDescription = stringResource(R.string.recording_stop),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = recording,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(150)),
            ) {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    LiveLevelMeter(
                        label = stringResource(
                            if (levels.voiceMemo) {
                                R.string.voice_memo_title
                            } else {
                                R.string.recording_uplink
                            },
                        ),
                        rms = levels.uplinkRms,
                        color = onColor,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // Voice memos have no remote party, so no downlink row at all.
                    // For calls the row stays (disabled) to show the OEM blocks it.
                    if (!levels.voiceMemo) {
                        Spacer(Modifier.height(12.dp))
                        LiveLevelMeter(
                            label = stringResource(R.string.recording_downlink),
                            rms = levels.downlinkRms,
                            color = onColor,
                            disabled = !levels.hasDownlink,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun humanStatus(strategy: Strategy?, voiceMemo: Boolean): String {
    if (voiceMemo) return stringResource(R.string.rec_status_active_voice_memo)
    return when (strategy) {
        Strategy.DualUplinkDownlink, Strategy.DualMicDownlink, Strategy.Messenger ->
            stringResource(R.string.rec_status_active_dual)

        Strategy.SingleVoiceCallStereo, Strategy.SingleVoiceCallMono ->
            stringResource(R.string.rec_status_active_single_full)

        Strategy.SingleMic ->
            stringResource(R.string.rec_status_active_mic_only)

        null -> stringResource(R.string.rec_status_idle)
    }
}

/** Red dot and a ticking m:ss, tabular digits so it doesn't jitter. */
@Composable
private fun RecTimer(startedAt: Long, color: Color) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - (now - startedAt) % 1000)
        }
    }
    val sec = ((now - startedAt) / 1000).coerceAtLeast(0)
    val pulse by rememberInfiniteTransition(label = "dot").animateFloat(
        initialValue = 1f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "dot",
    )
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Box(
            Modifier
                .size(8.dp)
                .graphicsLayer { alpha = pulse }
                .background(MaterialTheme.colorScheme.error, CircleShape),
        )
        Spacer(Modifier.size(6.dp))
        Text(
            if (sec >= 3600) {
                String.format(Locale.ROOT, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60)
            } else {
                String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60)
            },
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = color,
        )
    }
}

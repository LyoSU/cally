// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.pow
import kotlinx.coroutines.delay

/**
 * One labelled row of live level bars: a sliding 32-sample history of [rms],
 * shifted at ~30 fps. [disabled] greys the row out, for when the device does
 * not capture that side of the call at all.
 */
@Composable
fun LiveLevelMeter(
    label: String,
    rms: Float,
    color: Color,
    modifier: Modifier = Modifier,
    disabled: Boolean = false,
) {
    val history = remember { mutableStateListOf<Float>().apply { repeat(32) { add(0f) } } }

    // rms arrives at ~60 Hz; keying the loop on it would restart it on every
    // emission, so the loop reads the latest values instead.
    val rmsState = rememberUpdatedState(rms)
    val disabledState = rememberUpdatedState(disabled)
    LaunchedEffect(Unit) {
        while (true) {
            history.removeAt(0)
            val v = if (disabledState.value) {
                0f
            } else {
                rmsState.value.coerceIn(0f, 1f).pow(0.6f)
            }
            history.add(v)
            delay(33)
        }
    }

    val animatedRms by animateFloatAsState(
        targetValue = if (disabled) 0f else rms,
        animationSpec = spring(stiffness = 600f),
        label = "rms",
    )

    // Pulsing halo so the row reads as live even when the line is silent.
    // Only composed for an active row, so a disabled one runs no animation;
    // the meter itself leaves composition when recording stops.
    val pulse: State<Float>? = if (disabled) {
        null
    } else {
        rememberInfiniteTransition(label = "live-pulse").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "pulse",
        )
    }

    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Canvas measures to 0 along any axis without a fixed size.
            Canvas(modifier = Modifier.size(16.dp)) {
                val baseR = size.minDimension / 4f
                // Read in the draw phase so each frame only redraws.
                val p = pulse?.value
                if (p != null) {
                    drawCircle(
                        color = color.copy(alpha = (1f - p) * 0.45f),
                        radius = baseR + (size.minDimension / 2f - baseR) * p,
                        center = center,
                    )
                }
                drawCircle(
                    color = color.copy(alpha = (0.35f + animatedRms * 1.2f).coerceAtMost(1f)),
                    radius = baseR,
                    center = center,
                )
            }
            Spacer(Modifier.size(8.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (disabled) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(top = 4.dp),
        ) {
            val barCount = history.size
            val gap = 3.dp.toPx()
            val totalGap = gap * (barCount - 1)
            val barWidth = ((size.width - totalGap) / barCount).coerceAtLeast(2f)
            val cornerRadius = CornerRadius(barWidth / 2, barWidth / 2)
            history.forEachIndexed { i, v ->
                val height = (v.coerceIn(0f, 1f) * size.height).coerceAtLeast(2f)
                val left = i * (barWidth + gap)
                val top = (size.height - height) / 2
                drawRoundRect(
                    color = color.copy(alpha = if (disabled) 0.18f else 0.35f + v * 0.65f),
                    topLeft = Offset(left, top),
                    size = Size(barWidth, height),
                    cornerRadius = cornerRadius,
                )
            }
        }
    }
}

/** Small tinted label for the recording quality in the status card. */
@Composable
fun QualityPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.padding(top = 4.dp),
        color = color.copy(alpha = 0.18f),
        contentColor = color,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.playback

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import dev.lyo.callrec.R
import kotlin.math.max

/**
 * Static waveform scrubber. Dual recordings stack uplink (top) over downlink
 * (bottom) so who-talked-when is visible at a glance.
 *
 * Tap seeks; horizontal drag scrubs live via [onScrubStart], [onScrub]
 * (0..1 progress) and [onScrubEnd] (commit), mirroring Slider's callbacks.
 */
@Composable
fun WaveformView(
    primaryBins: FloatArray?,
    secondaryBins: FloatArray?,
    progress: Float,
    onScrubStart: () -> Unit,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    // surfaceContainerHighest rather than surfaceVariant for the unplayed
    // bars: on dynamic schemes surfaceVariant nearly melts into the card.
    val played = cs.primary
    val playedAlt = cs.tertiary
    val unplayed = cs.surfaceContainerHighest
    val unplayedAlt = cs.surfaceContainerHigh
    val playhead = cs.primary
    val playheadGlow = cs.primary.copy(alpha = 0.18f)

    // Gesture detectors are keyed on the bins only; read the latest callbacks.
    val scrubStart by rememberUpdatedState(onScrubStart)
    val scrub by rememberUpdatedState(onScrub)
    val scrubEnd by rememberUpdatedState(onScrubEnd)

    val progressDescription = stringResource(R.string.waveform_progress)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(84.dp)
            // Without this the Canvas is silent to TalkBack.
            .semantics {
                contentDescription = progressDescription
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = progress.coerceIn(0f, 1f),
                    range = 0f..1f,
                )
                setProgress { value ->
                    scrubStart()
                    scrub(value.coerceIn(0f, 1f))
                    scrubEnd()
                    true
                }
            }
            .pointerInput(primaryBins, secondaryBins) {
                detectTapGestures { offset ->
                    scrubStart()
                    scrub((offset.x / size.width).coerceIn(0f, 1f))
                    scrubEnd()
                }
            }
            .pointerInput(primaryBins, secondaryBins) {
                detectHorizontalDragGestures(
                    onDragStart = { scrubStart() },
                    onDragEnd = { scrubEnd() },
                    onDragCancel = { scrubEnd() },
                ) { change, _ ->
                    scrub((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (primaryBins == null) {
                drawBaseline(unplayed)
                return@Canvas
            }
            val halfH = size.height / 2f
            if (secondaryBins != null) {
                drawBins(
                    bins = primaryBins,
                    progress = progress,
                    centerY = halfH * 0.5f,
                    halfHeight = halfH * 0.45f,
                    played = played,
                    unplayed = unplayed,
                )
                drawBins(
                    bins = secondaryBins,
                    progress = progress,
                    centerY = halfH + halfH * 0.5f,
                    halfHeight = halfH * 0.45f,
                    played = playedAlt,
                    unplayed = unplayedAlt,
                )
            } else {
                drawBins(
                    bins = primaryBins,
                    progress = progress,
                    centerY = size.height / 2f,
                    halfHeight = size.height / 2f * 0.85f,
                    played = played,
                    unplayed = unplayed,
                )
            }
            // Explicit playhead: in silent stretches the played/unplayed
            // boundary alone is barely visible.
            val px = (size.width * progress.coerceIn(0f, 1f))
            val haloHalf = 8f
            drawRoundRect(
                color = playheadGlow,
                topLeft = Offset(px - haloHalf, 0f),
                size = Size(haloHalf * 2f, size.height),
                cornerRadius = CornerRadius(haloHalf, haloHalf),
            )
            val pillHalf = 2f
            drawRoundRect(
                color = playhead,
                topLeft = Offset(px - pillHalf, 0f),
                size = Size(pillHalf * 2f, size.height),
                cornerRadius = CornerRadius(pillHalf, pillHalf),
            )
            val capR = 6f
            drawCircle(color = playhead, radius = capR, center = Offset(px, capR))
            drawCircle(color = playhead, radius = capR, center = Offset(px, size.height - capR))
        }
    }
}

private fun DrawScope.drawBaseline(color: Color) {
    val y = size.height / 2f
    drawLine(
        color = color,
        start = Offset(0f, y),
        end = Offset(size.width, y),
        strokeWidth = 2f,
    )
}

private fun DrawScope.drawBins(
    bins: FloatArray,
    progress: Float,
    centerY: Float,
    halfHeight: Float,
    played: Color,
    unplayed: Color,
) {
    val n = bins.size
    val gap = 3f
    val totalGap = gap * (n - 1)
    val barW = max(2.5f, (size.width - totalGap) / n)
    val playedX = size.width * progress.coerceIn(0f, 1f)
    var x = 0f
    val cornerR = CornerRadius(barW / 2f, barW / 2f)
    for (i in 0 until n) {
        val amp = bins[i].coerceIn(0f, 1f)
        // 3 px floor so silent stretches still read as a continuous ribbon.
        val h = max(3f, amp * halfHeight * 2f)
        val color = if (x + barW / 2f <= playedX) played else unplayed
        drawRoundRect(
            color = color,
            topLeft = Offset(x, centerY - h / 2f),
            size = Size(barW, h),
            cornerRadius = cornerR,
        )
        x += barW + gap
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials

/**
 * Frosted surface over content marked with `hazeSource(state)`: blurred
 * backdrop, a light tint, and a hairline edge so it reads as a pane of glass
 * in both themes.
 */
@Composable
fun Modifier.glass(state: HazeState, shape: Shape): Modifier {
    val edge = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    return this
        .clip(shape)
        .hazeBlur(
            input = HazeInput.Sources(state),
            style = HazeMaterials.thin(containerColor = MaterialTheme.colorScheme.surface),
        )
        .border(0.5.dp, edge, shape)
}

/**
 * Soft colour fields behind the screen. Blur needs something to blur: over a
 * flat background, glass reads as a grey box.
 */
@Composable
fun Modifier.ambientBackground(): Modifier {
    val scheme = MaterialTheme.colorScheme
    val bg = scheme.background
    val a = scheme.primary.copy(alpha = 0.12f)
    val b = scheme.tertiary.copy(alpha = 0.09f)
    return this
        .background(bg)
        .drawBehind {
            drawRect(
                Brush.radialGradient(
                    listOf(a, Color.Transparent),
                    center = Offset(size.width * 0.1f, 0f),
                    radius = size.width,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    listOf(b, Color.Transparent),
                    center = Offset(size.width, size.height * 0.8f),
                    radius = size.width * 1.1f,
                ),
            )
        }
}

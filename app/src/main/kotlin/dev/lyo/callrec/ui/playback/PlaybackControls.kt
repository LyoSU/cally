// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.playback

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.lyo.callrec.R
import dev.lyo.callrec.storage.CallRecord
import dev.lyo.callrec.storage.RecordingPaths
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val SPEED_OPTIONS = listOf(0.5f, 1f, 1.5f, 2f)

/** Calls [onCommit] when the field loses focus after having had it. */
@Composable
internal fun NotesField(
    value: String,
    onChange: (String) -> Unit,
    onCommit: () -> Unit,
) {
    var hadFocus by remember { mutableStateOf(false) }
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                if (state.isFocused) {
                    hadFocus = true
                } else if (hadFocus) {
                    hadFocus = false
                    onCommit()
                }
            },
        placeholder = { Text(stringResource(R.string.playback_notes_placeholder)) },
        maxLines = 4,
        // Same filled, borderless look as the search field on the home screen.
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

@Composable
internal fun ShareChoiceDialog(
    preparing: Boolean,
    onStereo: () -> Unit,
    onSeparate: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.playback_share_title)) },
        text = if (preparing) {
            {
                Column {
                    Text(
                        stringResource(R.string.playback_share_preparing),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    LinearWavyProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                    )
                }
            }
        } else {
            null
        },
        confirmButton = {
            TextButton(onClick = onStereo, enabled = !preparing) {
                Text(stringResource(R.string.playback_share_stereo))
            }
        },
        dismissButton = {
            TextButton(onClick = onSeparate, enabled = !preparing) {
                Text(stringResource(R.string.playback_share_separate))
            }
        },
    )
}

@Composable
internal fun TopBar(
    title: String,
    favorite: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(
                Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.playback_back),
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp),
        )
        IconButton(onClick = onToggleFavorite) {
            Icon(
                imageVector = if (favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                contentDescription = stringResource(
                    if (favorite) R.string.playback_favorite_on else R.string.playback_favorite_off,
                ),
                tint = if (favorite) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        IconButton(onClick = onShare) {
            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.playback_share))
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Outlined.Delete,
                contentDescription = stringResource(R.string.playback_delete),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
internal fun ScrubberCard(
    primaryBins: FloatArray?,
    secondaryBins: FloatArray?,
    positionMs: Long,
    totalMs: Long,
    onScrubStart: () -> Unit,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            WaveformView(
                primaryBins = primaryBins,
                secondaryBins = secondaryBins,
                progress = if (totalMs > 0) (positionMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f,
                onScrubStart = onScrubStart,
                onScrub = onScrub,
                onScrubEnd = onScrubEnd,
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                TimeLabel(positionMs)
                Spacer(Modifier.weight(1f))
                TimeLabel(totalMs)
            }
        }
    }
}

@Composable
private fun TimeLabel(ms: Long) {
    Text(
        formatTime(ms),
        style = MaterialTheme.typography.labelLarge,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun VolumeMixer(
    volA: Float,
    volB: Float,
    onVolA: (Float) -> Unit,
    onVolB: (Float) -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            VolumeRow(label = stringResource(R.string.recording_uplink), value = volA, onChange = onVolA)
            Spacer(Modifier.height(8.dp))
            VolumeRow(label = stringResource(R.string.recording_downlink), value = volB, onChange = onVolB)
        }
    }
}

@Composable
private fun VolumeRow(label: String, value: Float, onChange: (Float) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${(value * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = 0f..1f,
        )
    }
}

@Composable
internal fun TransportRow(
    playing: Boolean,
    onSkipBack: () -> Unit,
    onPlayPause: () -> Unit,
    onSkipForward: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onSkipBack, modifier = Modifier.size(56.dp)) {
            Icon(
                Icons.Outlined.Replay10,
                contentDescription = stringResource(R.string.playback_skip_back),
                modifier = Modifier.size(32.dp),
            )
        }
        Spacer(Modifier.size(24.dp))
        // Shape morph: round when paused (the "play" cue), softer square
        // while playing.
        val targetCorner by animateDpAsState(
            targetValue = if (playing) 22.dp else 36.dp,
            label = "play-pause-corner",
        )
        FilledIconButton(
            onClick = onPlayPause,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            shape = RoundedCornerShape(targetCorner),
            modifier = Modifier.size(72.dp),
        ) {
            AnimatedContent(
                targetState = playing,
                transitionSpec = {
                    (scaleIn() + fadeIn()) togetherWith (scaleOut() + fadeOut())
                },
                label = "play-pause",
            ) { isPlaying ->
                Icon(
                    if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.playback_pause else R.string.playback_play,
                    ),
                    modifier = Modifier.size(40.dp),
                )
            }
        }
        Spacer(Modifier.size(24.dp))
        IconButton(onClick = onSkipForward, modifier = Modifier.size(56.dp)) {
            Icon(
                Icons.Outlined.Forward10,
                contentDescription = stringResource(R.string.playback_skip_forward),
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@Composable
internal fun SpeedSelector(selected: Int, onSelect: (Int) -> Unit) {
    Column {
        Text(
            stringResource(R.string.playback_speed_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        ButtonGroup(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SPEED_OPTIONS.forEachIndexed { index, rate ->
                ToggleButton(
                    checked = index == selected,
                    onCheckedChange = { onSelect(index) },
                    shapes = ToggleButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(formatSpeed(rate))
                }
            }
        }
    }
}

@Composable
internal fun MetaCard(rec: CallRecord, isDual: Boolean) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            val tracks = listOfNotNull(rec.uplinkPath, rec.downlinkPath.takeIf { isDual })
            tracks.forEachIndexed { idx, path ->
                if (idx > 0) Spacer(Modifier.height(8.dp))
                MetaRow(path)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(if (isDual) R.string.playback_meta_dual else R.string.playback_meta_single),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MetaRow(path: String) {
    val ctx = LocalContext.current
    // Both lookups may query a SAF provider, so they run off the main thread.
    val info by produceState<Pair<String, Long>?>(null, path) {
        value = withContext(Dispatchers.IO) {
            val name = RecordingPaths.displayName(ctx, path) ?: path.substringAfterLast('/')
            name to RecordingPaths.length(ctx, path)
        }
    }
    val (name, bytes) = info ?: return
    val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
    val codec = when (ext) {
        "wav" -> "WAV PCM"
        "m4a", "mp4", "aac" -> "AAC"
        "ogg", "opus" -> "OPUS"
        else -> ext.uppercase(Locale.US).ifEmpty { "?" }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            name.substringBeforeLast('.', name),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier.weight(1f),
        )
        Box(modifier = Modifier.size(8.dp))
        Text(
            "$codec · ${formatBytes(bytes)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}

private fun formatBytes(b: Long): String {
    if (b < 1024) return "$b B"
    val kb = b / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    return "%.1f MB".format(kb / 1024.0)
}

private fun formatSpeed(rate: Float): String = if (rate == rate.toInt().toFloat()) "${rate.toInt()}x" else "${rate}x"

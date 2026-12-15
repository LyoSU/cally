// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.lyo.callrec.R
import dev.lyo.callrec.di.AppContainer
import dev.lyo.callrec.transcription.TranscribeJob
import dev.lyo.callrec.transcription.TranscribeState
import dev.lyo.callrec.transcription.Transcript
import dev.lyo.callrec.transcription.TranscriptCodec

@Composable
internal fun TranscriptionSection(
    container: AppContainer,
    callId: String,
    audioPath: String,
    persistedTranscript: String?,
    onSeek: (ms: Int) -> Unit,
) {
    val job = remember(callId) { TranscribeJob(container) }
    val state by job.state.collectAsState()
    val rawJson: String? = (state as? TranscribeState.Done)?.text ?: persistedTranscript
    val parsed = remember(rawJson) { TranscriptCodec.parse(rawJson) }

    // No surrounding Card: each bubble carries its own surface, and an extra
    // tonal container would only eat padding.
    Column(modifier = Modifier.fillMaxWidth()) {
        // The headline action until there is a transcript; after that a
        // quiet re-run button.
        val label: @Composable () -> Unit = {
            Icon(
                Icons.AutoMirrored.Outlined.Article,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.playback_transcribe), style = MaterialTheme.typography.titleSmall)
        }
        if (parsed == null) {
            Button(
                onClick = { job.start(callId, audioPath) },
                enabled = state !is TranscribeState.Running,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { label() }
        } else {
            FilledTonalButton(
                onClick = { job.start(callId, audioPath) },
                enabled = state !is TranscribeState.Running,
            ) { label() }
        }

        when (val s = state) {
            is TranscribeState.Running -> {
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.playback_transcribe_running),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearWavyProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
            }

            is TranscribeState.Error -> {
                Spacer(Modifier.height(10.dp))
                Text(
                    s.message,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            else -> Unit
        }

        when {
            parsed != null && parsed.segments.isNotEmpty() -> {
                if (!parsed.title.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        parsed.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (!parsed.summary.isNullOrBlank() || parsed.actions.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    SummaryCard(parsed.summary, parsed.actions)
                }
                Spacer(Modifier.height(12.dp))
                TranscriptView(parsed, onSeek)
            }

            // A valid answer with nothing said: say so instead of dumping JSON.
            parsed != null -> {
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.transcript_no_speech),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            !rawJson.isNullOrBlank() -> {
                Spacer(Modifier.height(12.dp))
                Text(
                    rawJson,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/**
 * Chat-style transcript: the self speaker is right-aligned without an avatar;
 * everyone else is left-aligned with an initial avatar on the first bubble of
 * each consecutive run.
 */
@Composable
private fun TranscriptView(
    transcript: Transcript,
    onSeek: (ms: Int) -> Unit,
) {
    val accents = speakerAccents(transcript.speakers)
    val labels = transcript.speakers.mapIndexed { idx, s ->
        s.id to (s.label ?: unnamedSpeakerLabel(s.id, idx))
    }.toMap()
    val segments = transcript.segments
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        segments.forEachIndexed { idx, seg ->
            ChatSegment(
                seg = seg,
                accent = accents[seg.speakerId] ?: fallbackAccent(),
                speakerLabel = labels[seg.speakerId] ?: legacyDisplayLabel(seg.speakerId),
                isFirstOfGroup = idx == 0 || segments[idx - 1].speakerId != seg.speakerId,
                onSeek = onSeek,
            )
            if (idx < segments.lastIndex && segments[idx + 1].speakerId != seg.speakerId) {
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** Colour of a speaker's avatar and header; bubbles stay neutral. */
private data class SpeakerAccent(
    val container: Color,
    val onContainer: Color,
    /** User-side speaker: bubbles align right and skip the avatar. */
    val isSelf: Boolean,
)

@Composable
private fun fallbackAccent() = SpeakerAccent(
    container = MaterialTheme.colorScheme.surfaceContainerHighest,
    onContainer = MaterialTheme.colorScheme.onSurface,
    isSelf = false,
)

/**
 * The first speaker (or the legacy ME id) is "self" and takes the dynamic
 * primary colour; the rest cycle through a fixed categorical palette, since
 * the M3 scheme has too few container roles to tell 4-5 voices apart.
 */
@Composable
private fun speakerAccents(speakers: List<Transcript.SpeakerInfo>): Map<String, SpeakerAccent> {
    val cs = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val slots = remember(dark) { chatAccents(dark) }
    val selfAccent = SpeakerAccent(cs.primary, cs.onPrimary, isSelf = true)
    val map = LinkedHashMap<String, SpeakerAccent>()
    speakers.forEachIndexed { idx, s ->
        val isSelf = s.id == Transcript.LEGACY_ME || (idx == 0 && speakers.size > 1)
        map[s.id] = if (isSelf) selfAccent else slots[idx % slots.size]
    }
    return map
}

private fun chatAccents(dark: Boolean): List<SpeakerAccent> {
    val colors = if (dark) {
        listOf(
            0xFF4A78A8, // azure
            0xFFB07A2E, // amber
            0xFF3F8C72, // teal
            0xFFB04D7A, // rose
            0xFF6F68B0, // indigo
            0xFF8C7E3A, // olive
            0xFF9E5A4A, // terracotta
            0xFF408384, // cyan
        )
    } else {
        listOf(
            0xFF3F78AC,
            0xFFB57E2E,
            0xFF2D8A6E,
            0xFFB44A75,
            0xFF6862B5,
            0xFF8A7A30,
            0xFFA15240,
            0xFF358082,
        )
    }
    return colors.map { SpeakerAccent(Color(it), Color.White, isSelf = false) }
}

/** Role ids get their localized role; anonymous voices get a 1-based "Speaker N". */
@Composable
private fun unnamedSpeakerLabel(id: String, index: Int): String = when (id) {
    Transcript.LEGACY_ME,
    Transcript.LEGACY_THEM,
    Transcript.LEGACY_UNKNOWN,
    -> legacyDisplayLabel(id)

    else -> stringResource(R.string.speaker_numbered, index + 1)
}

@Composable
private fun legacyDisplayLabel(id: String): String = when (id) {
    Transcript.LEGACY_ME -> stringResource(R.string.speaker_me)
    Transcript.LEGACY_THEM -> stringResource(R.string.speaker_other)
    Transcript.LEGACY_UNKNOWN -> "—"
    else -> id
}

@Composable
private fun ChatSegment(
    seg: Transcript.Segment,
    accent: SpeakerAccent,
    speakerLabel: String,
    isFirstOfGroup: Boolean,
    onSeek: (ms: Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val bubbleBg = if (accent.isSelf) cs.primaryContainer else cs.surfaceContainerHigh
    val bubbleFg = if (accent.isSelf) cs.onPrimaryContainer else cs.onSurface

    // The "tail" corner on the speaker's side is tighter on the first bubble of a run.
    val r = 18.dp
    val tail = if (isFirstOfGroup) 6.dp else r
    val shape = if (accent.isSelf) {
        RoundedCornerShape(topStart = r, topEnd = r, bottomEnd = tail, bottomStart = r)
    } else {
        RoundedCornerShape(topStart = r, topEnd = r, bottomEnd = r, bottomStart = tail)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (accent.isSelf) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!accent.isSelf) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .padding(top = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isFirstOfGroup) {
                    SpeakerAvatar(label = speakerLabel, accent = accent)
                }
            }
            Spacer(Modifier.size(8.dp))
        }
        Column(
            horizontalAlignment = if (accent.isSelf) Alignment.End else Alignment.Start,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            if (isFirstOfGroup && !accent.isSelf) {
                Text(
                    speakerLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = accent.container,
                    modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
                )
            }
            Surface(
                onClick = { onSeek((seg.startSec * 1000).toInt()) },
                color = bubbleBg,
                contentColor = bubbleFg,
                shape = shape,
                modifier = Modifier.widthIn(max = 320.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    if (seg.nonSpeech.isNotEmpty()) {
                        Text(
                            seg.nonSpeech.map { "[${nonSpeechLabel(it)}]" }.joinToString(", "),
                            style = MaterialTheme.typography.labelSmall,
                            fontStyle = FontStyle.Italic,
                            color = bubbleFg.copy(alpha = 0.6f),
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    Text(
                        seg.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = bubbleFg,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.End)
                            .padding(top = 2.dp),
                    ) {
                        seg.tone?.let { tone ->
                            Text(
                                toneLabel(tone),
                                style = MaterialTheme.typography.labelSmall,
                                color = bubbleFg.copy(alpha = 0.55f),
                            )
                            Spacer(Modifier.size(6.dp))
                        }
                        Text(
                            formatTime((seg.startSec * 1000).toLong()),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = bubbleFg.copy(alpha = 0.65f),
                        )
                    }
                }
            }
        }
        if (accent.isSelf) {
            Spacer(Modifier.size(4.dp))
        }
    }
}

@Composable
private fun SpeakerAvatar(label: String, accent: SpeakerAccent) {
    val initial = label.trim().firstOrNull { it.isLetter() }?.uppercase() ?: "?"
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(accent.container),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = accent.onContainer,
        )
    }
}

@Composable
private fun toneLabel(t: String): String = when (t.lowercase()) {
    "friendly" -> stringResource(R.string.tone_friendly)
    "tense" -> stringResource(R.string.tone_tense)
    "excited" -> stringResource(R.string.tone_excited)
    "sad" -> stringResource(R.string.tone_sad)
    "angry" -> stringResource(R.string.tone_angry)
    "questioning" -> stringResource(R.string.tone_questioning)
    "neutral" -> stringResource(R.string.tone_neutral)
    else -> t
}

@Composable
private fun nonSpeechLabel(s: String): String = when (s.lowercase()) {
    "laugh" -> stringResource(R.string.nonspeech_laugh)
    "sigh" -> stringResource(R.string.nonspeech_sigh)
    "pause" -> stringResource(R.string.nonspeech_pause)
    "cough" -> stringResource(R.string.nonspeech_cough)
    "background_music" -> stringResource(R.string.nonspeech_music)
    "background_voice" -> stringResource(R.string.nonspeech_background_voice)
    else -> s
}

/** What the call was about and what was promised, above the full transcript. */
@Composable
private fun SummaryCard(summary: String?, actions: List<String>) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.summary_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (!summary.isNullOrBlank()) {
                Text(summary, style = MaterialTheme.typography.bodyLarge)
            }
            if (actions.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.summary_actions),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                actions.forEach { item ->
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Rounded.CheckCircleOutline,
                            contentDescription = null,
                            modifier = Modifier.padding(top = 2.dp).size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(item, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.primary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.lyo.callrec.R
import dev.lyo.callrec.contacts.ContactResolver
import dev.lyo.callrec.storage.CallRecord
import dev.lyo.callrec.telephony.CallMonitorService.Companion.MODE_VOICE_MEMO
import dev.lyo.callrec.transcription.TranscriptCodec
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RecordsList(
    items: List<CallRecord>,
    selected: Map<String, Unit>,
    avatarCache: SnapshotStateMap<String, String?>,
    inSelectionMode: Boolean,
    contentPadding: PaddingValues,
    onTapRow: (CallRecord) -> Unit,
    onLongPress: (CallRecord) -> Unit,
    onSwipeDelete: (CallRecord) -> Unit,
) {
    val ctx = LocalContext.current
    val grouped = remember(items) { groupByBucket(ctx, items) }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        grouped.forEach { (label, bucketItems) ->
            item(key = "h_$label") { Box(Modifier.animateItem()) { BucketHeader(label) } }
            items(bucketItems, key = { it.callId }) { rec ->
                RowSwipeable(
                    rec = rec,
                    isSelected = selected.containsKey(rec.callId),
                    inSelectionMode = inSelectionMode,
                    avatarCache = avatarCache,
                    onTap = { onTapRow(rec) },
                    onLongPress = { onLongPress(rec) },
                    onSwipeDelete = { onSwipeDelete(rec) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun BucketHeader(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 6.dp, start = 8.dp, end = 8.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun RowSwipeable(
    rec: CallRecord,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    avatarCache: SnapshotStateMap<String, String?>,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onSwipeDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onSwipeDelete()
                true
            } else {
                false
            }
        },
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = !inSelectionMode,
        backgroundContent = { SwipeBackground() },
        modifier = modifier.animateContentSize(),
    ) {
        RecordingRow(
            rec = rec,
            isSelected = isSelected,
            avatarCache = avatarCache,
            onTap = onTap,
            onLongPress = onLongPress,
        )
    }
}

@Composable
private fun SwipeBackground() {
    // Same shape role as RecordingRow's Card, or the backplate's corners
    // peek out from behind the row.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 2.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Icon(
            Icons.Outlined.Delete,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordingRow(
    rec: CallRecord,
    isSelected: Boolean,
    avatarCache: SnapshotStateMap<String, String?>,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    // JSON parse of the transcript; cache it so scrolling doesn't redo it.
    val aiTitle = remember(rec.transcript) { TranscriptCodec.extractTitle(rec.transcript) }
    val containerColor =
        if (isSelected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }

    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .combinedClickable(
                onClick = onTap,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress()
                },
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ContactAvatar(rec = rec, avatarCache = avatarCache, isSelected = isSelected)
            Spacer(Modifier.size(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = displayTitle(ctx, rec, aiTitle),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (rec.favorite) {
                        Spacer(Modifier.size(6.dp))
                        Icon(
                            Icons.Outlined.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Spacer(Modifier.size(2.dp))
                Text(
                    text = subtitle(rec),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = formatTime(rec.startedAt),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun subtitle(rec: CallRecord): String {
    val secs = (((rec.endedAt ?: rec.startedAt) - rec.startedAt) / 1000).coerceAtLeast(0)
    val dur = if (secs >= 60) {
        "%d:%02d".format(secs / 60, secs % 60)
    } else {
        stringResource(R.string.duration_seconds_short, secs)
    }
    val number = rec.contactNumber?.takeIf { it.isNotBlank() && rec.contactName != null }
    return if (number != null) "$dur  •  $number" else dur
}

/** A transcript-derived title wins for voice memos and for calls with no contact info. */
private fun displayTitle(ctx: Context, rec: CallRecord, aiTitle: String?): String {
    if (rec.mode == MODE_VOICE_MEMO) {
        if (!aiTitle.isNullOrBlank()) return aiTitle
        val stamp = DateTimeFormatter
            .ofPattern("d MMM, HH:mm", ctx.resources.configuration.locales[0])
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(rec.startedAt))
        return ctx.getString(R.string.voice_memo_subtitle_with_date, stamp)
    }
    if (rec.contactName == null && rec.contactNumber == null && !aiTitle.isNullOrBlank()) {
        return aiTitle
    }
    return rec.contactName ?: rec.contactNumber ?: ctx.getString(R.string.voice_memo_title)
}

@Composable
private fun ContactAvatar(
    rec: CallRecord,
    avatarCache: SnapshotStateMap<String, String?>,
    isSelected: Boolean,
) {
    val ctx = LocalContext.current
    val number = rec.contactNumber
    val bitmap by produceState<Bitmap?>(initialValue = null, number) {
        value = null
        if (number.isNullOrBlank()) return@produceState
        val uri = if (avatarCache.containsKey(number)) {
            avatarCache[number]
        } else {
            ContactResolver.resolvePhotoUri(ctx, number).also { avatarCache[number] = it }
        } ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openInputStream(uri.toUri())?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }

    val seed = rec.contactName ?: rec.contactNumber
    val (bg, fg) = avatarColors(seed, isSelected)
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        val bm = bitmap
        if (bm != null) {
            Image(
                bitmap = bm.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        } else {
            Text(
                text = initials(seed),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = fg,
            )
        }
    }
}

/**
 * Deterministic per-contact colour so photo-less avatars don't all look the
 * same; selection overrides it with primary as the "picked" cue.
 */
@Composable
private fun avatarColors(seed: String?, isSelected: Boolean): Pair<Color, Color> {
    val cs = MaterialTheme.colorScheme
    if (isSelected) return cs.primary to cs.onPrimary
    val palette = listOf(
        cs.primaryContainer to cs.onPrimaryContainer,
        cs.secondaryContainer to cs.onSecondaryContainer,
        cs.tertiaryContainer to cs.onTertiaryContainer,
    )
    val key = seed?.takeIf { it.isNotBlank() } ?: "?"
    return palette[key.hashCode().absoluteValue % palette.size]
}

private fun initials(src: String?): String {
    if (src.isNullOrBlank()) return "?"
    val cleaned = src.trim()
    return (cleaned.firstOrNull { it.isLetter() } ?: cleaned.first()).uppercase()
}

private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
private val DATE_FMT = DateTimeFormatter.ofPattern("d MMM").withZone(ZoneId.systemDefault())

private fun formatTime(ts: Long): String {
    val instant = Instant.ofEpochMilli(ts)
    val date = instant.atZone(ZoneId.systemDefault()).toLocalDate()
    return if (date == LocalDate.now()) TIME_FMT.format(instant) else DATE_FMT.format(instant)
}

private fun groupByBucket(
    ctx: Context,
    items: List<CallRecord>,
): List<Pair<String, List<CallRecord>>> {
    if (items.isEmpty()) return emptyList()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val yesterday = today.minusDays(1)
    val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val monthStart = today.withDayOfMonth(1)

    val locale = ctx.resources.configuration.locales[0]
    val monthFmt = DateTimeFormatter.ofPattern("LLLL yyyy", locale)

    val buckets = LinkedHashMap<String, MutableList<CallRecord>>()
    for (rec in items) {
        val date = Instant.ofEpochMilli(rec.startedAt).atZone(zone).toLocalDate()
        val label = when {
            date == today -> ctx.getString(R.string.primary_bucket_today)
            date == yesterday -> ctx.getString(R.string.primary_bucket_yesterday)
            !date.isBefore(weekStart) -> ctx.getString(R.string.primary_bucket_week)
            !date.isBefore(monthStart) -> ctx.getString(R.string.primary_bucket_month)
            else -> monthFmt.format(date).replaceFirstChar { it.titlecase(locale) }
        }
        buckets.getOrPut(label) { mutableListOf() }.add(rec)
    }
    return buckets.map { it.key to it.value }
}

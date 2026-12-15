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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        grouped.forEach { (label, showDate, bucketItems) ->
            item(key = "h_$label") { Box(Modifier.animateItem()) { BucketHeader(label) } }
            itemsIndexed(bucketItems, key = { _, it -> it.callId }) { index, rec ->
                RowSwipeable(
                    rec = rec,
                    shape = segmentShape(index, bucketItems.size),
                    showDate = showDate,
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
            .padding(top = 20.dp, bottom = 8.dp, start = 12.dp, end = 12.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun RowSwipeable(
    rec: CallRecord,
    shape: Shape,
    showDate: Boolean,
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
        // Only while swiping: the rows are translucent, so an always-drawn
        // backplate would show through them.
        backgroundContent = {
            if (dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart) SwipeBackground(shape)
        },
        modifier = modifier.animateContentSize(),
    ) {
        RecordingRow(
            rec = rec,
            shape = shape,
            showDate = showDate,
            isSelected = isSelected,
            avatarCache = avatarCache,
            onTap = onTap,
            onLongPress = onLongPress,
        )
    }
}

@Composable
private fun SwipeBackground(shape: Shape) {
    // Same shape as the row, or the backplate's corners peek out from behind it.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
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
    shape: Shape,
    showDate: Boolean,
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
            // Translucent so the ambient background shows through.
            MaterialTheme.colorScheme.surfaceBright.copy(alpha = 0.78f)
        }

    Card(
        shape = shape,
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
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ContactAvatar(rec = rec, avatarCache = avatarCache, isSelected = isSelected)
            Spacer(Modifier.size(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle(ctx, rec, aiTitle),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(2.dp))
                Text(
                    text = subtitle(rec, showDate),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (rec.favorite) {
                Spacer(Modifier.size(12.dp))
                Icon(
                    Icons.Rounded.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun subtitle(rec: CallRecord, showDate: Boolean): String {
    val secs = (((rec.endedAt ?: rec.startedAt) - rec.startedAt) / 1000).coerceAtLeast(0)
    val dur = if (secs >= 60) {
        "%d:%02d".format(secs / 60, secs % 60)
    } else {
        stringResource(R.string.duration_seconds_short, secs)
    }
    val instant = Instant.ofEpochMilli(rec.startedAt)
    val time = (if (showDate) DATE_TIME_FMT else TIME_FMT).format(instant)
    val number = rec.contactNumber?.takeIf { it.isNotBlank() && rec.contactName != null }
    return listOfNotNull(time, dur, number).joinToString(" · ")
}

/** One rounded group per day bucket: big outer corners, tight inner ones. */
private fun segmentShape(index: Int, count: Int): Shape {
    val outer = 24.dp
    val inner = 6.dp
    return RoundedCornerShape(
        topStart = if (index == 0) outer else inner,
        topEnd = if (index == 0) outer else inner,
        bottomStart = if (index == count - 1) outer else inner,
        bottomEnd = if (index == count - 1) outer else inner,
    )
}

/** A transcript-derived title wins for voice memos and for calls with no contact info. */
internal fun displayTitle(ctx: Context, rec: CallRecord, aiTitle: String?): String {
    if (rec.mode == MODE_VOICE_MEMO) {
        // The date lives in the subtitle and the bucket header.
        return aiTitle?.takeIf { it.isNotBlank() } ?: ctx.getString(R.string.voice_memo_title)
    }
    if (rec.contactName == null && rec.contactNumber == null && !aiTitle.isNullOrBlank()) {
        return aiTitle
    }
    return rec.contactName ?: rec.contactNumber ?: ctx.getString(R.string.voice_memo_title)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    val isMemo = rec.mode == MODE_VOICE_MEMO
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when {
        isSelected -> cs.primary to cs.onPrimary
        isMemo -> cs.tertiaryContainer to cs.onTertiaryContainer
        else -> avatarColors(seed, isSelected = false)
    }
    // Memos get the brand's cookie shape, calls a circle.
    val shape = if (isMemo) MaterialShapes.Cookie9Sided.toShape() else CircleShape
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(shape)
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
            val letter = rec.contactName?.let(::initials)
            when {
                isMemo -> Icon(Icons.Rounded.Mic, null, tint = fg, modifier = Modifier.size(24.dp))

                letter != null -> Text(
                    text = letter,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                )

                else -> Icon(Icons.Rounded.Call, null, tint = fg, modifier = Modifier.size(22.dp))
            }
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

private fun initials(src: String): String? = src.trim().firstOrNull { it.isLetter() }?.uppercase()

private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(ZoneId.systemDefault())

private fun groupByBucket(
    ctx: Context,
    items: List<CallRecord>,
): List<Bucket> {
    if (items.isEmpty()) return emptyList()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val yesterday = today.minusDays(1)
    val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val monthStart = today.withDayOfMonth(1)

    val locale = ctx.resources.configuration.locales[0]
    val monthFmt = DateTimeFormatter.ofPattern("LLLL yyyy", locale)

    val buckets = LinkedHashMap<String, MutableList<CallRecord>>()
    val recent = HashSet<String>()
    for (rec in items) {
        val date = Instant.ofEpochMilli(rec.startedAt).atZone(zone).toLocalDate()
        val label = when {
            date == today -> ctx.getString(R.string.primary_bucket_today)
            date == yesterday -> ctx.getString(R.string.primary_bucket_yesterday)
            !date.isBefore(weekStart) -> ctx.getString(R.string.primary_bucket_week)
            !date.isBefore(monthStart) -> ctx.getString(R.string.primary_bucket_month)
            else -> monthFmt.format(date).replaceFirstChar { it.titlecase(locale) }
        }
        if (date == today || date == yesterday) recent += label
        buckets.getOrPut(label) { mutableListOf() }.add(rec)
    }
    return buckets.map { Bucket(it.key, showDate = it.key !in recent, items = it.value) }
}

/** [showDate]: the bucket's header doesn't name the day, so rows show it. */
private data class Bucket(val label: String, val showDate: Boolean, val items: List<CallRecord>)

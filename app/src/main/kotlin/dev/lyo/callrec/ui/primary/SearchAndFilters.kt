// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.primary

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.lyo.callrec.R
import dev.lyo.callrec.storage.CallRecord
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal enum class PrimaryFilter { All, Today, Week, Favorites }

internal fun applyFilter(items: List<CallRecord>, filter: PrimaryFilter): List<CallRecord> {
    if (filter == PrimaryFilter.All) return items
    if (filter == PrimaryFilter.Favorites) return items.filter { it.favorite }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
    return items.filter { rec ->
        val d = Instant.ofEpochMilli(rec.startedAt).atZone(zone).toLocalDate()
        if (filter == PrimaryFilter.Today) d == today else !d.isBefore(weekStart)
    }
}

@Composable
internal fun SearchAndFilters(
    query: String,
    onQueryChange: (String) -> Unit,
    filter: PrimaryFilter,
    onFilterChange: (PrimaryFilter) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        TextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.primary_search_placeholder)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Outlined.Close, contentDescription = null)
                    }
                }
            },
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
        )
        Spacer(Modifier.height(10.dp))
        ButtonGroup(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrimaryFilter.entries.forEach { f ->
                ToggleButton(
                    checked = filter == f,
                    onCheckedChange = { onFilterChange(f) },
                    shapes = ToggleButtonDefaults.shapes(),
                ) {
                    if (f == PrimaryFilter.Favorites) {
                        Icon(
                            Icons.Outlined.Star,
                            contentDescription = null,
                            modifier = Modifier.size(ToggleButtonDefaults.IconSize),
                        )
                        Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
                    }
                    Text(
                        stringResource(
                            when (f) {
                                PrimaryFilter.All -> R.string.primary_filter_all
                                PrimaryFilter.Today -> R.string.primary_filter_today
                                PrimaryFilter.Week -> R.string.primary_filter_week
                                PrimaryFilter.Favorites -> R.string.primary_filter_favorites
                            },
                        ),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

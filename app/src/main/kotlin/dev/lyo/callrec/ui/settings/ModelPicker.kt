// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.lyo.callrec.R
import dev.lyo.callrec.transcription.ModelCatalog
import dev.lyo.callrec.transcription.ModelInfo
import java.util.Locale
import kotlinx.coroutines.launch

/** Settings row showing the chosen model; tap opens [ModelPickerSheet]. */
@Composable
internal fun ModelRow(model: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.settings_transcribe_model),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                prettyId(model),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private enum class Scope { Google, All }

/**
 * Searchable list of the audio models the configured server offers, Google's
 * first and newest on top, with the price per million audio tokens. Typing an
 * id that isn't listed offers it as a custom choice, so any server still works.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ModelPickerSheet(
    baseUrl: String,
    apiKey: String,
    current: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var models by remember { mutableStateOf<List<ModelInfo>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(Scope.Google) }

    LaunchedEffect(baseUrl, apiKey) {
        failed = false
        models = runCatching { ModelCatalog.fetch(baseUrl, apiKey) }
            .onFailure { failed = true }
            .getOrDefault(emptyList())
    }

    fun pick(id: String) {
        onPick(id)
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxHeight(0.9f)) {
            Text(
                stringResource(R.string.settings_transcribe_model),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(16.dp))
            TextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.model_picker_search)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, contentDescription = null) }
                    }
                },
                shape = MaterialTheme.shapes.extraLarge,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(12.dp))
            ButtonGroup(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Scope.entries.forEach { s ->
                    ToggleButton(
                        checked = filter == s,
                        onCheckedChange = { filter = s },
                        shapes = ToggleButtonDefaults.shapes(),
                    ) {
                        Text(
                            stringResource(
                                if (s == Scope.Google) R.string.model_picker_google else R.string.model_picker_all,
                            ),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            val list = models
            AnimatedContent(targetState = list == null, label = "models") { loading ->
                if (loading) {
                    Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator()
                    }
                } else {
                    val q = query.trim()
                    val shown = list.orEmpty()
                        .filter { filter == Scope.All || it.isGoogle }
                        .filter { q.isEmpty() || it.id.contains(q, true) || it.name.contains(q, true) }
                    // Offer a typed id only when it isn't listed and looks like one, or nothing matched.
                    val exact = q.isNotEmpty() && list.orEmpty().none { it.id == q } && (shown.isEmpty() || '/' in q)
                    LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 32.dp)) {
                        if (failed) {
                            item {
                                Text(
                                    stringResource(R.string.model_picker_failed),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                        if (exact) {
                            item(key = "custom") {
                                ModelItem(
                                    title = stringResource(R.string.model_picker_use, q),
                                    subtitle = null,
                                    price = null,
                                    selected = false,
                                    onClick = { pick(q) },
                                )
                            }
                        }
                        items(shown, key = { it.id }) { m ->
                            ModelItem(
                                title = prettyName(m.name),
                                subtitle = m.id,
                                price = m.pricePerMillion,
                                selected = m.id == current,
                                onClick = { pick(m.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelItem(title: String, subtitle: String?, price: Double?, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(MaterialTheme.shapes.large)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (price != null) {
            Spacer(Modifier.width(12.dp))
            Text(
                if (price == 0.0) stringResource(R.string.model_picker_free) else priceLabel(price),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

// "$0.30/M": USD per million audio tokens.
private fun priceLabel(perMillion: Double): String = if (perMillion < 1) {
    String.format(Locale.US, "$%.2f/M", perMillion)
} else {
    String.format(Locale.US, "$%.1f/M", perMillion)
}

// "Google: Gemini 3.5 Flash" -> "Gemini 3.5 Flash"
private fun prettyName(name: String): String = name.substringAfter(": ", name)

// "google/gemini-3.1-flash-lite-preview" -> "gemini-3.1-flash-lite-preview"
private fun prettyId(id: String): String = id.substringAfterLast('/')

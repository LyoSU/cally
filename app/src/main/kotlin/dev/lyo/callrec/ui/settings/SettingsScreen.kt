// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.lyo.callrec.BuildConfig
import dev.lyo.callrec.R
import dev.lyo.callrec.di.AppContainer
import dev.lyo.callrec.settings.AppSettings
import dev.lyo.callrec.settings.RecordingFormat
import dev.lyo.callrec.storage.FolderMigrationJob
import dev.lyo.callrec.storage.RecordingPaths
import dev.lyo.callrec.ui.components.strategyQuality
import dev.lyo.callrec.ui.legal.LegalDisclaimerSheet
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val autoRecord by container.settings.autoRecord.collectAsState(initial = true)
    val ringback by container.settings.recordIncludingRingback.collectAsState(initial = true)
    val sampleRate by container.settings.sampleRate.collectAsState(initial = 16_000)
    val format by container.settings.format.collectAsState(initial = RecordingFormat.AAC)
    val sttBaseUrl by container.settings.sttBaseUrl.collectAsState(initial = AppSettings.DEFAULT_STT_BASE_URL)
    val sttApiKey by container.settings.sttApiKey.collectAsState(initial = "")
    val sttModel by container.settings.sttModel.collectAsState(initial = AppSettings.DEFAULT_STT_MODEL)
    val cleanupAgeDays by container.settings.autoCleanupMaxAgeDays.collectAsState(initial = null)
    val cleanupSizeGb by container.settings.autoCleanupMaxSizeGb.collectAsState(initial = null)
    val capabilities by container.capabilities.flow.collectAsState(initial = null)
    val snackbar = remember { SnackbarHostState() }
    val cleanupAppliedMsg = stringResource(R.string.settings_cleanup_applied)
    var showLegalSheet by remember { mutableStateOf(false) }

    val recordingFolderUri by container.settings.recordingFolderUri.collectAsState(initial = null)
    var pendingFolderUri by remember { mutableStateOf<Uri?>(null) }
    val migrationProgress by FolderMigrationJob.progress.collectAsState(initial = null)
    val internalStorageLabel = stringResource(R.string.settings_storage_internal)
    val migrationDoneMsg = stringResource(R.string.settings_folder_migration_done)
    val migrationDoneWithFailuresMsg = stringResource(R.string.settings_folder_migration_done_with_failures)
    val folderGrantFailedMsg = stringResource(R.string.settings_folder_grant_failed)
    // getExternalFilesDir() touches the disk, so resolve it once.
    val defaultFolderPath = remember(ctx) {
        (ctx.getExternalFilesDir(null)?.resolve("recordings") ?: ctx.filesDir.resolve("recordings"))
            .absolutePath
    }

    // Recordings in a folder are reachable only through its grant, so keep it
    // until no row points there.
    suspend fun releaseFolderGrantIfUnused(uriString: String) {
        val docPrefix = "$uriString/document/"
        val referenced = container.db.calls().observeAll().first().any { row ->
            row.uplinkPath.startsWith(docPrefix) || row.downlinkPath?.startsWith(docPrefix) == true
        }
        if (referenced) return
        runCatching {
            ctx.contentResolver.releasePersistableUriPermission(
                Uri.parse(uriString),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val granted = runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }.isSuccess
            // Without a persisted grant every recording would silently fall
            // back to the private folder after the next process restart.
            if (!granted) {
                snackbar.showSnackbar(folderGrantFailedMsg)
                return@launch
            }
            val previous = recordingFolderUri
            container.settings.setRecordingFolderUri(uri.toString())
            if (previous != null && previous != uri.toString()) releaseFolderGrantIfUnused(previous)
            val hasLegacyRecordings = container.db.calls().selectAllFinalised().any { row ->
                !RecordingPaths.isSaf(row.uplinkPath) ||
                    row.downlinkPath?.let { !RecordingPaths.isSaf(it) } == true
            }
            if (hasLegacyRecordings) pendingFolderUri = uri
        }
    }
    val onResetFolder: () -> Unit = {
        scope.launch {
            val previous = recordingFolderUri
            container.settings.setRecordingFolderUri(null)
            previous?.let { releaseFolderGrantIfUnused(it) }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                }
                Spacer(Modifier.size(4.dp))
                Text(
                    stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
            }

            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                SectionHeader(stringResource(R.string.settings_section_recording))
                SettingCard {
                    ToggleRow(
                        title = stringResource(R.string.settings_auto_record),
                        checked = autoRecord,
                        onCheckedChange = { scope.launch { container.settings.setAutoRecord(it) } },
                    )
                    Divider()
                    ToggleRow(
                        title = stringResource(R.string.settings_ringback),
                        checked = ringback,
                        onCheckedChange = { scope.launch { container.settings.setRecordIncludingRingback(it) } },
                    )
                    Divider()
                    SampleRateRow(
                        current = sampleRate,
                        onSelect = {
                            scope.launch {
                                container.settings.setSampleRate(it)
                                container.recorder.setSampleRate(it)
                            }
                        },
                    )
                    Divider()
                    FormatRow(
                        current = format,
                        onSelect = { scope.launch { container.settings.setFormat(it) } },
                    )
                }

                SectionHeader(stringResource(R.string.settings_section_calibration))
                SettingCard {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            stringResource(R.string.settings_calibration_status),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        val preferred = capabilities?.preferredStrategy
                        val statusText = if (preferred != null) {
                            strategyQuality(preferred)
                        } else {
                            stringResource(R.string.settings_calibration_unknown)
                        }
                        Text(
                            statusText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        val calibrationDone = stringResource(R.string.settings_calibration_done)
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    container.capabilities.clear()
                                    snackbar.showSnackbar(calibrationDone)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.RestartAlt, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.settings_calibration_reset))
                        }
                    }
                }

                SectionHeader(stringResource(R.string.settings_section_transcribe))
                SettingCard {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            stringResource(R.string.settings_transcribe_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        PersistedTextField(
                            stored = sttBaseUrl,
                            persist = { v -> container.appScope.launch { container.settings.setSttBaseUrl(v) } },
                            label = stringResource(R.string.settings_transcribe_base_url),
                        )
                        Spacer(Modifier.height(8.dp))
                        PersistedTextField(
                            stored = sttApiKey,
                            persist = { v -> container.appScope.launch { container.settings.setSttApiKey(v) } },
                            label = stringResource(R.string.settings_transcribe_api_key),
                            visualTransformation = PasswordVisualTransformation(),
                        )
                        Spacer(Modifier.height(8.dp))
                        PersistedTextField(
                            stored = sttModel,
                            persist = { v -> container.appScope.launch { container.settings.setSttModel(v) } },
                            label = stringResource(R.string.settings_transcribe_model),
                        )
                    }
                }

                SectionHeader(stringResource(R.string.settings_section_cleanup))
                SettingCard {
                    CleanupChooserRow(
                        title = stringResource(R.string.settings_cleanup_age_title),
                        choices = AGE_CHOICES,
                        labelFor = { value ->
                            when {
                                value == null -> stringResource(R.string.settings_cleanup_off)
                                value == 365 -> stringResource(R.string.settings_cleanup_year_short)
                                else -> stringResource(R.string.settings_cleanup_days_short, value)
                            }
                        },
                        current = cleanupAgeDays,
                        onSelect = { v ->
                            scope.launch {
                                container.settings.setAutoCleanupMaxAgeDays(v)
                                if (v != null) snackbar.showSnackbar(cleanupAppliedMsg)
                            }
                        },
                    )
                    Divider()
                    CleanupChooserRow(
                        title = stringResource(R.string.settings_cleanup_size_title),
                        choices = SIZE_CHOICES,
                        labelFor = { value ->
                            if (value == null) {
                                stringResource(R.string.settings_cleanup_off)
                            } else {
                                stringResource(R.string.settings_cleanup_gb_short, value)
                            }
                        },
                        current = cleanupSizeGb,
                        onSelect = { v ->
                            scope.launch {
                                container.settings.setAutoCleanupMaxSizeGb(v)
                                if (v != null) snackbar.showSnackbar(cleanupAppliedMsg)
                            }
                        },
                    )
                    Text(
                        stringResource(R.string.settings_cleanup_keeps_favorites),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    )
                }

                SectionHeader(stringResource(R.string.settings_section_about))
                SettingCard {
                    InfoRow(
                        title = stringResource(R.string.settings_version),
                        value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    )
                    Divider()
                    LinkRow(
                        title = stringResource(R.string.settings_storage_path),
                        subtitle = recordingFolderUri
                            ?.let { formatTreeUri(it, internalStorageLabel) }
                            ?: defaultFolderPath,
                        onClick = { folderPicker.launch(null) },
                    )
                    if (recordingFolderUri != null) {
                        Divider()
                        LinkRow(
                            title = stringResource(R.string.settings_folder_reset_title),
                            onClick = onResetFolder,
                        )
                    }
                    Divider()
                    LinkRow(
                        title = stringResource(R.string.settings_legal_title),
                        onClick = { showLegalSheet = true },
                    )
                }

                Spacer(Modifier.height(40.dp))
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(16.dp),
        )

        if (showLegalSheet) {
            LegalDisclaimerSheet(
                requireAck = false,
                onAccept = { showLegalSheet = false },
                onDismiss = { showLegalSheet = false },
            )
        }

        pendingFolderUri?.let { target ->
            AlertDialog(
                onDismissRequest = { pendingFolderUri = null },
                title = { Text(stringResource(R.string.settings_folder_migrate_title)) },
                text = { Text(stringResource(R.string.settings_folder_migrate_message)) },
                confirmButton = {
                    TextButton(onClick = {
                        pendingFolderUri = null
                        // The move outlives this screen; only the result
                        // snackbar is tied to it.
                        val migration = container.appScope.async {
                            FolderMigrationJob.run(ctx.applicationContext, container.db, target)
                        }
                        scope.launch {
                            val result = migration.await()
                            val msg = if (result.failed == 0) {
                                migrationDoneMsg.format(result.done)
                            } else {
                                migrationDoneWithFailuresMsg.format(result.done, result.failed)
                            }
                            snackbar.showSnackbar(msg)
                        }
                    }) { Text(stringResource(R.string.settings_folder_migrate_confirm)) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingFolderUri = null }) {
                        Text(stringResource(R.string.settings_folder_migrate_skip))
                    }
                },
            )
        }

        migrationProgress?.let { p ->
            AlertDialog(
                onDismissRequest = {},
                confirmButton = {},
                title = { Text(stringResource(R.string.settings_folder_migrating_title)) },
                text = {
                    Column {
                        LinearProgressIndicator(
                            progress = { if (p.total > 0) p.done / p.total.toFloat() else 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("${p.done}/${p.total}")
                    }
                },
            )
        }
    }
}

/** `primary:Download/Cally` -> "Internal storage/Download/Cally"; SAF URIs have no real path. */
private fun formatTreeUri(uri: String, internalStorageLabel: String): String = runCatching {
    val docId = DocumentsContract.getTreeDocumentId(Uri.parse(uri))
    val parts = docId.split(":", limit = 2)
    val volume = if (parts.getOrNull(0) == "primary") internalStorageLabel else parts.getOrNull(0).orEmpty()
    val subPath = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
    if (subPath != null) "$volume/$subPath" else volume
}.getOrDefault(Uri.parse(uri).lastPathSegment ?: uri)

/**
 * Edits a local copy and saves it after a pause, on focus loss or Done, and on
 * leaving the screen. Binding straight to DataStore drops keystrokes.
 * `remember`, not `rememberSaveable`, so the API key stays out of saved state.
 */
@Composable
private fun PersistedTextField(
    stored: String,
    persist: (String) -> Unit,
    label: String,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    var text by remember { mutableStateOf(TextFieldValue(stored)) }
    var focused by remember { mutableStateOf(false) }
    var lastPersisted by remember { mutableStateOf(stored) }
    val focusManager = LocalFocusManager.current

    // Take outside changes (including the real value replacing the flow's
    // initial default) only while the user isn't typing.
    LaunchedEffect(stored) {
        lastPersisted = stored
        if (!focused && text.text != stored) text = TextFieldValue(stored)
    }

    val flush = {
        if (text.text != lastPersisted) {
            lastPersisted = text.text
            persist(text.text)
        }
    }
    LaunchedEffect(text.text) {
        delay(500)
        flush()
    }
    val latestFlush by rememberUpdatedState(flush)
    DisposableEffect(Unit) { onDispose { latestFlush() } }

    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged {
                if (focused && !it.isFocused) flush()
                focused = it.isFocused
            },
    )
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SampleRateRow(
    current: Int,
    onSelect: (Int) -> Unit,
) {
    Column(modifier = Modifier.padding(20.dp)) {
        Text(
            stringResource(R.string.settings_sample_rate),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(12.dp))
        ButtonGroup(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(8_000, 16_000, 48_000).forEach { rate ->
                ToggleButton(
                    checked = current == rate,
                    onCheckedChange = { onSelect(rate) },
                    shapes = ToggleButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.settings_sample_rate_khz, rate / 1000)) }
            }
        }
    }
}

@Composable
private fun FormatRow(
    current: RecordingFormat,
    onSelect: (RecordingFormat) -> Unit,
) {
    Column(modifier = Modifier.padding(20.dp)) {
        Text(
            stringResource(R.string.settings_format),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(12.dp))
        val options = listOf(
            RecordingFormat.AAC to stringResource(R.string.settings_format_aac),
            RecordingFormat.WAV to stringResource(R.string.settings_format_wav),
        )
        ButtonGroup(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (fmt, label) ->
                ToggleButton(
                    checked = current == fmt,
                    onCheckedChange = { onSelect(fmt) },
                    shapes = ToggleButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) { Text(label) }
            }
        }
    }
}

@Composable
private fun LinkRow(
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InfoRow(title: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        modifier = Modifier.padding(horizontal = 20.dp),
    )
}

// `null` means auto-cleanup is off.
private val AGE_CHOICES: List<Int?> = listOf(null, 7, 14, 30, 60, 90, 180, 365)
private val SIZE_CHOICES: List<Int?> = listOf(null, 1, 2, 5, 10, 20, 50)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CleanupChooserRow(
    title: String,
    choices: List<Int?>,
    labelFor: @Composable (Int?) -> String,
    current: Int?,
    onSelect: (Int?) -> Unit,
) {
    Column(modifier = Modifier.padding(20.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(12.dp))
        // Too many choices for one ButtonGroup row, so let them wrap.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            choices.forEach { value ->
                ToggleButton(
                    checked = current == value,
                    onCheckedChange = { onSelect(value) },
                    shapes = ToggleButtonDefaults.shapes(),
                ) { Text(labelFor(value)) }
            }
        }
    }
}

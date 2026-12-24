// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.lyo.callrec.BuildConfig
import dev.lyo.callrec.R
import dev.lyo.callrec.di.AppContainer
import dev.lyo.callrec.rules.RecordWhom
import dev.lyo.callrec.settings.AppSettings
import dev.lyo.callrec.settings.RecordingFormat
import dev.lyo.callrec.storage.FolderMigrationJob
import dev.lyo.callrec.storage.RecordingPaths
import dev.lyo.callrec.transcription.CloudTranscriber
import dev.lyo.callrec.ui.components.strategyQuality
import dev.lyo.callrec.ui.legal.LegalDisclaimerSheet
import kotlin.math.roundToInt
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
    val recordMessengers by container.settings.recordMessengers.collectAsState(initial = false)
    val recordWhom by container.settings.recordWhom.collectAsState(initial = RecordWhom.ALL)
    val excludedNumbers by container.settings.excludedNumbers.collectAsState(initial = emptySet())
    var showExceptions by remember { mutableStateOf(false) }
    val minCallSec by container.settings.minCallSec.collectAsState(initial = 0)
    val format by container.settings.format.collectAsState(initial = RecordingFormat.AAC)
    val sttBaseUrl by container.settings.sttBaseUrl.collectAsState(initial = AppSettings.DEFAULT_STT_BASE_URL)
    val sttApiKey by container.settings.sttApiKey.collectAsState(initial = "")
    val sttModel by container.settings.sttModel.collectAsState(initial = AppSettings.DEFAULT_STT_MODEL)
    var showModelPicker by remember { mutableStateOf(false) }
    if (showExceptions) {
        ExceptionsSheet(
            numbers = excludedNumbers,
            onAdd = { scope.launch { container.settings.excludeNumber(it) } },
            onRemove = { scope.launch { container.settings.includeNumber(it) } },
            onDismiss = { showExceptions = false },
        )
    }
    if (showModelPicker) {
        ModelPickerSheet(
            baseUrl = sttBaseUrl,
            apiKey = sttApiKey,
            current = sttModel,
            onPick = { v -> container.appScope.launch { container.settings.setSttModel(v) } },
            onDismiss = { showModelPicker = false },
        )
    }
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

    Surface(modifier = Modifier.fillMaxSize(), color = pageTone()) {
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
                    RecordWhomRow(
                        current = recordWhom,
                        enabled = autoRecord,
                        onSelect = { scope.launch { container.settings.setRecordWhom(it) } },
                    )
                    Divider()
                    ExceptionsRow(count = excludedNumbers.size, onClick = { showExceptions = true })
                    Divider()
                    MinCallRow(
                        currentSec = minCallSec,
                        onSelect = { scope.launch { container.settings.setMinCallSec(it) } },
                    )
                    Divider()
                    ToggleRow(
                        title = stringResource(R.string.settings_record_messengers),
                        checked = recordMessengers,
                        onCheckedChange = { scope.launch { container.settings.setRecordMessengers(it) } },
                        subtitle = if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            stringResource(R.string.settings_record_messengers_mic_only)
                        } else {
                            null
                        },
                    )
                    Divider()
                    FormatRow(
                        current = format,
                        onSelect = { scope.launch { container.settings.setFormat(it) } },
                    )
                    Divider()
                    val calibrationDone = stringResource(R.string.settings_calibration_done)
                    ResetRow(
                        title = stringResource(R.string.settings_calibration_status),
                        value = capabilities?.preferredStrategy?.let { strategyQuality(it) }
                            ?: stringResource(R.string.settings_calibration_unknown),
                        resetLabel = stringResource(R.string.settings_calibration_reset),
                        onReset = {
                            scope.launch {
                                container.capabilities.clear()
                                snackbar.showSnackbar(calibrationDone)
                            }
                        },
                    )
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
                            leadingIcon = Icons.Outlined.Link,
                        )
                        Spacer(Modifier.height(8.dp))
                        PersistedTextField(
                            stored = sttApiKey,
                            persist = { v -> container.appScope.launch { container.settings.setSttApiKey(v) } },
                            label = stringResource(R.string.settings_transcribe_api_key),
                            leadingIcon = Icons.Outlined.Key,
                            secret = true,
                        )
                        Spacer(Modifier.height(4.dp))
                        ModelRow(model = sttModel, onClick = { showModelPicker = true })
                        ConnectionTest(
                            key = listOf(sttBaseUrl, sttApiKey, sttModel),
                            enabled = sttBaseUrl.isNotBlank() && sttApiKey.isNotBlank(),
                            probe = { CloudTranscriber(container.appContext, container.settings).probe() },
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
    leadingIcon: ImageVector,
    secret: Boolean = false,
) {
    var text by remember { mutableStateOf(TextFieldValue(stored)) }
    var revealed by remember { mutableStateOf(false) }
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

    // Filled and borderless, like search: outlined boxes read as a web form.
    TextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        singleLine = true,
        leadingIcon = { Icon(leadingIcon, contentDescription = null) },
        trailingIcon = if (secret) {
            {
                IconButton(onClick = { revealed = !revealed }) {
                    Icon(
                        if (revealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = stringResource(
                            if (revealed) R.string.settings_hide_key else R.string.settings_show_key,
                        ),
                    )
                }
            }
        } else {
            null
        },
        visualTransformation = if (secret && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RoundedCornerShape(20.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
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

private sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data class Ok(val millis: Long) : TestState
    data object Rejected : TestState
    data class Failed(val reason: String) : TestState
}

/** Sends one real, tiny transcription request and says whether it went through. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConnectionTest(key: Any, enabled: Boolean, probe: suspend () -> Long) {
    val scope = rememberCoroutineScope()
    var state by remember(key) { mutableStateOf<TestState>(TestState.Idle) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalButton(
            onClick = {
                state = TestState.Running
                scope.launch {
                    state = runCatching { probe() }.fold(
                        onSuccess = { TestState.Ok(it) },
                        onFailure = { e ->
                            if (e is CloudTranscriber.KeyRejected) {
                                TestState.Rejected
                            } else {
                                TestState.Failed(e.message?.ifBlank { null } ?: e.javaClass.simpleName)
                            }
                        },
                    )
                }
            },
            enabled = state != TestState.Running && enabled,
            shapes = ButtonDefaults.shapes(),
        ) { Text(stringResource(R.string.settings_test_connection)) }
        Spacer(Modifier.size(12.dp))
        AnimatedContent(targetState = state, label = "test") { s ->
            when (s) {
                TestState.Idle -> Unit

                TestState.Running -> LoadingIndicator(Modifier.size(32.dp))

                is TestState.Ok -> TestResult(
                    Icons.Rounded.CheckCircle,
                    MaterialTheme.colorScheme.primary,
                    stringResource(R.string.settings_test_ok, "%.1f".format(s.millis / 1000.0)),
                )

                TestState.Rejected -> TestResult(
                    Icons.Rounded.Error,
                    MaterialTheme.colorScheme.error,
                    stringResource(R.string.settings_test_rejected),
                )

                is TestState.Failed -> TestResult(
                    Icons.Rounded.Error,
                    MaterialTheme.colorScheme.error,
                    stringResource(R.string.settings_test_failed, s.reason),
                )
            }
        }
    }
}

@Composable
private fun TestResult(icon: ImageVector, tint: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = tint, maxLines = 2)
    }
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
            containerColor = cardTone(),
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
    subtitle: String? = null,
) {
    // The whole row is the target; the switch only shows the state.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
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
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = null)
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
private fun ResetRow(title: String, value: String, resetLabel: String, onReset: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onReset) {
            Icon(Icons.Outlined.RestartAlt, contentDescription = resetLabel)
        }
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
private fun pageTone() = if (isSystemInDarkTheme()) {
    MaterialTheme.colorScheme.surface
} else {
    MaterialTheme.colorScheme.surfaceContainer
}

// In dark mode the lowest container is darker than the page, so cards would sink.
@Composable
private fun cardTone() = if (isSystemInDarkTheme()) {
    MaterialTheme.colorScheme.surfaceContainerHigh
} else {
    MaterialTheme.colorScheme.surfaceContainerLowest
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

@Composable
private fun CleanupChooserRow(
    title: String,
    choices: List<Int?>,
    labelFor: @Composable (Int?) -> String,
    current: Int?,
    onSelect: (Int?) -> Unit,
) {
    // A slider that snaps to the choices: one line instead of a wall of
    // pills. The value moves locally while dragging and is saved on release,
    // so the "applied" snackbar fires once.
    val savedIndex = choices.indexOf(current).coerceAtLeast(0)
    var dragIndex by remember(savedIndex) { mutableStateOf(savedIndex) }
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                labelFor(choices[dragIndex]),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = dragIndex.toFloat(),
            onValueChange = { dragIndex = it.roundToInt().coerceIn(0, choices.lastIndex) },
            onValueChangeFinished = { if (dragIndex != savedIndex) onSelect(choices[dragIndex]) },
            valueRange = 0f..choices.lastIndex.toFloat(),
            steps = (choices.size - 2).coerceAtLeast(0),
        )
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.primary

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.lyo.callrec.R
import dev.lyo.callrec.di.AppContainer
import dev.lyo.callrec.recorder.DaemonHealth
import dev.lyo.callrec.recorder.RecorderController.RecordingState
import dev.lyo.callrec.storage.BulkOps
import dev.lyo.callrec.storage.CallRecord
import dev.lyo.callrec.storage.RecordingPaths
import dev.lyo.callrec.telephony.CallMonitorService
import dev.lyo.callrec.ui.components.ambientBackground
import dev.lyo.callrec.ui.components.glass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * The single landing screen. The list scrolls under a glass header (title,
 * live status, search) and a big record button. Long-press a row to select.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@Composable
fun PrimaryScreen(
    container: AppContainer,
    daemonHealth: DaemonHealth,
    onOpenSettings: () -> Unit,
    onOpenPlayback: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val appCtx = ctx.applicationContext

    val recState by container.recorder.state.collectAsState()

    var query by remember { mutableStateOf("") }
    var favoritesOnly by remember { mutableStateOf(false) }

    val searchFlow = remember {
        snapshotFlow { query }
            .debounce(250)
            .distinctUntilChanged()
            .flatMapLatest { container.db.calls().observeSearch(it.trim()) }
    }
    val items by searchFlow.collectAsState(initial = emptyList())

    var pendingDeletion by remember { mutableStateOf<CallRecord?>(null) }
    val filteredItems by remember {
        derivedStateOf {
            val skip = pendingDeletion?.callId
            val base = if (skip == null) items else items.filterNot { it.callId == skip }
            applyFilter(base, favoritesOnly)
        }
    }

    val selected = remember { mutableStateMapOf<String, Unit>() }
    val hasSelection by remember { derivedStateOf { selected.isNotEmpty() } }
    var manualSelectMode by remember { mutableStateOf(false) }
    val selectionUiActive = hasSelection || manualSelectMode
    fun exitSelection() {
        selected.clear()
        manualSelectMode = false
    }

    var showDeleteDialog by remember { mutableStateOf(false) }
    val snackbarHost = remember { SnackbarHostState() }
    val avatarCache = remember { mutableStateMapOf<String, String?>() }

    // Resolved in composition rather than inside the effect: a resource read
    // through LocalContext bypasses Compose's locale tracking, so the snackbar
    // would keep the language the app started in after a per-app language change.
    val deletedMsg = stringResource(R.string.library_deleted)
    val undoLabel = stringResource(R.string.playback_delete_cancel)

    LaunchedEffect(pendingDeletion) {
        val rec = pendingDeletion ?: return@LaunchedEffect

        // The delete runs in the app scope so it still happens when this effect
        // is cancelled mid-snackbar (another swipe, navigating away); otherwise
        // the row would silently reappear.
        fun commit() = container.appScope.launch(Dispatchers.IO) {
            BulkOps.deleteFiles(appCtx, listOf(rec))
            container.db.calls().delete(rec.callId)
        }
        val result = try {
            snackbarHost.showSnackbar(
                message = deletedMsg,
                actionLabel = undoLabel,
                withDismissAction = false,
            )
        } catch (e: CancellationException) {
            commit()
            throw e
        }
        if (result == SnackbarResult.Dismissed) commit().join()
        pendingDeletion = null
    }

    fun sendRecorderAction(action: String) {
        val intent = Intent(ctx, CallMonitorService::class.java).setAction(action)
        ContextCompat.startForegroundService(ctx, intent)
    }

    val hazeState = rememberHazeState()
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(0.dp) }
    var dockHeight by remember { mutableStateOf(0.dp) }
    val recordingActive = recState is RecordingState.Active || recState is RecordingState.Probing

    Box(Modifier.fillMaxSize()) {
        // Everything that scrolls lives in the haze source, so the bars can blur it.
        Box(
            Modifier
                .fillMaxSize()
                .ambientBackground()
                .hazeSource(hazeState),
        ) {
            val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val listPadding = PaddingValues(top = headerHeight + 8.dp, bottom = maxOf(dockHeight, navBar) + 24.dp)
            when {
                items.isEmpty() && query.isBlank() -> EmptyDb(Modifier.padding(listPadding))

                filteredItems.isEmpty() && query.isNotBlank() -> EmptySearch(query, Modifier.padding(listPadding))

                filteredItems.isEmpty() -> EmptyFilter(Modifier.padding(listPadding))

                else -> RecordsList(
                    items = filteredItems,
                    selected = selected,
                    avatarCache = avatarCache,
                    inSelectionMode = selectionUiActive,
                    contentPadding = listPadding,
                    onTapRow = { rec ->
                        if (selectionUiActive) {
                            if (selected.containsKey(rec.callId)) {
                                selected.remove(rec.callId)
                            } else {
                                selected[rec.callId] = Unit
                            }
                        } else {
                            onOpenPlayback(rec.callId)
                        }
                    },
                    onLongPress = { rec ->
                        if (!selected.containsKey(rec.callId)) selected[rec.callId] = Unit
                    },
                    onSwipeDelete = { rec -> pendingDeletion = rec },
                )
            }
            // Rows fade out under the record button instead of colliding with it.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(160.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, MaterialTheme.colorScheme.background.copy(alpha = 0.92f)),
                        ),
                    ),
            )
        }

        // Glass header: title, live status, search.
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                // Measured outside the insets: the list must clear the whole bar.
                .onSizeChanged { headerHeight = with(density) { it.height.toDp() } }
                .glass(hazeState, RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(bottom = 12.dp),
        ) {
            AnimatedContent(
                targetState = selectionUiActive,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) },
                label = "topbar",
            ) { sel ->
                if (sel) {
                    SelectionTopBar(
                        count = selected.size,
                        onExit = ::exitSelection,
                        onSelectAll = {
                            filteredItems.forEach { selected[it.callId] = Unit }
                        },
                        onShare = {
                            shareMultiple(ctx, filteredItems.filter { selected.containsKey(it.callId) })
                            exitSelection()
                        },
                        onDelete = { showDeleteDialog = true },
                    )
                } else {
                    TitleBar(onSettings = onOpenSettings)
                }
            }

            val bannerVisible = recState !is RecordingState.Idle || daemonHealth.isFault
            AnimatedVisibility(
                visible = bannerVisible && !selectionUiActive,
                enter = fadeIn(tween(220)) + expandVertically(),
                exit = fadeOut(tween(160)) + shrinkVertically(),
            ) {
                StatusBanner(
                    daemonHealth = daemonHealth,
                    recState = recState,
                    levelsFlow = container.recorder.levels,
                    onStopRecord = { sendRecorderAction(CallMonitorService.ACTION_MANUAL_STOP) },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }

            AnimatedVisibility(
                visible = !selectionUiActive && items.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                SearchField(
                    query = query,
                    onQueryChange = { query = it },
                    favoritesOnly = favoritesOnly,
                    onFavoritesOnlyChange = { favoritesOnly = it },
                )
            }
        }

        // The one thing this screen is for: a big record button under the thumb.
        // While recording, the banner above carries Stop instead.
        AnimatedVisibility(
            visible = !recordingActive && !selectionUiActive,
            enter = scaleIn(initialScale = 0.6f) + fadeIn(),
            exit = scaleOut(targetScale = 0.6f) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { dockHeight = with(density) { it.height.toDp() } }
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 20.dp),
        ) {
            RecordButton(
                hazeState = hazeState,
                onClick = { sendRecorderAction(CallMonitorService.ACTION_MANUAL_START) },
            )
        }

        SnackbarHost(
            snackbarHost,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = dockHeight + 8.dp),
        )
    }

    if (showDeleteDialog) {
        val toDelete = filteredItems.filter { selected.containsKey(it.callId) }
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.playback_delete_title)) },
            text = { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.library_delete_bulk_msg, toDelete.size, toDelete.size)) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteDialog = false
                    exitSelection()
                    container.appScope.launch(Dispatchers.IO) {
                        BulkOps.deleteFiles(appCtx, toDelete)
                        toDelete.map { it.callId }.chunked(500).forEach { container.db.calls().deleteAll(it) }
                    }
                }) { Text(stringResource(R.string.playback_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.playback_delete_cancel))
                }
            },
        )
    }
}

@Composable
private fun TitleBar(onSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onSettings) {
            Icon(
                Icons.Outlined.Settings,
                contentDescription = stringResource(R.string.home_action_settings),
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RecordButton(hazeState: HazeState, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    // Glass ring around a solid button: the ring blurs the list behind it,
    // the button itself stays fully opaque so it never looks disabled.
    Box(
        modifier = Modifier
            .glass(hazeState, CircleShape)
            .padding(6.dp),
    ) {
        MediumFloatingActionButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onClick()
            },
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
        ) {
            Icon(
                Icons.Rounded.Mic,
                contentDescription = stringResource(R.string.primary_fab_record),
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@Composable
private fun SelectionTopBar(
    count: Int,
    onExit: () -> Unit,
    onSelectAll: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onExit) {
            Icon(Icons.Outlined.Close, contentDescription = null)
        }
        Spacer(Modifier.size(4.dp))
        Text(
            text = stringResource(R.string.primary_selection_count, count),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onSelectAll) {
            Icon(Icons.Outlined.DoneAll, contentDescription = null)
        }
        IconButton(onClick = onShare, enabled = count > 0) {
            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.library_share))
        }
        IconButton(onClick = onDelete, enabled = count > 0) {
            Icon(
                Icons.Outlined.Delete,
                contentDescription = stringResource(R.string.library_delete),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private fun shareMultiple(ctx: Context, records: List<CallRecord>) {
    val uris = records.mapNotNull { RecordingPaths.shareUri(ctx, it.uplinkPath) }
    if (uris.isEmpty()) return
    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "audio/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { ctx.startActivity(Intent.createChooser(intent, null)) }
}

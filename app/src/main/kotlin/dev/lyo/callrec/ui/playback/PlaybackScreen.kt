// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.playback

import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.lyo.callrec.R
import dev.lyo.callrec.codec.AudioMixer
import dev.lyo.callrec.codec.Waveform
import dev.lyo.callrec.core.L
import dev.lyo.callrec.di.AppContainer
import dev.lyo.callrec.playback.ScreenPlaybackController
import dev.lyo.callrec.rules.RecordRules
import dev.lyo.callrec.storage.CallRecord
import dev.lyo.callrec.storage.RecordingPaths
import dev.lyo.callrec.telephony.CallMonitorService.Companion.MODE_VOICE_MEMO
import dev.lyo.callrec.transcription.TranscriptCodec
import dev.lyo.callrec.ui.primary.displayTitle
import java.io.File
import kotlin.math.max
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Serial dispatcher for blocking MediaPlayer work (prepare, release), so a
 * release on dispose can never race a prepare still in flight.
 */
private val playerDispatcher = Dispatchers.IO.limitedParallelism(1)

@OptIn(FlowPreview::class)
@Composable
fun PlaybackScreen(
    container: AppContainer,
    callId: String,
    onBack: () -> Unit,
) {
    // Observed, so the title follows a fresh transcription.
    val rec by remember(callId) { container.db.calls().observeById(callId) }.collectAsState(initial = null)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    // Seeded once from the loaded record; saveable so edits survive rotation.
    var notes by rememberSaveable(callId) { mutableStateOf<String?>(null) }
    var favorite by rememberSaveable(callId) { mutableStateOf(false) }
    var seeded by rememberSaveable(callId) { mutableStateOf(false) }
    LaunchedEffect(rec?.callId) {
        val r = rec ?: return@LaunchedEffect
        if (!seeded) {
            notes = r.notes
            favorite = r.favorite
            seeded = true
        }
    }
    LaunchedEffect(callId, seeded) {
        if (!seeded) return@LaunchedEffect
        snapshotFlow { notes }
            .drop(1)
            .distinctUntilChanged()
            .debounce(1500)
            .collect { value ->
                runCatching { container.db.calls().setNotes(callId, value?.takeIf { it.isNotEmpty() }) }
                    .onFailure { L.w("Playback", "notes save failed", it) }
            }
    }

    // Old rows may point at a side that was deleted as silent; play whichever
    // file survives so the user doesn't hit ENOENT. Existence checks can hit
    // a SAF provider, hence off the main thread.
    val paths by produceState<Pair<String?, String?>>(null to null, rec?.uplinkPath, rec?.downlinkPath) {
        val r = rec ?: return@produceState
        value = withContext(Dispatchers.IO) {
            val up = r.uplinkPath.takeIf { RecordingPaths.exists(ctx, it) }
            val dn = r.downlinkPath?.takeIf { RecordingPaths.exists(ctx, it) }
            if (up != null) up to dn else dn to null
        }
    }
    val (primaryPath, secondaryPath) = paths
    val isDual = secondaryPath != null

    // Decoding a long AAC takes seconds; WaveformView shows a baseline until then.
    val primaryBins by produceState<FloatArray?>(null, primaryPath) {
        value = primaryPath?.let { buildBins(ctx, it) }
    }
    val secondaryBins by produceState<FloatArray?>(null, secondaryPath) {
        value = secondaryPath?.let { buildBins(ctx, it) }
    }

    val playerA = remember { MediaPlayer() }
    val playerB = remember { MediaPlayer() }

    var preparedA by remember { mutableStateOf(false) }
    var preparedB by remember { mutableStateOf(false) }
    var durationA by remember { mutableIntStateOf(0) }
    var durationB by remember { mutableIntStateOf(0) }

    var playing by remember { mutableStateOf(false) }
    var speedIdx by remember { mutableIntStateOf(1) }
    var positionMs by remember { mutableIntStateOf(0) }
    var volA by rememberSaveable(callId) { mutableFloatStateOf(1f) }
    var volB by rememberSaveable(callId) { mutableFloatStateOf(1f) }
    var seeking by remember { mutableStateOf(false) }
    var pendingSeek by remember { mutableFloatStateOf(0f) }

    val totalMs by remember { derivedStateOf { max(durationA, durationB) } }

    DisposableEffect(Unit) {
        onDispose {
            container.appScope.launch(playerDispatcher) {
                runCatching { playerA.release() }
                runCatching { playerB.release() }
            }
        }
    }

    LaunchedEffect(rec?.callId, primaryPath, secondaryPath) {
        rec ?: return@LaunchedEffect
        preparedA = false
        preparedB = false
        val pri = primaryPath ?: return@LaunchedEffect
        withContext(playerDispatcher) { playerA.prepareFrom(ctx, pri, volA) }?.let {
            durationA = it
            preparedA = true
        }
        val sec = secondaryPath ?: return@LaunchedEffect
        withContext(playerDispatcher) { playerB.prepareFrom(ctx, sec, volB) }?.let {
            durationB = it
            preparedB = true
        }
    }

    fun forEachPrepared(action: MediaPlayer.() -> Unit) {
        if (preparedA) runCatching { playerA.action() }
        if (preparedB) runCatching { playerB.action() }
    }

    fun seekToMs(target: Int) {
        if (preparedA) runCatching { playerA.seekTo(target.coerceAtMost(durationA)) }
        if (preparedB) runCatching { playerB.seekTo(target.coerceAtMost(durationB)) }
        positionMs = target
    }

    fun setPlaying(target: Boolean) {
        if (!preparedA) return
        if (target) {
            if (positionMs >= totalMs && totalMs > 0) {
                forEachPrepared { seekTo(0) }
                positionMs = 0
            }
            forEachPrepared { start() }
        } else {
            forEachPrepared { pause() }
        }
        playing = target
    }

    fun skipBy(deltaMs: Int) = seekToMs((positionMs + deltaMs).coerceIn(0, totalMs))

    // The system MediaSession mirrors the in-screen player; its transport
    // callbacks route back to the same functions the on-screen buttons use.
    val playbackController = remember { ScreenPlaybackController() }
    SideEffect {
        playbackController.title = rec?.let { displayTitle(ctx, it, TranscriptCodec.extractTitle(it.transcript)) } ?: ""
        playbackController.subtitle = rec?.contactNumber.orEmpty()
        playbackController.durationMs = totalMs.toLong()
        playbackController.positionMs = positionMs.toLong()
        playbackController.isPlaying = playing
        playbackController.speed = SPEED_OPTIONS[speedIdx]
        playbackController.onPlay = { setPlaying(true) }
        playbackController.onPause = { setPlaying(false) }
        playbackController.onSeek = { seekToMs(it.toInt().coerceIn(0, totalMs)) }
        playbackController.onSkipBack = { skipBy(-10_000) }
        playbackController.onSkipForward = { skipBy(10_000) }
    }

    // Push only on state-defining changes; the lockscreen interpolates
    // progress itself. Position is bucketed to 1 s so seeks register but
    // the 100 ms polling does not.
    LaunchedEffect(
        rec?.callId,
        primaryPath,
        secondaryPath,
        totalMs,
        playing,
        speedIdx,
        positionMs / 1000,
    ) {
        if (rec != null) container.mediaSession.push()
    }
    DisposableEffect(rec?.callId) {
        if (rec != null) container.mediaSession.attach(playbackController)
        onDispose { container.mediaSession.detach() }
    }

    LaunchedEffect(speedIdx, preparedA, preparedB) {
        val params = PlaybackParams().setSpeed(SPEED_OPTIONS[speedIdx])
        // Setting params on a prepared player starts it, so re-pause when idle.
        forEachPrepared {
            playbackParams = params
            if (!playing) pause()
        }
    }

    // MediaPlayer has no position callback, so poll while playing.
    LaunchedEffect(playing, preparedA) {
        while (playing && preparedA) {
            if (!seeking) positionMs = runCatching { playerA.currentPosition }.getOrDefault(0)
            if (positionMs >= totalMs && totalMs > 0) {
                playing = false
                forEachPrepared { pause() }
                positionMs = totalMs
                break
            }
            delay(100)
        }
    }

    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var sharingMix by remember { mutableStateOf(false) }

    if (showShareSheet) {
        ShareChoiceDialog(
            preparing = sharingMix,
            onStereo = {
                val r = rec ?: return@ShareChoiceDialog
                sharingMix = true
                scope.launch {
                    val ok = Sharing.shareStereoMix(ctx, r)
                    sharingMix = false
                    showShareSheet = false
                    if (!ok) L.w("Playback", "stereo mix failed for ${r.callId}")
                }
            },
            onSeparate = {
                val r = rec ?: return@ShareChoiceDialog
                showShareSheet = false
                scope.launch { Sharing.shareSeparate(ctx, r) }
            },
            onDismiss = { if (!sharingMix) showShareSheet = false },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.playback_delete_title)) },
            text = { Text(stringResource(R.string.playback_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    val r = rec ?: return@TextButton
                    runCatching { playerA.stop() }
                    runCatching { playerB.stop() }
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { RecordingPaths.delete(ctx, r.uplinkPath) }
                            r.downlinkPath?.let { runCatching { RecordingPaths.delete(ctx, it) } }
                        }
                        container.db.calls().delete(r.callId)
                        onBack()
                    }
                }) { Text(stringResource(R.string.playback_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.playback_delete_cancel))
                }
            },
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            TopBar(
                title = rec?.let { displayTitle(ctx, it, TranscriptCodec.extractTitle(it.transcript)) } ?: "",
                favorite = favorite,
                onBack = onBack,
                onToggleFavorite = {
                    val next = !favorite
                    favorite = next
                    scope.launch {
                        runCatching { container.db.calls().setFavorite(callId, next) }
                            .onFailure { L.w("Playback", "favorite save failed", it) }
                    }
                },
                onShare = onShareClicked@{
                    val r = rec ?: return@onShareClicked
                    if (isDual) {
                        showShareSheet = true
                    } else {
                        scope.launch { Sharing.shareSingle(ctx, r) }
                    }
                },
                onDelete = { showDeleteConfirm = true },
            )

            ScrubberCard(
                primaryBins = primaryBins,
                secondaryBins = secondaryBins,
                positionMs = if (seeking) (pendingSeek * totalMs).toLong() else positionMs.toLong(),
                totalMs = totalMs.toLong(),
                onScrubStart = { seeking = true },
                onScrub = { pendingSeek = it },
                onScrubEnd = {
                    seeking = false
                    seekToMs((pendingSeek * totalMs).roundToLong().toInt())
                },
            )

            // Per-side mixer only for dual recordings; single tracks use the system volume.
            if (isDual) {
                VolumeMixer(
                    volA = volA,
                    volB = volB,
                    onVolA = {
                        volA = it
                        runCatching { playerA.setVolume(it, it) }
                    },
                    onVolB = {
                        volB = it
                        runCatching { playerB.setVolume(it, it) }
                    },
                )
            }

            TransportRow(
                playing = playing,
                onSkipBack = { skipBy(-10_000) },
                onPlayPause = { setPlaying(!playing) },
                onSkipForward = { skipBy(10_000) },
            )

            SpeedSelector(
                selected = speedIdx,
                onSelect = { speedIdx = it },
            )

            rec?.let { r ->
                val sttFile by produceState<File?>(
                    primaryPath?.takeUnless { RecordingPaths.isSaf(it) }?.let { File(it) },
                    r.callId,
                    primaryPath,
                    secondaryPath,
                ) {
                    val pri = primaryPath ?: return@produceState
                    val sec = secondaryPath ?: return@produceState
                    value = withContext(Dispatchers.Default) { sttMix(ctx, r.callId, pri, sec) }
                }
                val sttPath = sttFile?.absolutePath ?: primaryPath ?: return@let
                TranscriptionSection(
                    container = container,
                    callId = callId,
                    audioPath = sttPath,
                    persistedTranscript = r.transcript,
                    onSeek = { ms ->
                        seekToMs(ms.coerceIn(0, totalMs))
                        // Tapping a transcript line plays from there.
                        if (!playing && preparedA) {
                            forEachPrepared { start() }
                            playing = true
                        }
                    },
                )
            }

            // Zero-height item: adds one extra spacedBy gap above the notes.
            Spacer(Modifier.height(0.dp))

            NotesField(
                value = notes.orEmpty(),
                onChange = { notes = it },
                onCommit = {
                    scope.launch {
                        runCatching {
                            container.db.calls().setNotes(callId, notes?.takeIf { it.isNotEmpty() })
                        }.onFailure { L.w("Playback", "notes commit failed", it) }
                    }
                },
            )

            rec?.let { MetaCard(it, isDual) }

            // One tap from a call to "never record this number again".
            val callNumber = rec?.takeIf { it.mode != MODE_VOICE_MEMO }?.contactNumber?.takeIf { it.isNotBlank() }
            if (callNumber != null) {
                val excluded by container.settings.excludedNumbers.collectAsState(initial = emptySet())
                val isExcluded = excluded.any { RecordRules.sameNumber(it, callNumber) }
                TextButton(
                    onClick = {
                        scope.launch {
                            if (isExcluded) {
                                container.settings.includeNumber(callNumber)
                            } else {
                                container.settings.excludeNumber(callNumber)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(if (isExcluded) R.string.rules_record_again else R.string.rules_never_record_this),
                    )
                }
            }
        }
    }
}

/** Resets and synchronously prepares; returns the duration, or null on failure. Blocking. */
private fun MediaPlayer.prepareFrom(ctx: Context, path: String, volume: Float): Int? = runCatching {
    reset()
    setDataSource(ctx, RecordingPaths.playableUri(path))
    prepare()
    setVolume(volume, volume)
    duration.coerceAtLeast(0)
}.onFailure { L.w("Playback", "prepare failed: ${it.message}") }.getOrNull()

private suspend fun buildBins(ctx: Context, path: String): FloatArray? = withContext(Dispatchers.Default) {
    RecordingPaths.materializeToCache(ctx, path)
        ?.let { Waveform.buildBins(it) }
        ?.let { Waveform.normalize(it) }
}

/**
 * Mono mix of both sides for STT, with per-side RMS normalisation so the
 * louder uplink mic doesn't drown out the post-codec downlink (the model
 * downmixes stereo anyway, so panning wouldn't help). Cached by mtime;
 * falls back to the primary side if the secondary can't be read or mixing
 * fails. Blocking: decodes both tracks.
 */
private fun sttMix(ctx: Context, callId: String, priPath: String, secPath: String): File? {
    val priFile = RecordingPaths.materializeToCache(ctx, priPath) ?: return null
    val secFile = RecordingPaths.materializeToCache(ctx, secPath) ?: return priFile
    val mixed = File(ctx.cacheDir, "stt/$callId-stt.wav")
    if (mixed.exists() && mixed.lastModified() >= maxOf(priFile.lastModified(), secFile.lastModified())) {
        return mixed
    }
    mixed.parentFile?.mkdirs()
    return AudioMixer.mixNormalizedMonoForStt(priFile, secFile, mixed) ?: priFile
}

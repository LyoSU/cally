// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.recorder

import android.media.AudioFormat
import android.os.ParcelFileDescriptor
import dev.lyo.callrec.aidl.IRecorderService
import dev.lyo.callrec.codec.AacEncoder
import dev.lyo.callrec.codec.AudioLevelMeter
import dev.lyo.callrec.codec.PcmEncoder
import dev.lyo.callrec.codec.WavEncoder
import dev.lyo.callrec.core.L
import dev.lyo.callrec.settings.RecordingFormat
import dev.lyo.callrec.storage.RecordingFile
import dev.lyo.callrec.storage.RecordingStorage
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Smart recorder. Combines a hard-coded fallback ladder with an in-call live
 * verification loop:
 *
 *   1. Pick a [Strategy] via [StrategyPolicy.orderedLadder]: cached preferred
 *      first, then the natural ladder, skipping `knownSilent` / `knownFailedInit`.
 *   2. Open the AudioRecord(s) via Shizuku UserService.
 *   3. Pump PCM into the encoder, **and** through an [AudioLevelMeter]
 *      that updates [levels] for the UI in real time.
 *   4. After [SILENCE_GRACE_MS] of silence on EVERY active track, move on to
 *      the next strategy. Silent probes only become cache strikes if a later
 *      strategy in the same call turns out audible (see [StrategyPolicy]).
 *
 * Start/stop are sequenced by [SessionGate] so a stop that races a start can
 * never leave an ownerless recording behind.
 */
class RecorderController(
    private val client: ShizukuClient,
    private val storage: RecordingStorage,
    private val capabilities: CapabilitiesStore,
    private val scope: CoroutineScope,
    private val sampleRate: Int = 16_000,
    private val formatProvider: () -> RecordingFormat = { RecordingFormat.AAC },
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private fun currentExt(): String = when (formatProvider()) {
        RecordingFormat.WAV -> "wav"
        RecordingFormat.AAC -> "m4a"
    }
    private fun newEncoder(file: RecordingFile): PcmEncoder = when (formatProvider()) {
        RecordingFormat.WAV -> WavEncoder(file)
        RecordingFormat.AAC -> AacEncoder(file)
    }

    enum class TrackSide { Uplink, Downlink }

    /** Why a track's file may be incomplete even though the call kept recording. */
    enum class PumpError { EncoderOpen, EncoderWrite, PipeRead, Unexpected }

    sealed interface Outcome {
        /**
         * @param silentSide a side that never rose above its noise floor for the
         *   whole call. Both files are always kept — the "silent" side can still
         *   be the one that matters (e.g. a quiet remote party).
         */
        data class Dual(
            val uplink: RecordingFile,
            val downlink: RecordingFile,
            val strategy: Strategy,
            val silentSide: TrackSide? = null,
            val trackErrors: Map<TrackSide, PumpError> = emptyMap(),
        ) : Outcome
        data class Single(
            val file: RecordingFile,
            val strategy: Strategy,
            val trackError: PumpError? = null,
        ) : Outcome

        /** [reason] is diagnostic text for logs; show [kind] to users. */
        data class Failed(val reason: String, val kind: FailureReason = FailureReason.Unknown) : Outcome
    }

    sealed interface RecordingState {
        data object Idle : RecordingState
        data class Probing(val attempting: Strategy) : RecordingState

        /** [startedAt] is wall-clock millis, for the live timer. */
        data class Active(val outcome: Outcome, val startedAt: Long) : RecordingState

        /** [reason] is diagnostic text for logs; show [kind] to users. */
        data class Failed(val reason: String, val kind: FailureReason = FailureReason.Unknown) : RecordingState
    }

    /** Live level snapshot. UI reads this to draw the waveform bars. */
    data class Levels(
        val uplinkRms: Float = 0f,
        val downlinkRms: Float = 0f,
        /** True iff there's an active downlink/remote-side track. */
        val hasDownlink: Boolean = false,
        val totalFrames: Long = 0L,
        /**
         * Voice-memo session — there is no remote party at all. UI suppresses
         * the second meter row entirely (instead of greying it out) so the
         * user is not led to believe "the other side exists but is silent".
         */
        val voiceMemo: Boolean = false,
    )

    private val _state = MutableStateFlow<RecordingState>(RecordingState.Idle)
    val state: StateFlow<RecordingState> = _state

    private val _levels = MutableStateFlow(Levels())
    val levels: StateFlow<Levels> = _levels

    private val gate = SessionGate(scope)
    private val pumpThreads = mutableListOf<Thread>()
    private val pumpErrors = ConcurrentHashMap<String, PumpError>()
    private var watchdog: Job? = null

    @Volatile private var uplinkMeter: AudioLevelMeter? = null

    @Volatile private var downlinkMeter: AudioLevelMeter? = null

    @Volatile private var activeOutcome: Outcome? = null

    /** Whether this session's end-of-call verdict may touch the capability cache. */
    @Volatile private var sessionMutatesCache = false

    /**
     * Starts the most likely strategy and verifies it produces audible PCM.
     * If the verification fails, automatically rolls down the ladder.
     *
     * Fire-and-forget; subscribe to [state] / [levels].
     *
     * @param callAudioLive false when the platform audio mode was not
     *   IN_CALL / IN_COMMUNICATION at start — silence then says nothing about
     *   the strategy, so the capability cache is left untouched.
     */
    fun start(callId: String, voiceMemo: Boolean = false, callAudioLive: Boolean = true, messenger: Boolean = false) {
        gate.launchStart { gen ->
            try {
                startInternal(callId, voiceMemo, callAudioLive, messenger, gen)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                L.e("Recorder", "start crashed", t)
                _state.value = RecordingState.Failed("start crashed: ${t.javaClass.simpleName}", FailureReason.Unknown)
            }
        }
    }

    private fun boundService(): IRecorderService? = (client.health.value as? DaemonHealth.Bound)?.service

    private fun fail(reason: String, kind: FailureReason) {
        _state.value = RecordingState.Failed(reason, kind)
    }

    private suspend fun startInternal(callId: String, voiceMemo: Boolean, callAudioLive: Boolean, messenger: Boolean, gen: Long) {
        if (activeOutcome != null) {
            L.w("Recorder", "start() while already active — ignored")
            return
        }
        var svc = boundService() ?: run {
            L.e("Recorder", "UserService not bound — Shizuku binding race?")
            fail("UserService not bound", FailureReason.DaemonUnavailable)
            return
        }
        var rebindLeft = 1
        _levels.value = Levels(voiceMemo = voiceMemo)

        // Bypass health gate — refuse early on Failed (avoids cache poison),
        // proceed but don't mutate cache on Degraded, normal flow on Full.
        val bypassHealth = try {
            svc.bypassHealth
        } catch (_: android.os.DeadObjectException) {
            rebindLeft--
            svc = client.rebind() ?: run {
                fail("daemon unreachable", FailureReason.DaemonUnavailable)
                return
            }
            runCatching { svc.bypassHealth }.getOrElse {
                fail("daemon unreachable", FailureReason.DaemonUnavailable)
                return
            }
        } catch (_: android.os.RemoteException) {
            L.e("Recorder", "bypassHealth IPC failed — daemon unreachable")
            fail("daemon unreachable", FailureReason.DaemonUnavailable)
            return
        }
        if (bypassHealth == BYPASS_FAILED) {
            L.e("Recorder", "Bypass non-functional on ${android.os.Build.FINGERPRINT}")
            fail("Bypass non-functional on this build", FailureReason.BypassBroken)
            return
        }

        // A daemon with daemon=true outlives our process; if a previous app
        // instance died mid-recording it is still RECORDING and rejects every
        // start with "not IDLE", which would read as init failure.
        val daemonState = runCatching { svc.state }.getOrDefault(DAEMON_IDLE)
        if (daemonState != DAEMON_IDLE) {
            L.w("Recorder", "daemon left in state=$daemonState — stopping it first")
            runCatching { svc.stop() }
        }

        val mutateCache = bypassHealth == BYPASS_FULL && callAudioLive
        if (!callAudioLive) L.i("Recorder", "audio mode not in-call — cache is read-only this session")

        if (mutateCache) capabilities.update { StrategyPolicy.decay(it, clock()) }
        val caps = capabilities.current() ?: Capabilities(android.os.Build.FINGERPRINT, null)
        L.i("Recorder", "caps preferred=${caps.preferredStrategy?.name ?: "-"} silent=${caps.knownSilent.map { it.name }} failedInit=${caps.knownFailedInit.map { it.name }}")
        if (messenger) {
            startMessenger(svc, callId, gen)
            return
        }
        if (voiceMemo) {
            // No call audio path — pin to MIC and skip both the device
            // capability cache and the silence watchdog (mic ambient is
            // expected to be quiet at start).
            L.i("Recorder", "voiceMemo=true → MIC-only ladder")
            startMicOnly(svc, callId, gen, initFailure = FailureReason.InitFailed)
            return
        }
        val ladder = StrategyPolicy.orderedLadder(caps).ifEmpty {
            // Everything failed init — likely stale. Better to retry than to
            // declare the device dead.
            L.w("Recorder", "ladder filter emptied — using full natural list as last resort")
            if (mutateCache) capabilities.update { it.copy(knownFailedInit = emptySet(), knownSilent = emptySet()) }
            Strategy.entries.filterNot { it.isMessenger }
        }
        L.i("Recorder", "callId=$callId ladder=${ladder.map { it.name }}")

        val silentProbes = mutableListOf<Strategy>()
        var initFailures = 0
        var i = 0
        while (i < ladder.size) {
            val strategy = ladder[i]
            if (!gate.isCurrent(gen)) return
            _state.value = RecordingState.Probing(strategy)
            L.d("Recorder", "trying ${strategy.name}…")
            when (val result = openStrategy(svc, callId, strategy)) {
                is OpenResult.Transient -> {
                    L.w("Recorder", "${strategy.name} TRANSIENT: ${result.reason}")
                    if (result.recovery != null && rebindLeft > 0) {
                        rebindLeft--
                        when (result.recovery) {
                            Recovery.Rebind -> {
                                svc = client.rebind() ?: run {
                                    fail(result.reason, result.kind)
                                    return
                                }
                            }

                            Recovery.StopDaemon -> runCatching { svc.stop() }
                        }
                        L.i("Recorder", "retrying ${strategy.name} after ${result.recovery}")
                        continue
                    }
                    fail(result.reason, result.kind)
                    return // bail without cache mutation
                }

                is OpenResult.InitFailure -> {
                    L.w("Recorder", "${strategy.name} INIT_FAIL: ${result.reason}")
                    if (mutateCache) capabilities.update { StrategyPolicy.recordInitFailure(it, strategy) }
                    initFailures++
                    i++
                }

                is OpenResult.Success -> {
                    L.i("Recorder", "${strategy.name} opened → verifying audibility")
                    adopt(result.outcome)
                    when (val verdict = waitForSignalOrSilence(gen)) {
                        is Verdict.Audible -> {
                            L.i("Recorder", "${strategy.name} AUDIBLE — adopting (uplink=${uplinkMeter?.lastRms} dn=${downlinkMeter?.lastRms} callPath=${verdict.callPath})")
                            sessionMutatesCache = mutateCache
                            if (mutateCache) {
                                capabilities.update {
                                    StrategyPolicy.commitRun(it, silentProbes, strategy, verdict.callPath)
                                }
                            }
                            return
                        }

                        Verdict.Silent -> {
                            L.w("Recorder", "${strategy.name} SILENT for ${SILENCE_GRACE_MS}ms (uplink=${uplinkMeter?.lastRms} dn=${downlinkMeter?.lastRms})")
                            if (strategy == Strategy.SingleMic) {
                                // Last resort: keep recording, but a quiet mic proves
                                // nothing, so earlier silent probes are not committed.
                                L.i("Recorder", "SingleMic ambient was quiet but adopting anyway (last-resort)")
                                sessionMutatesCache = false
                                return
                            }
                            // Release this AudioRecord before draining the pumps —
                            // otherwise the next start fails with "not IDLE".
                            runCatching { svc.stop() }
                            silentProbes += strategy
                            withContext(Dispatchers.IO) { teardown() }
                            // A few seconds of zero PCM, not worth keeping.
                            when (val out = activeOutcome) {
                                is Outcome.Dual -> {
                                    runCatching { storage.delete(out.uplink.path) }
                                    runCatching { storage.delete(out.downlink.path) }
                                }

                                is Outcome.Single -> runCatching { storage.delete(out.file.path) }

                                else -> Unit
                            }
                            activeOutcome = null
                            i++
                        }

                        Verdict.UserStopped -> return
                    }
                }
            }
        }
        if (silentProbes.isNotEmpty()) L.i("Recorder", "discarding ${silentProbes.size} silent probe(s) — no audible strategy proved call audio was live")
        if (initFailures == ladder.size) {
            fail("All strategies failed to initialise", FailureReason.InitFailed)
        } else {
            fail("All strategies returned silence", FailureReason.AllSilent)
        }
    }

    /** Voice memos, and messenger calls whose other side can't be captured. */
    private fun startMicOnly(svc: IRecorderService, callId: String, gen: Long, initFailure: FailureReason) {
        sessionMutatesCache = false
        _state.value = RecordingState.Probing(Strategy.SingleMic)
        when (val result = openStrategy(svc, callId, Strategy.SingleMic)) {
            is OpenResult.Transient -> {
                L.w("Recorder", "mic-only TRANSIENT: ${result.reason}")
                fail(result.reason, result.kind)
            }

            is OpenResult.InitFailure -> {
                L.w("Recorder", "mic-only INIT_FAIL: ${result.reason}")
                fail(result.reason, initFailure)
            }

            is OpenResult.Success -> {
                adopt(result.outcome)
                startWatchdog(gen)
            }
        }
    }

    /**
     * Messenger calls skip the ladder and the capability cache. Capturing the
     * other side needs Android 14 and a phone that allows it; anywhere else the
     * mic is all there is.
     */
    private fun startMessenger(svc: IRecorderService, callId: String, gen: Long) {
        sessionMutatesCache = false
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            L.i("Recorder", "messenger: no two-sided capture before Android 14, recording the mic only")
            startMicOnly(svc, callId, gen, initFailure = FailureReason.MessengerUnsupported)
            return
        }
        _state.value = RecordingState.Probing(Strategy.Messenger)
        val outcome = try {
            tryMessenger(svc, callId)
        } catch (e: Exception) {
            L.w("Recorder", "messenger start failed: ${e.message}")
            fail("messenger: ${e.javaClass.simpleName}", FailureReason.DaemonUnavailable)
            return
        }
        if (outcome == null) {
            val err = runCatching { svc.lastError }.getOrNull().orEmpty()
            L.w("Recorder", "messenger INIT_FAIL: $err, recording the mic only")
            if (gate.isCurrent(gen)) startMicOnly(svc, callId, gen, initFailure = FailureReason.MessengerUnsupported)
            return
        }
        adopt(outcome)
        startWatchdog(gen)
    }

    private fun tryMessenger(svc: IRecorderService, callId: String): Outcome? {
        val upPair = ParcelFileDescriptor.createReliablePipe()
        val dnPair = ParcelFileDescriptor.createReliablePipe()
        val (upRead, upWrite) = upPair[0] to upPair[1]
        val (dnRead, dnWrite) = dnPair[0] to dnPair[1]
        val mask = try {
            svc.startVoipRecord(Strategy.Messenger.uplinkSource!!, sampleRate, upWrite, dnWrite)
        } catch (e: Exception) {
            runCatching { upRead.close() }
            runCatching { dnRead.close() }
            throw e
        } finally {
            runCatching { upWrite.close() }
            runCatching { dnWrite.close() }
        }
        if (mask and 0b10 == 0) {
            runCatching { upRead.close() }
            runCatching { dnRead.close() }
            if (mask == 0) checkNotBusy(svc)
            runCatching { svc.stop() }
            return null
        }
        val ext = currentExt()
        val dnMeter = AudioLevelMeter(sampleRate)
        val dnFile = storage.create(callId, "downlink", ext)
        if (mask and 0b01 == 0) {
            // Mic refused (another app holds it exclusively): keep the other side at least.
            L.w("Recorder", "messenger: mic unavailable, recording the other party only")
            runCatching { upRead.close() }
            uplinkMeter = dnMeter
            downlinkMeter = null
            pumpThreads += spawnPump(dnRead, dnFile, channels = 1, meter = dnMeter).also { it.start() }
            return Outcome.Single(dnFile, Strategy.Messenger)
        }
        val upMeter = AudioLevelMeter(sampleRate).also { uplinkMeter = it }
        downlinkMeter = dnMeter
        val upFile = storage.create(callId, "uplink", ext)
        pumpThreads += spawnPump(upRead, upFile, channels = 1, meter = upMeter).also { it.start() }
        pumpThreads += spawnPump(dnRead, dnFile, channels = 1, meter = dnMeter).also { it.start() }
        return Outcome.Dual(upFile, dnFile, Strategy.Messenger)
    }

    private fun openStrategy(
        svc: IRecorderService,
        callId: String,
        strategy: Strategy,
    ): OpenResult = try {
        val outcome = if (strategy.isDual) {
            tryDual(svc, callId, strategy)
        } else {
            trySingle(svc, callId, strategy)
        }
        when {
            outcome != null -> OpenResult.Success(outcome)
            else -> OpenResult.InitFailure(runCatching { svc.lastError }.getOrNull().orEmpty().ifEmpty { "init failed" })
        }
    } catch (_: DaemonBusyException) {
        // Daemon refused because it is still recording — not a capability fact.
        OpenResult.Transient("daemon busy", FailureReason.DaemonUnavailable, Recovery.StopDaemon)
    } catch (_: android.os.DeadObjectException) {
        OpenResult.Transient("daemon disconnected", FailureReason.DaemonUnavailable, Recovery.Rebind)
    } catch (e: android.os.RemoteException) {
        OpenResult.Transient("remote IPC: ${e.message}", FailureReason.DaemonUnavailable, null)
    } catch (e: SecurityException) {
        // Permanent: signing pin mismatch in daemon. Surface loud, do NOT cache.
        L.e("Recorder", "verifyCaller rejected — release signature mismatch?", e)
        OpenResult.Transient("signature mismatch — reinstall required", FailureReason.SignatureMismatch, null)
    }

    private class DaemonBusyException : Exception()

    /** Throws [DaemonBusyException] (or a RemoteException) when a 0 result was not a real init failure. */
    private fun checkNotBusy(svc: IRecorderService) {
        if (svc.state != DAEMON_IDLE) throw DaemonBusyException()
    }

    private fun tryDual(
        svc: IRecorderService,
        callId: String,
        strategy: Strategy,
    ): Outcome.Dual? {
        val upPair = ParcelFileDescriptor.createReliablePipe()
        val dnPair = ParcelFileDescriptor.createReliablePipe()
        val (upRead, upWrite) = upPair[0] to upPair[1]
        val (dnRead, dnWrite) = dnPair[0] to dnPair[1]

        val mask = try {
            svc.startDualRecord(strategy.uplinkSource!!, strategy.downlinkSource!!, sampleRate, upWrite, dnWrite)
        } catch (e: Exception) {
            // RemoteException (incl. DeadObject) and SecurityException must reach
            // openStrategy as Transient — swallowing them into 0 would read as
            // init failure and poison the capability cache.
            runCatching { upWrite.close() }
            runCatching { dnWrite.close() }
            runCatching { upRead.close() }
            runCatching { dnRead.close() }
            if (e is android.os.RemoteException || e is SecurityException) throw e
            0
        }
        runCatching { upWrite.close() }
        runCatching { dnWrite.close() }

        if (mask != 0b11) {
            runCatching { upRead.close() }
            runCatching { dnRead.close() }
            if (mask == 0) checkNotBusy(svc)
            runCatching { svc.stop() }
            return null
        }

        val upMeter = AudioLevelMeter(sampleRate).also { uplinkMeter = it }
        val dnMeter = AudioLevelMeter(sampleRate).also { downlinkMeter = it }
        val ext = currentExt()
        val upFile = storage.create(callId, "uplink", ext)
        val dnFile = storage.create(callId, "downlink", ext)
        pumpThreads += spawnPump(upRead, upFile, channels = 1, meter = upMeter).also { it.start() }
        pumpThreads += spawnPump(dnRead, dnFile, channels = 1, meter = dnMeter).also { it.start() }
        return Outcome.Dual(upFile, dnFile, strategy)
    }

    private fun trySingle(
        svc: IRecorderService,
        callId: String,
        strategy: Strategy,
    ): Outcome.Single? {
        val pair = ParcelFileDescriptor.createReliablePipe()
        val (read, write) = pair[0] to pair[1]
        val channelMask = if (strategy.stereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val ok = try {
            svc.startSingleRecord(strategy.singleSource!!, sampleRate, channelMask, write)
        } catch (e: Exception) {
            // See tryDual.
            runCatching { write.close() }
            runCatching { read.close() }
            if (e is android.os.RemoteException || e is SecurityException) throw e
            0
        }
        runCatching { write.close() }

        if (ok == 0) {
            runCatching { read.close() }
            checkNotBusy(svc)
            runCatching { svc.stop() }
            return null
        }

        val meter = AudioLevelMeter(sampleRate).also { uplinkMeter = it }
        downlinkMeter = null
        val tag = when (strategy) {
            Strategy.SingleVoiceCallStereo -> "voicecall_stereo"
            Strategy.SingleVoiceCallMono -> "voicecall_mono"
            Strategy.SingleMic -> "mic"
            else -> "single"
        }
        val file = storage.create(callId, tag, currentExt())
        val channels = if (strategy.stereo) 2 else 1
        pumpThreads += spawnPump(read, file, channels = channels, meter = meter).also { it.start() }
        return Outcome.Single(file, strategy)
    }

    private fun adopt(out: Outcome) {
        activeOutcome = out
        _levels.value = _levels.value.copy(
            uplinkRms = 0f,
            downlinkRms = 0f,
            hasDownlink = out is Outcome.Dual,
            totalFrames = 0L,
        )
        _state.value = RecordingState.Active(out, clock())
    }

    private enum class Recovery { Rebind, StopDaemon }

    private sealed interface OpenResult {
        data class Success(val outcome: Outcome) : OpenResult
        data class InitFailure(val reason: String) : OpenResult
        data class Transient(val reason: String, val kind: FailureReason, val recovery: Recovery?) : OpenResult
    }

    private sealed interface Verdict {
        /** [callPath]: the evidence came from the call side, not just a Dual's mic/uplink. */
        data class Audible(val callPath: Boolean) : Verdict
        data object Silent : Verdict
        data object UserStopped : Verdict
    }

    private suspend fun waitForSignalOrSilence(gen: Long): Verdict {
        val deadline = System.currentTimeMillis() + SILENCE_GRACE_MS
        while (System.currentTimeMillis() < deadline) {
            if (!gate.isCurrent(gen)) return Verdict.UserStopped
            val up = uplinkMeter
            val dn = downlinkMeter
            if (up == null) return Verdict.Silent // race; shouldn't happen
            _levels.value = _levels.value.copy(
                uplinkRms = up.lastRms,
                downlinkRms = dn?.lastRms ?: 0f,
                totalFrames = up.totalFrames,
            )
            val dnAudible = dn != null && dn.isAudible
            if (up.isAudible || dnAudible) {
                startWatchdog(gen)
                return Verdict.Audible(callPath = dn == null || dnAudible)
            }
            delay(LEVEL_TICK_MS)
        }
        startWatchdog(gen) // keep UI levels flowing; caller decides what to do
        return Verdict.Silent
    }

    /** Background loop that just keeps [levels] flowing while we record. */
    private fun startWatchdog(gen: Long) {
        watchdog?.cancel()
        watchdog = scope.launch {
            while (activeOutcome != null && gate.isCurrent(gen)) {
                val up = uplinkMeter ?: break
                val dn = downlinkMeter
                _levels.value = _levels.value.copy(
                    uplinkRms = up.lastRms,
                    downlinkRms = dn?.lastRms ?: 0f,
                    hasDownlink = dn != null,
                    totalFrames = up.totalFrames,
                )
                delay(LEVEL_TICK_MS)
            }
        }
    }

    /**
     * Stop the active recording, drain pumps, finalise file headers, and
     * return the annotated outcome. Safe to call at any time, including
     * before or while a [start] is still probing.
     *
     * Suspending: pump threads can take seconds to drain on EOF, so the join
     * runs on Dispatchers.IO.
     */
    suspend fun stop(): Outcome? = gate.stop(
        // Unblocks a probe that is mid-verification and makes the pumps hit EOF.
        interrupt = { withContext(Dispatchers.IO) { boundService()?.let { s -> runCatching { s.stop() } } } },
        finish = { finishSession() },
    )

    private suspend fun finishSession(): Outcome? {
        val raw = activeOutcome
        if (raw != null) {
            // A start that raced our interrupt may have opened a fresh AudioRecord.
            withContext(Dispatchers.IO) { boundService()?.let { s -> runCatching { s.stop() } } }
        }
        val up = uplinkMeter
        val dn = downlinkMeter
        withContext(Dispatchers.IO) { teardown() }
        val out = raw?.let { annotate(it, up, dn) }
        if (out is Outcome.Dual && sessionMutatesCache && up != null && dn != null &&
            up.totalFrames >= sampleRate.toLong() * MIN_VERDICT_MS / 1_000
        ) {
            runCatching {
                capabilities.update {
                    StrategyPolicy.commitDualEndOfCall(it, out.strategy, up.wasEverAudible, dn.wasEverAudible)
                }
            }.onFailure { L.w("Recorder", "end-of-call verdict not saved: ${it.message}") }
        }
        activeOutcome = null
        sessionMutatesCache = false
        pumpErrors.clear()
        watchdog?.cancel()
        watchdog = null
        _levels.value = Levels()
        _state.value = RecordingState.Idle
        return out
    }

    private fun annotate(out: Outcome, up: AudioLevelMeter?, dn: AudioLevelMeter?): Outcome = when (out) {
        is Outcome.Dual -> {
            val upSilent = up?.wasEverAudible == false
            val dnSilent = dn?.wasEverAudible == false
            val silentSide = when {
                upSilent && !dnSilent -> TrackSide.Uplink
                dnSilent && !upSilent -> TrackSide.Downlink
                else -> null
            }
            if (silentSide != null) {
                L.i("Recorder", "${silentSide.name} never rose above its floor (up=${up?.maxRms} dn=${dn?.maxRms}) — keeping both files")
            }
            val errors = buildMap {
                pumpErrors[out.uplink.path]?.let { put(TrackSide.Uplink, it) }
                pumpErrors[out.downlink.path]?.let { put(TrackSide.Downlink, it) }
            }
            out.copy(silentSide = silentSide, trackErrors = errors)
        }

        is Outcome.Single -> out.copy(trackError = pumpErrors[out.file.path])

        is Outcome.Failed -> out
    }

    private fun teardown() {
        // Pumps drain on EOF (UserService closed write end).
        // 5s gives encoder.close()'s muxer.stop() time to write the moov atom on slow storage
        pumpThreads.forEach { runCatching { it.join(5_000) } }
        pumpThreads.clear()
        uplinkMeter = null
        downlinkMeter = null
    }

    private fun recordPumpError(file: RecordingFile, kind: PumpError, t: Throwable) {
        L.e("Recorder", "pump ${file.tag}: $kind", t)
        pumpErrors.putIfAbsent(file.path, kind)
    }

    /**
     * Never lets an exception escape: an uncaught throw on this thread kills the
     * whole process mid-call and loses both tracks. If the encoder dies we keep
     * draining the pipe so the daemon never blocks on a full pipe, and the
     * other track carries on.
     */
    private fun spawnPump(
        pfd: ParcelFileDescriptor,
        file: RecordingFile,
        channels: Int,
        meter: AudioLevelMeter,
    ): Thread = Thread({
        var encoder: PcmEncoder? = null
        var input: FileInputStream? = null
        try {
            encoder = try {
                newEncoder(file).also { it.open(sampleRate, channels) }
            } catch (t: Throwable) {
                recordPumpError(file, PumpError.EncoderOpen, t)
                null
            }
            val stream = FileInputStream(pfd.fileDescriptor).also { input = it }
            val buf = ByteArray(8 * 1024)
            while (true) {
                val n = try {
                    stream.read(buf)
                } catch (t: Throwable) {
                    recordPumpError(file, PumpError.PipeRead, t)
                    break
                }
                if (n <= 0) break
                val enc = encoder
                if (enc != null) {
                    try {
                        enc.writePcm(buf, 0, n)
                    } catch (t: Throwable) {
                        recordPumpError(file, PumpError.EncoderWrite, t)
                        runCatching { enc.close() }
                        encoder = null
                    }
                }
                runCatching { meter.update(buf, 0, n) }
            }
        } catch (t: Throwable) {
            recordPumpError(file, PumpError.Unexpected, t)
        } finally {
            runCatching { encoder?.close() }
            runCatching { input?.close() }
            runCatching { pfd.close() }
        }
    }, "callrec-pump-${file.tag}").apply { isDaemon = true }

    companion object {
        /** UI tick + watchdog cadence. */
        private const val LEVEL_TICK_MS = 60L

        /**
         * Window we wait for SOME signal before declaring silence. Pixel
         * ringback fires within ~1 s, but Samsung One UI takes 3-5 s after
         * OFFHOOK before the modem actually opens the audio path.
         */
        private const val SILENCE_GRACE_MS = 5_000L

        /** Shorter calls are not long enough to judge a silent downlink. */
        private const val MIN_VERDICT_MS = 15_000L

        // Mirrors of the daemon's IRecorderService constants.
        private const val DAEMON_IDLE = 0
        private const val BYPASS_FAILED = 0
        private const val BYPASS_FULL = 2
    }
}

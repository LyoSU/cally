// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.telephony

import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.telephony.TelephonyManager
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import dev.lyo.callrec.App
import dev.lyo.callrec.contacts.CallLogResolver
import dev.lyo.callrec.contacts.ContactResolver
import dev.lyo.callrec.core.L
import dev.lyo.callrec.notify.CompletedRecordingNotification
import dev.lyo.callrec.notify.RecordingNotification
import dev.lyo.callrec.recorder.DaemonHealth
import dev.lyo.callrec.recorder.FailureReason
import dev.lyo.callrec.recorder.RecorderController
import dev.lyo.callrec.rules.RuleCheck
import dev.lyo.callrec.storage.BulkOps
import dev.lyo.callrec.storage.CallRecord
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Foreground service that owns one call's recording session end-to-end.
 *
 * State machine is driven entirely by the `action` of the `Intent` it
 * receives — *no* TelephonyCallback inside the service. That avoids the race
 * where `registerTelephonyCallback` synchronously fires an initial
 * IDLE event before the real OFFHOOK arrives, which used to make the service
 * wind itself down 20 ms after starting.
 *
 *   ACTION_CALL_START   → RINGING: pre-bind the daemon only.
 *                         OFFHOOK / unknown: kickoff() → wait for in-call
 *                         audio mode → RecorderController.start
 *   ACTION_CALL_END     → cancel a pending kickoff, stopRecording + stopSelf
 *   ACTION_MANUAL_START → kickoff() (user pressed Record in the app)
 *   ACTION_MANUAL_STOP  → stop, demote
 *
 * On `onTaskRemoved` (user swiped from Recents) we launch a transparent
 * dummy activity so the process is briefly foreground again and the FGS
 * does not get reaped.
 */
class CallMonitorService : LifecycleService() {

    private val container by lazy { (application as App).container }
    private var currentCallId: String? = null

    @Volatile private var callStartedAt: Long? = null

    @Volatile private var initialNumber: String? = null

    /** First CALL_START of this call (ring or dial); anchors the CallLog post-mortem. */
    @Volatile private var callFirstSeenAt: Long? = null
    private var manualMode: Boolean = false

    /** Messenger (VoIP) call: audio-policy capture instead of the modem ladder. */
    private var messengerMode: Boolean = false
    private var recordingStarted: Boolean = false
    private var kickoffJob: Job? = null
    private var lastStartId: Int = 0
    private var shizukuAttached = false
    private val callRouteLog by lazy { CallRouteLog(this) }

    override fun onCreate() {
        super.onCreate()
        L.i("Service", "onCreate")
        startForegroundCompat(
            RecordingNotification.build(this, RecorderController.Outcome.Failed("…", FailureReason.Starting)),
        )
        observeRecorderState()
        resumeAfterShizukuRestart()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        lastStartId = startId
        if (intent == null) {
            // START_STICKY respawn after the process was killed. Treating it
            // as a call start without a call would record the mic for nothing.
            if (!CellularCall.isActive(this)) {
                L.i("Service", "sticky restart with no active SIM call — stopping")
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            L.i("Service", "sticky restart during an active SIM call — resuming")
            handleCallStart(phoneState = null, number = null, startId = startId)
            return START_STICKY
        }
        val action = intent.action ?: ACTION_CALL_START
        L.i("Service", "onStartCommand action=$action")
        when (action) {
            ACTION_MANUAL_STOP, ACTION_CALL_END -> {
                kickoffJob?.cancel()
                kickoffJob = null
                // Must suspend on stopRecording BEFORE stopping — otherwise
                // the FGS dies while pump threads are still in encoder.close()
                // and AAC files end up 0 bytes (no MP4 moov atom written).
                // stopSelfResult: a CALL_START that arrived meanwhile (next
                // call) keeps the service alive.
                val reason = if (action == ACTION_MANUAL_STOP) "user" else "call_ended"
                lifecycleScope.launch {
                    stopRecordingAndAwait(reason)
                    stopSelfResult(startId)
                }
                return START_NOT_STICKY
            }

            ACTION_MANUAL_START -> {
                manualMode = true
                if (!recordingStarted) {
                    recordingStarted = true
                    kickoffJob = lifecycleScope.launch { kickoff(phoneState = null, startId = startId) }
                }
            }

            ACTION_CALL_START -> handleCallStart(
                phoneState = intent.getStringExtra(EXTRA_PHONE_STATE),
                number = intent.getStringExtra(EXTRA_NUMBER),
                startId = startId,
                messenger = intent.getBooleanExtra(EXTRA_MESSENGER, false),
            )
        }
        return START_STICKY
    }

    private fun handleCallStart(phoneState: String?, number: String?, startId: Int, messenger: Boolean = false) {
        manualMode = false
        if (!recordingStarted) messengerMode = messenger
        if (callFirstSeenAt == null) callFirstSeenAt = System.currentTimeMillis()
        // Empty on Android 9+ for non-default-dialer apps; CallLog post-mortem
        // covers that. Keep the first number we saw for this call.
        number?.takeIf { it.isNotBlank() }?.let { if (initialNumber == null) initialNumber = it }
        if (phoneState == TelephonyManager.EXTRA_STATE_RINGING) {
            // Not answered yet — probing now would hear silence. Warm up the
            // daemon so OFFHOOK starts instantly.
            L.i("Service", "RINGING — pre-binding daemon, recorder waits for OFFHOOK")
            attachShizuku()
            return
        }
        if (!recordingStarted) {
            recordingStarted = true
            kickoffJob = lifecycleScope.launch { kickoff(phoneState, startId) }
        }
    }

    /**
     * Shizuku dies whenever adbd restarts: plugging into a computer (USB mode
     * switch), `adb tcpip` / `adb usb`, or toggling debugging. The daemon dies
     * with it and the recording ends. If Shizuku comes back while the call is
     * still on, save what we have and carry on in a new recording.
     */
    private fun resumeAfterShizukuRestart() = lifecycleScope.launch {
        var lostMidCall = false
        container.shizuku.health.collect { h ->
            when {
                h.isFault && recordingStarted && !manualMode -> {
                    if (!lostMidCall) L.w("Service", "Shizuku lost mid-call ($h)")
                    lostMidCall = true
                }

                h is DaemonHealth.Bound && lostMidCall -> {
                    lostMidCall = false
                    val messenger = messengerMode
                    if (!callStillOn(messenger)) return@collect
                    L.i("Service", "Shizuku back mid-call — saving part one and recording again")
                    kickoffJob?.cancel()
                    stopRecordingAndAwait("shizuku_restarted")
                    handleCallStart(TelephonyManager.EXTRA_STATE_OFFHOOK, null, lastStartId, messenger)
                }
            }
        }
    }

    private fun callStillOn(messenger: Boolean): Boolean = if (messenger) {
        (getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager).mode ==
            android.media.AudioManager.MODE_IN_COMMUNICATION
    } else {
        CellularCall.isActive(this)
    }

    private fun attachShizuku() {
        val client = container.shizuku
        if (!shizukuAttached) {
            client.attach()
            shizukuAttached = true
        }
        client.refresh()
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    private fun observeRecorderState() = lifecycleScope.launch {
        container.recorder.state.collectLatest { rs ->
            val outcome = when (rs) {
                is RecorderController.RecordingState.Active -> rs.outcome

                is RecorderController.RecordingState.Probing ->
                    RecorderController.Outcome.Failed("probing:${rs.attempting.name}", FailureReason.Probing)

                is RecorderController.RecordingState.Failed ->
                    RecorderController.Outcome.Failed(rs.reason, rs.kind)

                RecorderController.RecordingState.Idle ->
                    RecorderController.Outcome.Failed("…", FailureReason.Starting)
            }
            startForegroundCompat(RecordingNotification.build(this@CallMonitorService, outcome))

            if (rs is RecorderController.RecordingState.Active) {
                persistOutcome(rs.outcome)
            }
        }
    }

    private suspend fun kickoff(phoneState: String?, startId: Int) {
        L.i("Service", "kickoff() begin state=$phoneState")
        var success = false
        try {
            val client = container.shizuku
            attachShizuku()
            // Wait for Bound state — subsumes bind + version match + permission OK in one signal.
            val svc = withTimeoutOrNull(12_000) {
                client.health.filterIsInstance<DaemonHealth.Bound>().first().service
            }
            if (svc == null) {
                L.e("Service", "kickoff: DaemonHealth.Bound not reached within 12s — bailing")
                stopSelfResult(startId)
                return
            }

            var callAudioLive = true
            if (!manualMode) {
                val am = getSystemService(android.content.Context.AUDIO_SERVICE)
                    as android.media.AudioManager
                if (isVoiceMode(am.mode)) {
                    L.i("Service", "kickoff: AudioManager.mode already live (${am.mode})")
                } else if (phoneState == TelephonyManager.EXTRA_STATE_OFFHOOK) {
                    // Answered/dialled: the path normally opens within a second
                    // or two. Some OEMs never report IN_CALL, so record anyway
                    // after the wait — but read-only for the capability cache.
                    val mode = withTimeoutOrNull(OFFHOOK_MODE_WAIT_MS) { awaitVoiceMode(am) }
                    if (mode == null) {
                        L.w("Service", "kickoff: OFFHOOK but mode=${am.mode} after ${OFFHOOK_MODE_WAIT_MS}ms — recording without cache updates")
                        callAudioLive = false
                    } else {
                        L.i("Service", "kickoff: AudioManager.mode=$mode (audio path live)")
                    }
                } else {
                    // Unknown phase (sticky restart): wait as long as it takes;
                    // CALL_END cancels this job.
                    val mode = awaitVoiceMode(am)
                    L.i("Service", "kickoff: AudioManager.mode=$mode (audio path live)")
                }
            }

            L.i("Service", "kickoff: starting recorder")
            if (!manualMode) callRouteLog.start()
            val callId = container.storage.newCallId()
            currentCallId = callId
            container.recorder.start(
                callId,
                voiceMemo = manualMode,
                callAudioLive = callAudioLive,
                messenger = messengerMode && !manualMode,
            )
            success = true
        } finally {
            if (!success) {
                L.w("Service", "kickoff did not start the recorder; resetting recordingStarted")
                recordingStarted = false
            }
        }
    }

    private fun isVoiceMode(mode: Int): Boolean = mode == android.media.AudioManager.MODE_IN_CALL ||
        mode == android.media.AudioManager.MODE_IN_COMMUNICATION

    private suspend fun persistOutcome(outcome: RecorderController.Outcome) {
        val id = currentCallId ?: return
        val (mode, up, dn) = when (outcome) {
            is RecorderController.Outcome.Dual -> Triple(outcome.strategy.name, outcome.uplink.path, outcome.downlink.path)

            is RecorderController.Outcome.Single -> {
                // Tag voice-memo sessions with a sentinel mode so the UI can
                // render them as dictations rather than "missing-contact"
                // calls. The strategy is always SingleMic for these — no
                // information is lost by replacing the name.
                val tag = if (manualMode) MODE_VOICE_MEMO else outcome.strategy.name
                Triple(tag, outcome.file.path, null)
            }

            is RecorderController.Outcome.Failed -> return
        }
        val started = callStartedAt ?: System.currentTimeMillis().also { callStartedAt = it }
        val number = initialNumber?.takeIf { it.isNotBlank() }
        val name = number?.let { ContactResolver.resolveName(this, it) }
        container.db.calls().upsert(
            CallRecord(
                callId = id,
                startedAt = started,
                endedAt = null,
                contactNumber = number,
                contactName = name,
                mode = mode,
                uplinkPath = up,
                downlinkPath = dn,
            ),
        )
    }

    /**
     * Suspend until the recorder is fully stopped — pump threads joined,
     * AAC muxer finalised, MP4 moov atom written, files closed. Callers
     * MUST await this before calling stopSelf(): if the FGS dies while
     * encoders are mid-close, MediaMuxer never writes the trailer and the
     * resulting .m4a is 0 bytes (or a 0-second file that opens with ENOENT
     * because openOrCreate happened but writeSampleData never did).
     *
     * [recorder.stop] internally moves the blocking pump-join onto
     * Dispatchers.IO, so suspending here does not block the main thread.
     */
    private suspend fun stopRecordingAndAwait(reason: String) {
        L.i("Service", "stopRecording reason=$reason")
        callRouteLog.stop()
        val id = currentCallId
        val startedAt = callStartedAt
        val firstSeenAt = callFirstSeenAt
        // Snapshot manual-mode before any sibling intent can flip it. The
        // post-stop bookkeeping below depends on knowing whether this was a
        // voice-memo session (skip CallLog lookup, persist as "VoiceMemo").
        val wasVoiceMemo = manualMode
        val wasMessenger = messengerMode
        messengerMode = false
        currentCallId = null
        callStartedAt = null
        callFirstSeenAt = null
        initialNumber = null
        recordingStarted = false
        val appCtx = applicationContext // capture before scope hop
        // Block #1 — must finish on lifecycleScope to keep FGS alive while
        // the encoder finalises. After this returns, files are on disk.
        val outcome = container.recorder.stop()
        if (id == null || outcome == null || outcome is RecorderController.Outcome.Failed) {
            return
        }
        // Block #2 — bookkeeping + user-visible notification. Move to
        // appScope so a `stopSelf()` from a sibling onStartCommand doesn't
        // cancel our continuation halfway through the suspend chain
        // (persistOutcomeFinal → markEnded → byId → show). lifecycleScope
        // cancels with the service; appScope outlives it.
        container.appScope.launch {
            persistOutcomeFinal(id, outcome, wasVoiceMemo)
            container.db.calls().markEnded(id, System.currentTimeMillis())
            // Post-mortem: only the system-committed CallLog row carries
            // the dialed number for outgoing calls (and for incoming on
            // Android 9+ where EXTRA_INCOMING_NUMBER is redacted).
            //
            // Skip entirely for voice-memo sessions: there's no call to
            // attribute, and the CallLog lookup would silently
            // mis-tag an unrelated recent call onto a dictation.
            val anchor = firstSeenAt ?: startedAt
            // Messenger calls aren't in the system call log; a lookup would
            // attach the number of some unrelated SIM call.
            if (!wasVoiceMemo && !wasMessenger && anchor != null) {
                runCatching {
                    val existing = container.db.calls().byId(id)
                    if (existing?.contactNumber.isNullOrBlank()) {
                        // Some OEMs commit the CallLog row a few seconds after IDLE.
                        var num: String? = null
                        for (wait in POST_MORTEM_DELAYS_MS) {
                            if (wait > 0) delay(wait)
                            num = CallLogResolver.numberNearest(appCtx, anchor)
                            if (!num.isNullOrBlank()) break
                        }
                        if (!num.isNullOrBlank()) {
                            val name = ContactResolver.resolveName(appCtx, num)
                            container.db.calls().updateContact(id, num, name)
                            // INFO ships in release — keep the number/name out, log
                            // only that resolution succeeded. Full detail at DEBUG.
                            L.i("Service", "post-mortem contact resolved: ${if (name != null) "with name" else "number-only"}")
                            L.d("Service", "  num=$num name=${name ?: "<no name>"}")
                        } else {
                            L.d("Service", "post-mortem CallLog returned no row")
                        }
                    }
                }.onFailure { L.w("Service", "post-mortem contact lookup failed: ${it.message}") }
            }
            if (!wasVoiceMemo) {
                val rec = runCatching { container.db.calls().byId(id) }.getOrNull()
                val num = rec?.contactNumber
                val minSec = container.settings.minCallSec.first()
                val tooShort = rec != null && minSec > 0 && rec.endedAt != null &&
                    rec.endedAt - rec.startedAt < minSec * 1000L
                // Record rules for calls whose number only the call log knew
                // (outgoing). Incoming ones were already filtered before start.
                val ruled = rec != null && !wasMessenger && !num.isNullOrBlank() &&
                    !RuleCheck.allowed(appCtx, container.settings, num)
                if (rec != null && (tooShort || ruled)) {
                    BulkOps.deleteFiles(appCtx, listOf(rec))
                    container.db.calls().delete(id)
                    L.i("Service", "recording dropped: ${if (tooShort) "shorter than ${minSec}s" else "record rule"}")
                    return@launch
                }
            }
            // Surface the saved-recording notification so the user notices
            // a recording happened even when their phone was face-down or
            // they were speaking via headset and never glanced at the FGS
            // notification. Tap → playback for that callId.
            runCatching {
                val saved = container.db.calls().byId(id)
                if (saved == null) {
                    L.w("Service", "completed-notif: byId($id) returned null")
                } else {
                    CompletedRecordingNotification.show(appCtx, saved)
                }
            }.onFailure { L.w("Service", "completed-notif failed: ${it.message}") }
        }
    }

    /**
     * Re-write mode/uplinkPath/downlinkPath after the recorder has settled
     * on its final outcome. Different from [persistOutcome] which fires on
     * the Active transition with the *initial* outcome — a mid-call
     * strategy switch may have replaced it by the time we stop.
     */
    private suspend fun persistOutcomeFinal(
        id: String,
        outcome: RecorderController.Outcome,
        voiceMemo: Boolean,
    ) {
        val (mode, up, dn) = when (outcome) {
            is RecorderController.Outcome.Dual ->
                Triple(outcome.strategy.name, outcome.uplink.path, outcome.downlink.path)

            is RecorderController.Outcome.Single -> {
                val tag = if (voiceMemo) MODE_VOICE_MEMO else outcome.strategy.name
                Triple(tag, outcome.file.path, null)
            }

            is RecorderController.Outcome.Failed -> return
        }
        runCatching {
            container.db.calls().updateOutcome(id, mode, up, dn)
        }.onFailure { L.w("Service", "persistOutcomeFinal failed: ${it.message}") }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // When the user swipes the app from Recents, briefly launch a
        // transparent activity so the OS keeps the process in a foreground
        // state long enough for the FGS to avoid being culled.
        // Safe even if recording is not active — DummyActivity finishes
        // immediately.
        try {
            val intent = Intent(this, dev.lyo.callrec.ui.DummyActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (e: Exception) {
            L.e("Service", "onTaskRemoved DummyActivity start failed: ${e.message}")
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        // lifecycleScope is already cancelled by the time onDestroy runs.
        // Use appScope so the encoder finalisation actually completes — it
        // outlives the service. Not awaited (we don't have a coroutine
        // context here), so the process must stay alive a few seconds longer
        // than the service. In practice the FGS only goes through onDestroy
        // after our own stopSelf() — by which point recording.stop() has
        // already finished synchronously inside the lifecycleScope path
        // above. This launch is the safety net for OEM-killed services.
        container.appScope.launch { stopRecordingAndAwait("destroy") }
        if (shizukuAttached) container.shizuku.detach()
        shizukuAttached = false
        container.shizuku.unbind(remove = false)
        super.onDestroy()
    }

    private fun startForegroundCompat(notif: android.app.Notification) {
        // foregroundServiceType=specialUse on Android 14+: bypasses the
        // microphone-FGS-from-background restriction entirely. The actual
        // microphone access happens in the Shizuku UserService process
        // (UID shell), not our app, so we don't need type=microphone.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    RecordingNotification.ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(RecordingNotification.ID, notif)
            }
        } catch (e: SecurityException) {
            L.e("Service", "startForeground denied: ${e.message}")
            stopSelf()
        }
    }

    /**
     * Suspend until [am] reports MODE_IN_CALL or MODE_IN_COMMUNICATION via
     * `OnModeChangedListener` (API 30+). Replaces a 150 ms polling loop:
     * the listener fires once when the modem actually opens the audio path,
     * and we resume immediately. Zero wakeups while waiting.
     *
     * Uses the main looper's executor (via ContextCompat.getMainExecutor)
     * instead of a fresh single-thread pool — the listener body is trivial
     * (one comparison + one resume) and pinning to main avoids leaking a
     * worker thread on every call. Earlier code created a new Executor and
     * only shutdown'd on cancellation, leaking one thread per recorded call.
     */
    private suspend fun awaitVoiceMode(am: android.media.AudioManager): Int = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val executor = androidx.core.content.ContextCompat.getMainExecutor(this)
        lateinit var listener: android.media.AudioManager.OnModeChangedListener
        listener = android.media.AudioManager.OnModeChangedListener { mode ->
            if (mode == android.media.AudioManager.MODE_IN_CALL ||
                mode == android.media.AudioManager.MODE_IN_COMMUNICATION
            ) {
                runCatching { am.removeOnModeChangedListener(listener) }
                if (cont.isActive) cont.resumeWith(Result.success(mode))
            }
        }
        am.addOnModeChangedListener(executor, listener)
        cont.invokeOnCancellation {
            runCatching { am.removeOnModeChangedListener(listener) }
        }
        // Re-check after registering — modem may have transitioned
        // between our first read and listener registration.
        val now = am.mode
        if (now == android.media.AudioManager.MODE_IN_CALL ||
            now == android.media.AudioManager.MODE_IN_COMMUNICATION
        ) {
            runCatching { am.removeOnModeChangedListener(listener) }
            if (cont.isActive) cont.resumeWith(Result.success(now))
        }
    }

    companion object {
        const val ACTION_MANUAL_START = "dev.lyo.callrec.action.MANUAL_START"
        const val ACTION_MANUAL_STOP = "dev.lyo.callrec.action.MANUAL_STOP"
        const val ACTION_CALL_START = "dev.lyo.callrec.action.CALL_START"
        const val ACTION_CALL_END = "dev.lyo.callrec.action.CALL_END"

        const val EXTRA_PHONE_STATE = "phone_state"
        const val EXTRA_NUMBER = "number"
        const val EXTRA_MESSENGER = "messenger"

        /** Wait after OFFHOOK for MODE_IN_CALL before recording with a read-only cache. */
        private const val OFFHOOK_MODE_WAIT_MS = 10_000L

        /** CallLog attempts at ~0 s, ~2 s, ~5 s after the call ended. */
        private val POST_MORTEM_DELAYS_MS = longArrayOf(0L, 2_000L, 3_000L)

        /** Sentinel `mode` value persisted for voice-memo (manual) sessions. */
        const val MODE_VOICE_MEMO = "VoiceMemo"
    }
}

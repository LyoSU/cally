// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.telephony

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import dev.lyo.callrec.App
import dev.lyo.callrec.R
import dev.lyo.callrec.core.L
import dev.lyo.callrec.notify.NotificationChannels
import dev.lyo.callrec.rules.RuleCheck
import dev.lyo.callrec.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Manifest-registered trigger for auto-record.
 *
 * Captures the state from the system broadcast extras and passes it
 * explicitly into [CallMonitorService] via intent action + extras. The
 * service does NOT subscribe to a TelephonyCallback (we'd lose the race
 * against the initial-IDLE callback the platform fires synchronously on
 * register), it just trusts whatever this receiver dispatched.
 *
 * Not every PHONE_STATE broadcast is a SIM call — Telecom sends them for
 * self-managed VoIP calls too — so the start path is gated on [CellularCall].
 *
 * Before each `startForegroundService(type=microphone)` we briefly add an
 * invisible overlay window so the OS promotes the process to a foreground
 * state — that's how we bypass the Android 14+ FGS-from-background
 * restriction. Requires SYSTEM_ALERT_WINDOW.
 */
class CallStateReceiver : BroadcastReceiver() {

    companion object {
        // Android sends each state twice, with and without the number. Once
        // a rule skips a call, the numberless copy must not start it either.
        @Volatile private var skippedCall = false
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        // INFO logs ship in release; never put the number on this line. Anyone
        // with READ_LOGS (root, dev tools, bugreport) can scrape them otherwise.
        L.i("Receiver", "PHONE_STATE → $state${if (number.isNullOrBlank()) "" else " (number present)"}")
        if (!number.isNullOrBlank()) L.d("Receiver", "  number=$number")
        when (state) {
            TelephonyManager.EXTRA_STATE_OFFHOOK,
            TelephonyManager.EXTRA_STATE_RINGING,
            -> {
                // RINGING only pre-binds the daemon inside the service; the
                // recorder starts on OFFHOOK (see CallMonitorService).
                //
                // Battery: don't pay the overlay-promote + Shizuku-bind cost
                // when auto-record is OFF. The user's only path to record is
                // then the manual mic button → that route already starts the
                // service explicitly, no PHONE_STATE wakeup needed.
                //
                // Use container.appScope so we don't leak a fresh
                // CoroutineScope per broadcast — the previous local
                // `CoroutineScope(Dispatchers.IO)` was never cancelled.
                val pending = goAsync()
                val container = (ctx.applicationContext as App).container
                container.appScope.launch {
                    val auto = runCatching { container.settings.autoRecord.first() }
                        .getOrDefault(true)
                    try {
                        if (!auto) {
                            L.d("Receiver", "auto-record OFF — skip FGS for $state")
                            return@launch
                        }
                        // Telecom broadcasts PHONE_STATE for self-managed
                        // VoIP calls as well, so Discord/WhatsApp/Telegram
                        // land here. See [CellularCall] for why recording
                        // them poisons the capability cache rather than just
                        // producing a junk file.
                        val messenger = !CellularCall.isActive(ctx)
                        if (messenger) {
                            val wanted = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                                runCatching { container.settings.recordMessengers.first() }.getOrDefault(false)
                            if (!wanted) {
                                L.i("Receiver", "$state with no SIM call — messenger call, recording off")
                                return@launch
                            }
                            L.i("Receiver", "$state with no SIM call — recording as messenger call")
                        }
                        // Record rules. Incoming calls carry the number here;
                        // outgoing ones don't, and CallMonitorService checks
                        // those once the call log has the number.
                        if (!messenger && skippedCall) {
                            L.i("Receiver", "$state — call already skipped by a record rule")
                            return@launch
                        }
                        if (!messenger && !number.isNullOrBlank() &&
                            !RuleCheck.allowed(ctx, container.settings, number)
                        ) {
                            skippedCall = true
                            L.i("Receiver", "$state — not recorded: record rule")
                            return@launch
                        }
                        // Pre-promote the process to a foreground UI state
                        // via the overlay trick — without it, Android 14+
                        // rejects FGS_TYPE start from a manifest receiver.
                        // Cheap (1×1 px, transparent, removed after ~3 s).
                        if (!OverlayTrick.canShow(ctx)) {
                            L.w("Receiver", "overlay permission missing — FGS will likely be denied")
                            // Surface to user via the existing status notification channel.
                            val nm = ctx.getSystemService<android.app.NotificationManager>()
                            nm?.let {
                                val tap = android.app.PendingIntent.getActivity(
                                    ctx,
                                    0,
                                    Intent(ctx, MainActivity::class.java).addFlags(
                                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                                    ),
                                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                                        android.app.PendingIntent.FLAG_IMMUTABLE,
                                )
                                val notif = androidx.core.app.NotificationCompat
                                    .Builder(ctx, NotificationChannels.ID_STATUS)
                                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                                    .setContentTitle(ctx.getString(R.string.overlay_perm_missing_title))
                                    .setContentText(ctx.getString(R.string.overlay_perm_missing_body))
                                    .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
                                    .setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE)
                                    .setContentIntent(tap)
                                    .setAutoCancel(true)
                                    .build()
                                runCatching { it.notify(0xCA13, notif) }
                            }
                            return@launch // skip startForegroundService
                        }
                        // Suspends until the overlay is attached on the main thread.
                        if (!OverlayTrick.briefly(ctx)) {
                            L.w("Receiver", "overlay not attached — FGS start may be denied")
                        }
                        val svc = Intent(ctx, CallMonitorService::class.java).apply {
                            action = CallMonitorService.ACTION_CALL_START
                            putExtra(CallMonitorService.EXTRA_PHONE_STATE, state)
                            if (number != null) putExtra(CallMonitorService.EXTRA_NUMBER, number)
                            putExtra(CallMonitorService.EXTRA_MESSENGER, messenger)
                        }
                        runCatching { ContextCompat.startForegroundService(ctx, svc) }
                            .onFailure { L.e("Receiver", "startForegroundService failed: ${it.message}") }
                    } finally {
                        // Release the goAsync hold whether we started FGS or
                        // skipped — without finish() the system thinks the
                        // receiver is still working and delays the next one.
                        pending.finish()
                    }
                }
            }

            TelephonyManager.EXTRA_STATE_IDLE -> {
                skippedCall = false
                // IDLE → tell the service to wind down. Idempotent: if the
                // service was never started (auto-record OFF), this is a
                // cheap no-op intent dispatch.
                //
                // Deliberately NOT gated on CellularCall like the start path.
                // The two directions fail in opposite ways: a missed start
                // costs one recording, a missed stop leaves the recorder
                // running forever. So if telephony state ever lagged behind
                // the IDLE broadcast, gating here would be the far more
                // expensive mistake — we always wind down and accept that a
                // VoIP call ending mid-SIM-call can cut a recording short.
                val svc = Intent(ctx, CallMonitorService::class.java).apply {
                    action = CallMonitorService.ACTION_CALL_END
                }
                runCatching { ctx.startService(svc) }
                    .onFailure { L.d("Receiver", "startService(end) noop: ${it.message}") }
            }
        }
    }
}

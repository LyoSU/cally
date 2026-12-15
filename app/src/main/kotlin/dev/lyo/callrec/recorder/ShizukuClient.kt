// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.recorder

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import dev.lyo.callrec.BuildConfig
import dev.lyo.callrec.aidl.IRecorderService
import dev.lyo.callrec.core.L
import dev.lyo.callrec.userservice.RecorderService
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

class ShizukuClient(private val ctx: Context) {

    private val _health = MutableStateFlow<DaemonHealth>(DaemonHealth.NotRunning)
    val health: StateFlow<DaemonHealth> = _health

    /** Backward-compat accessor used by existing callers (CallMonitorService, RecorderController). */
    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    val service: StateFlow<IRecorderService?> =
        _health.map { (it as? DaemonHealth.Bound)?.service }
            .stateIn(GlobalScope, SharingStarted.Eagerly, null)

    private val args: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(ctx.packageName, RecorderService::class.java.name),
        )
            .daemon(true)
            .processNameSuffix("recorder")
            .debuggable(BuildConfig.DEBUG)
            .version(USER_SERVICE_VERSION)
            .tag("callrec-recorder")
    }

    @Volatile private var staleRebindAttempted = false

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val svc = IRecorderService.Stub.asInterface(binder)
            val daemonVersion = runCatching { svc.version }.getOrDefault(-1)
            L.i("Shizuku", "onServiceConnected daemon v=$daemonVersion (we want $USER_SERVICE_VERSION)")
            if (daemonVersion != USER_SERVICE_VERSION) {
                L.w("Shizuku", "Daemon stale — unbinding with remove=true")
                runCatching { Shizuku.unbindUserService(args, this, true) }
                _health.value = DaemonHealth.Stale
                // remove=true kills the old daemon; one fresh bind spawns the
                // current version. Only once, so a daemon that keeps reporting
                // the wrong version cannot loop us.
                if (!staleRebindAttempted) {
                    staleRebindAttempted = true
                    L.i("Shizuku", "re-binding once after stale unbind")
                    runCatching { Shizuku.bindUserService(args, this) }
                        .onFailure { L.e("Shizuku", "re-bind after stale threw", it) }
                }
                return
            }
            staleRebindAttempted = false
            _health.value = DaemonHealth.Bound(svc)
        }
        override fun onServiceDisconnected(name: ComponentName) {
            L.w("Shizuku", "onServiceDisconnected")
            // Leave Bound so callers stop handing out a dead binder; the next
            // recompute()/refresh() re-binds.
            if (_health.value is DaemonHealth.Bound) _health.value = unboundState()
        }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, result ->
        recompute()
        if (result == PackageManager.PERMISSION_GRANTED) {
            permissionContinuation?.resume(true)
        } else {
            permissionContinuation?.resume(false)
        }
        permissionContinuation = null
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { recompute() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { recompute() }

    @Volatile private var permissionContinuation: kotlin.coroutines.Continuation<Boolean>? = null

    fun attach() {
        Shizuku.addRequestPermissionResultListener(permissionListener)
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        recompute()
    }

    fun detach() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
    }

    /** Re-derive [health] from current Shizuku/binding state. Idempotent; safe to call often. */
    fun recompute() {
        var current = _health.value
        if (current is DaemonHealth.Bound) {
            if (Shizuku.pingBinder() && current.service.asBinder().isBinderAlive) return
            // Binder died without onServiceDisconnected (Shizuku server death,
            // daemon killed) — drop the stale Bound and fall through to re-derive.
            L.w("Shizuku", "Bound binder is dead — leaving Bound")
            if (!_health.compareAndSet(current, DaemonHealth.Idle)) return
            current = DaemonHealth.Idle
        }

        val s = when {
            // Distinguish "Shizuku app not installed" from "installed but not
            // running" — the notification + onboarding card render different
            // copy and CTA for each. pingBinder() returns false in both
            // cases, so we probe PackageManager to disambiguate.
            !Shizuku.pingBinder() -> if (isShizukuInstalled()) DaemonHealth.NotRunning else DaemonHealth.NotInstalled

            @Suppress("DEPRECATION")
            Shizuku.isPreV11()
            -> DaemonHealth.NotRunning

            else -> when (permissionGranted()) {
                // Not attached yet: no answer, so keep the current state.
                // The binder-received listener recomputes after the attach.
                null -> current

                false -> DaemonHealth.NoPermission

                true -> {
                    runCatching { Shizuku.bindUserService(args, conn) }
                        .onFailure { L.e("Shizuku", "bindUserService threw", it) }
                    current // keep current until onServiceConnected fires
                }
            }
        }
        // recompute() runs on the main thread, Binder threads and the
        // warm-up coroutine at once. Write only if nobody changed the state
        // while we were asking Shizuku; otherwise our answer is older than
        // theirs (typically a fresh Bound from onServiceConnected).
        if (s != current && _health.compareAndSet(current, s)) {
            L.i("Shizuku", "health $current → $s")
        }
    }

    /** Verify a currently-Bound daemon still answers AIDL. Call from RESUMED lifecycle. */
    suspend fun verifyHealth() {
        val bound = _health.value as? DaemonHealth.Bound ?: return
        val ok = withContext(Dispatchers.IO) {
            runCatching { bound.service.version == USER_SERVICE_VERSION }.getOrDefault(false)
        }
        if (!ok) {
            L.w("Shizuku", "verifyHealth ping failed — marking Unhealthy")
            _health.value = DaemonHealth.Unhealthy("ping failed")
        }
    }

    suspend fun requestPermission(): Boolean = suspendCancellableCoroutine { cont ->
        when (permissionGranted()) {
            true -> {
                cont.resume(true)
                return@suspendCancellableCoroutine
            }

            // Not attached yet: asking now would throw too. The binder
            // listener recomputes once attached and the user can tap again.
            null -> {
                cont.resume(false)
                return@suspendCancellableCoroutine
            }

            false -> Unit
        }
        permissionContinuation = cont
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }.onFailure {
            L.w("Shizuku", "requestPermission threw: ${it.message}")
            permissionContinuation = null
            cont.resume(false)
            return@suspendCancellableCoroutine
        }
        cont.invokeOnCancellation { permissionContinuation = null }
    }

    fun bind() = recompute()

    /**
     * Drop our own [conn] binding. Called at the end of every call from
     * `CallMonitorService.onDestroy`, so the state left behind here is what
     * the user stares at between calls — it must not describe a fault that
     * isn't there.
     *
     * Voluntarily unbinding says nothing about Shizuku: `daemon(true)` keeps
     * the privileged process running and our permission grant is untouched.
     * So re-derive the real state the same way [recompute] does, and land on
     * [DaemonHealth.Idle] when the answer is "nothing is wrong".
     */
    fun unbind(remove: Boolean = false) {
        runCatching { Shizuku.unbindUserService(args, conn, remove) }
        _health.value = unboundState()
    }

    /**
     * Drop the current (presumed dead) binding and wait for a fresh one.
     * Used by the recorder after a DeadObjectException mid-ladder.
     */
    suspend fun rebind(timeoutMs: Long = 8_000): IRecorderService? {
        val bound = _health.value as? DaemonHealth.Bound
        if (bound != null && bound.service.asBinder().isBinderAlive) return bound.service
        _health.value = unboundState()
        recompute()
        return withTimeoutOrNull(timeoutMs) {
            _health.filterIsInstance<DaemonHealth.Bound>().first().service
        }
    }

    private fun unboundState(): DaemonHealth = when {
        !Shizuku.pingBinder() ->
            if (isShizukuInstalled()) DaemonHealth.NotRunning else DaemonHealth.NotInstalled

        else -> when (permissionGranted()) {
            false -> DaemonHealth.NoPermission
            null, true -> DaemonHealth.Idle
        }
    }

    /**
     * `null` while our client isn't attached to the Shizuku server yet.
     * The binder arrives on a Binder thread and `attachApplication` runs
     * there too, so at cold start the main thread can see a live binder
     * before the attach finishes. Shizuku Next then throws "Not an attached
     * client" from `checkSelfPermission()`; [binderReceivedListener] fires
     * after the attach and recomputes.
     */
    private fun permissionGranted(): Boolean? = try {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: IllegalStateException) {
        L.w("Shizuku", "checkSelfPermission before attach: ${e.message}")
        null
    }

    fun refresh() = recompute()

    /**
     * Cheap PackageManager probe used by [recompute] to tell `NotInstalled`
     * apart from `NotRunning`. The manifest declares `<queries>` for the
     * canonical `moe.shizuku.privileged.api` package — without it,
     * Android 11+ would return NameNotFoundException even on installed
     * devices.
     */
    private fun isShizukuInstalled(): Boolean = runCatching {
        ctx.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
    }.isSuccess

    companion object {
        private const val REQUEST_CODE = 0xCA11

        // One source of truth: the version the daemon reports. A hand-copied
        // number here once drifted and made every daemon look stale.
        const val USER_SERVICE_VERSION = dev.lyo.callrec.userservice.BuildConfig.VERSION_CODE_USERSERVICE
    }
}

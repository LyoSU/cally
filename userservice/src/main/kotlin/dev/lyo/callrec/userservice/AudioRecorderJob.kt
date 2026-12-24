// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.userservice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * One AudioRecord pump per stream. Two notable patterns:
 *
 *   1. **AudioRecord ctor on the main Looper, not the Binder thread.**
 *      AudioFlinger's AppOps RECORD_AUDIO check walks a thread-local that's
 *      blank in our shell-spawned `app_process`. Constructing on the
 *      main Looper threads it through ActivityThread's well-known message
 *      pump, which has the right plumbing for the permission check to
 *      resolve through the supplied [Context]. Without this, ctor returns
 *      STATE_UNINITIALIZED for every source.
 *
 *   2. **The `Context` is a [WrappedShellContext]**, not the raw system
 *      Context. That wrapper makes AppOps see our app's package + UID 2000,
 *      not <unknown>.
 *
 * If the AudioRecord dies mid-call (the platform may close it when the call
 * moves to a headset), the pump reopens it and fills the gap with silence, so
 * both tracks stay aligned. See [TrackContinuity].
 */
internal class AudioRecorderJob(
    private val tag: String,
    private val source: Int,
    private val sampleRate: Int,
    private val channelMask: Int,
    private val outFd: ParcelFileDescriptor,
    private val context: Context,
    /** Builds the AudioRecord itself (e.g. an audio-policy sink); runs on the main Looper. */
    private val factory: (() -> AudioRecord)? = null,
) {
    private val running = AtomicBoolean(false)
    private val lastError = AtomicReference<String?>(null)
    private val stopSignal = CountDownLatch(1)
    private val channels = if (channelMask == AudioFormat.CHANNEL_IN_STEREO) 2 else 1

    /** Guards [record] swaps between the pump (reopen) and [stop]. */
    private val recordLock = Any()
    private var record: AudioRecord? = null
    private var thread: Thread? = null

    val errorMessage: String? get() = lastError.get()

    fun init(): Boolean {
        val rec = open() ?: return false
        record = rec
        return true
    }

    /** A new initialised AudioRecord, or null with [lastError] set. */
    private fun open(): AudioRecord? {
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelMask, encoding)
        if (minBuf <= 0) {
            lastError.set("getMinBufferSize=$minBuf for source=$source sr=$sampleRate ch=$channelMask")
            return null
        }
        val targetBuf = (sampleRate * channels * 2) / 4 // ~250ms
        val bufSize = maxOf(minBuf * 2, targetBuf)

        val rec = constructOnMainLooper {
            if (factory == null) {
                tryCtor(source, sampleRate, channelMask, encoding, bufSize)
            } else {
                runCatching(factory).onFailure {
                    lastError.set(it.message ?: it.javaClass.simpleName)
                    Log.w(TAG, "$tag factory threw", it)
                }.getOrNull()
            }
        } ?: return null
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            val msg = "AudioRecord state=${rec.state} (not INITIALIZED) source=$source"
            Log.w(TAG, msg)
            lastError.set(msg)
            rec.release()
            return null
        }
        logRouting(rec)
        Log.i(TAG, "$tag AudioRecord OK session=${rec.audioSessionId} src=$source sr=$sampleRate ch=$channelMask buf=$bufSize")
        return rec
    }

    /**
     * Logs what the platform actually gives this track, now and on every
     * change. `hwSrc` differing from `src` means the track shares another
     * client's input and may carry that client's audio.
     */
    private fun logRouting(rec: AudioRecord) {
        var last: String? = null
        val callback = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                for (c in configs) {
                    val line = "device=${c.audioDevice?.type} src=${c.clientAudioSource} hwSrc=${c.audioSource} silenced=${c.isClientSilenced}"
                    if (line != last) Log.i(TAG, "$tag route: $line")
                    last = line
                }
            }
        }
        // Diagnostics only: never let it get in the way of recording.
        runCatching {
            rec.registerAudioRecordingCallback(Handler(Looper.getMainLooper())::post, callback)
        }.onFailure { Log.w(TAG, "$tag route logging unavailable: ${it.message}") }
    }

    /**
     * Synchronously construct an AudioRecord on the main Looper of this
     * process. Blocking the Binder thread for ~10–80 ms is acceptable.
     * The alternative (constructing inline) silently fails AppOps on shell UID.
     *
     * Uses [Context] only to anchor the operation to this process's main
     * thread context — Context is not a parameter of AudioRecord ctor, but
     * the static lookup that AppOps performs reads thread-local hooks set up
     * by ActivityThread when running on the main Looper.
     */
    private fun constructOnMainLooper(build: () -> AudioRecord?): AudioRecord? {
        val mainLooper = Looper.getMainLooper()
        val onMain = mainLooper.thread === Thread.currentThread()
        if (onMain) return build()

        val result = AtomicReference<AudioRecord?>(null)
        val err = AtomicReference<Throwable?>(null)
        val abandoned = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        Handler(mainLooper).post {
            try {
                result.set(build())
                if (abandoned.get()) result.getAndSet(null)?.release()
            } catch (t: Throwable) {
                err.set(t)
            } finally {
                latch.countDown()
            }
        }
        val ok = latch.await(2, TimeUnit.SECONDS)
        if (!ok) {
            // A late AudioRecord nobody owns would keep holding the input.
            abandoned.set(true)
            result.getAndSet(null)?.release()
            lastError.set("AudioRecord ctor on main Looper timed out (2s)")
            return null
        }
        err.get()?.let {
            lastError.set("ctor threw: ${it.javaClass.simpleName}: ${it.message}")
            return null
        }
        return result.get()
    }

    @android.annotation.SuppressLint("MissingPermission") // RECORD_AUDIO held via signature on shell UID
    private fun tryCtor(src: Int, sr: Int, ch: Int, enc: Int, buf: Int): AudioRecord? = try {
        // Builder API (≥ API 31) is the only way to make AudioRecord pick
        // up our [WrappedShellContext]'s AttributionSource. The legacy
        // five-arg ctor pulls attribution from ActivityThread statics, not
        // from any Context we can override — Context.getAttributionSource()
        // never reaches the native AudioFlinger gate via that path.
        //
        // setContext() extracts attribution AND device-specific session
        // ids from the supplied Context. For shell UID our wrapper returns
        // an AttributionSource without packageName (createFromTrustedUid
        // path), which AudioFlinger validates and accepts.
        val format = android.media.AudioFormat.Builder()
            .setEncoding(enc)
            .setSampleRate(sr)
            .setChannelMask(ch)
            .build()
        AudioRecord.Builder()
            .setContext(context)
            .setAudioSource(src)
            .setAudioFormat(format)
            .setBufferSizeInBytes(buf)
            .build()
    } catch (t: Throwable) {
        lastError.set("AudioRecord ctor: ${t.javaClass.simpleName}: ${t.message}")
        Log.w(TAG, "ctor threw", t)
        null
    }

    fun start() {
        val rec = checkNotNull(record) { "init() must precede start()" }
        running.set(true)
        thread = Thread({ pump(rec) }, "callrec-$tag").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY - 1
            start()
        }
    }

    fun stop(joinMs: Long = 1500) {
        if (!running.compareAndSet(true, false)) return
        stopSignal.countDown()
        runCatching { synchronized(recordLock) { record }?.stop() }
        thread?.let { runCatching { it.join(joinMs) } }
        // force-close pipe to break a pump stuck in out.write — without this it would zombie with the FD
        if (thread?.isAlive == true) {
            runCatching { outFd.close() }
            thread?.let { runCatching { it.join(joinMs) } }
        }
        thread = null
        releaseRecord()
    }

    private fun releaseRecord() {
        val rec = synchronized(recordLock) { record.also { record = null } }
        runCatching { rec?.release() }
    }

    private fun pump(first: AudioRecord) {
        val out = FileOutputStream(outFd.fileDescriptor)
        val track = TrackContinuity(sampleRate, channels, SystemClock.elapsedRealtime())
        try {
            var rec: AudioRecord? = first
            while (running.get()) {
                if (rec != null) {
                    val failure = drain(rec, out, track) ?: break
                    lastError.set(failure)
                    Log.w(TAG, "$tag track lost: $failure")
                    releaseRecord()
                }
                // A policy sink belongs to its AudioPolicy and can't be rebuilt here.
                if (factory != null || !track.tryReopen()) {
                    Log.e(TAG, "$tag track is gone, padding with silence until the call ends")
                    padUntilStopped(out, track)
                    break
                }
                // Let the route settle before grabbing the input again.
                if (stopSignal.await(REOPEN_DELAY_MS, TimeUnit.MILLISECONDS)) break
                rec = reopen(track)
            }
        } catch (t: Throwable) {
            // Includes a closed pipe: nobody is listening, so don't reopen.
            lastError.set("pump: ${t.javaClass.simpleName}: ${t.message}")
            if (running.get()) Log.w(TAG, "$tag pump ended", t)
        } finally {
            Log.i(TAG, "$tag track done, restarts=${track.restarts}")
            runCatching { out.flush() }
            runCatching { out.close() }
            runCatching { outFd.close() }
        }
    }

    private fun reopen(track: TrackContinuity): AudioRecord? {
        val rec = open() ?: run {
            Log.w(TAG, "$tag reopen failed: ${lastError.get()}")
            return null
        }
        val adopted = synchronized(recordLock) {
            running.get().also { if (it) record = rec }
        }
        if (!adopted) {
            rec.release()
            return null
        }
        track.onReopened(SystemClock.elapsedRealtime())
        Log.i(TAG, "$tag track reopened")
        return rec
    }

    /** Copies PCM until [stop] (returns null) or a read failure (returns why). Pipe errors are thrown. */
    private fun drain(rec: AudioRecord, out: FileOutputStream, track: TrackContinuity): String? {
        val buf = ByteArray(8 * 1024)
        try {
            rec.startRecording()
        } catch (e: IllegalStateException) {
            return if (running.get()) "startRecording: ${e.message}" else null
        }
        writeSilence(out, if (track.restarts > 0) track.takeGapBytes(SystemClock.elapsedRealtime()) else 0)
        while (running.get()) {
            val n = rec.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
            when {
                n > 0 -> {
                    out.write(buf, 0, n)
                    track.onData(SystemClock.elapsedRealtime())
                }

                n == 0 -> { /* spurious */ }

                else -> return if (running.get()) "AudioRecord.read returned $n" else null
            }
        }
        return null
    }

    /** Keeps a dead track as long as the call, so mixing doesn't cut the other side short. */
    private fun padUntilStopped(out: FileOutputStream, track: TrackContinuity) {
        do {
            writeSilence(out, track.takeGapBytes(SystemClock.elapsedRealtime()))
        } while (!stopSignal.await(PAD_INTERVAL_MS, TimeUnit.MILLISECONDS))
    }

    private fun writeSilence(out: FileOutputStream, bytes: Long) {
        val zeros = ByteArray(8 * 1024)
        var left = bytes
        while (left > 0) {
            val n = minOf(left, zeros.size.toLong()).toInt()
            out.write(zeros, 0, n)
            left -= n
        }
    }

    companion object {
        private const val TAG = "Callrec"
        private const val REOPEN_DELAY_MS = 500L
        private const val PAD_INTERVAL_MS = 250L
    }
}

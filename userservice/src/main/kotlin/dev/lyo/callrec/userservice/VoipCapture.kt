// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.userservice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Build
import android.os.Looper
import android.util.Log

/**
 * Captures what messenger apps play during a call (the other party's voice).
 *
 * Android 14 gave the shell user `CAPTURE_VOICE_COMMUNICATION_OUTPUT`, which
 * lets it register a dynamic audio policy whose mix matches
 * `USAGE_VOICE_COMMUNICATION` playback. The mix is LOOP_BACK|RENDER: the
 * audio still reaches the earpiece and a copy goes to a remote submix that
 * [open] returns as an [AudioRecord].
 *
 * The policy classes are system APIs, so everything goes through reflection
 * (hidden-API checks are already lifted by [HiddenApiBootstrap]). Call [open]
 * and [close] on the main Looper, for the same AppOps reason as
 * [AudioRecorderJob].
 */
internal class VoipCapture(private val context: Context) {

    private var policy: Any? = null

    /** Registers the policy and returns the capture end. Throws with a readable message. */
    fun open(sampleRate: Int): AudioRecord {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            "messenger capture needs Android 14+ (sdk=${Build.VERSION.SDK_INT})"
        }
        check(policy == null) { "already open" }

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .build()

        val ruleBuilderCls = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
        val ruleBuilder = ruleBuilderCls.getConstructor().newInstance()
        ruleBuilderCls.getMethod("addRule", AudioAttributes::class.java, Int::class.javaPrimitiveType)
            .invoke(ruleBuilder, attrs, RULE_MATCH_ATTRIBUTE_USAGE)
        // Also lets us hear apps that opt out of playback capture. AudioService
        // only accepts it for low-quality formats, which 8/16 kHz mono is.
        if (sampleRate <= PRIVILEGED_CAPTURE_MAX_SAMPLE_RATE) {
            ruleBuilderCls.getMethod("allowPrivilegedPlaybackCapture", Boolean::class.javaPrimitiveType)
                .invoke(ruleBuilder, true)
        }
        val rule = ruleBuilderCls.getMethod("build").invoke(ruleBuilder)

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val ruleCls = Class.forName("android.media.audiopolicy.AudioMixingRule")
        val mixBuilderCls = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
        val mixBuilder = mixBuilderCls.getConstructor(ruleCls).newInstance(rule)
        mixBuilderCls.getMethod("setFormat", AudioFormat::class.java).invoke(mixBuilder, format)
        mixBuilderCls.getMethod("setRouteFlags", Int::class.javaPrimitiveType)
            .invoke(mixBuilder, ROUTE_FLAG_LOOP_BACK_RENDER)
        val mix = mixBuilderCls.getMethod("build").invoke(mixBuilder)

        val mixCls = Class.forName("android.media.audiopolicy.AudioMix")
        val policyBuilderCls = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")
        val policyBuilder = policyBuilderCls.getConstructor(Context::class.java).newInstance(context)
        policyBuilderCls.getMethod("addMix", mixCls).invoke(policyBuilder, mix)
        policyBuilderCls.getMethod("setLooper", Looper::class.java).invoke(policyBuilder, Looper.getMainLooper())
        val newPolicy = policyBuilderCls.getMethod("build").invoke(policyBuilder)

        val policyCls = Class.forName("android.media.audiopolicy.AudioPolicy")
        val am = context.getSystemService(AudioManager::class.java)
            ?: error("no AudioManager")
        val res = AudioManager::class.java.getMethod("registerAudioPolicy", policyCls).invoke(am, newPolicy) as Int
        check(res == 0) { "registerAudioPolicy=$res (missing CAPTURE_VOICE_COMMUNICATION_OUTPUT?)" }
        policy = newPolicy

        val record = runCatching {
            policyCls.getMethod("createAudioRecordSink", mixCls).invoke(newPolicy, mix) as AudioRecord?
        }.getOrElse { t ->
            close()
            throw IllegalStateException("createAudioRecordSink: ${t.cause?.message ?: t.message}", t)
        }
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            close()
            error("policy sink not initialised")
        }
        Log.i(TAG, "voice-communication mix registered sr=$sampleRate")
        return record
    }

    fun close() {
        val p = policy ?: return
        policy = null
        runCatching {
            val am = context.getSystemService(AudioManager::class.java) ?: return
            val policyCls = Class.forName("android.media.audiopolicy.AudioPolicy")
            AudioManager::class.java.getMethod("unregisterAudioPolicy", policyCls).invoke(am, p)
        }.onFailure { Log.w(TAG, "unregisterAudioPolicy failed", it) }
    }

    private companion object {
        const val TAG = "Callrec"

        // android.media.audiopolicy.AudioMixingRule.RULE_MATCH_ATTRIBUTE_USAGE
        const val RULE_MATCH_ATTRIBUTE_USAGE = 0x1

        // android.media.audiopolicy.AudioMix.ROUTE_FLAG_LOOP_BACK_RENDER
        const val ROUTE_FLAG_LOOP_BACK_RENDER = 0x3

        // android.media.audiopolicy.AudioMix.PRIVILEDGED_CAPTURE_MAX_SAMPLE_RATE
        const val PRIVILEGED_CAPTURE_MAX_SAMPLE_RATE = 16_000
    }
}

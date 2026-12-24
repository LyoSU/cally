// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.telephony

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import dev.lyo.callrec.core.L

/**
 * Logs which device carries the call (earpiece, speaker, Bluetooth, ...) and
 * when that changes, to match lost or silent tracks with route changes.
 * Device types only: a headset's name can be personal.
 */
internal class CallRouteLog(private val ctx: Context) {

    private val am get() = ctx.getSystemService(AudioManager::class.java)
    private var listener: AudioManager.OnCommunicationDeviceChangedListener? = null

    @Synchronized
    fun start() {
        if (listener != null) return
        runCatching {
            L.i("Route", "call device=${name(am.communicationDevice)}")
            val l = AudioManager.OnCommunicationDeviceChangedListener { L.i("Route", "call device changed to ${name(it)}") }
            am.addOnCommunicationDeviceChangedListener(ctx.mainExecutor, l)
            listener = l
        }.onFailure { L.w("Route", "route logging unavailable: ${it.message}") }
    }

    @Synchronized
    fun stop() {
        val l = listener ?: return
        listener = null
        runCatching { am.removeOnCommunicationDeviceChangedListener(l) }
    }

    private fun name(d: AudioDeviceInfo?): String = when (d?.type) {
        null -> "none"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "earpiece"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bluetooth-sco"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "bluetooth-le"
        AudioDeviceInfo.TYPE_HEARING_AID -> "hearing-aid"
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "usb"
        else -> "type-${d.type}"
    }
}

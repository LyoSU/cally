// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.permissions

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Runtime permissions the recorder needs (the Shizuku grant is tracked
 * separately). READ_CALL_LOG is the only way to get the number of an outgoing
 * call on Android 9+; READ_CONTACTS turns it into a name.
 */
object AppPermissions {
    val RECORD_AUDIO = Manifest.permission.RECORD_AUDIO

    @SuppressLint("InlinedApi")
    val POST_NOTIFICATIONS = Manifest.permission.POST_NOTIFICATIONS
    val READ_PHONE_STATE = Manifest.permission.READ_PHONE_STATE
    val READ_CALL_LOG = Manifest.permission.READ_CALL_LOG
    val READ_CONTACTS = Manifest.permission.READ_CONTACTS

    /**
     * Permissions we actively ask for during onboarding. POST_NOTIFICATIONS
     * only exists on Android 13+; on 12 it always reads as denied and would
     * block setup forever.
     */
    val essential: List<String> = buildList {
        add(RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(POST_NOTIFICATIONS)
        add(READ_PHONE_STATE)
        add(READ_CALL_LOG)
        add(READ_CONTACTS)
    }

    /** True iff all [essential] permissions are granted. */
    fun allGranted(ctx: Context): Boolean = essential.all { isGranted(ctx, it) }

    fun isGranted(ctx: Context, permission: String): Boolean = ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    /** True iff any essential permission is currently denied. */
    fun missing(ctx: Context): List<String> = essential.filterNot { isGranted(ctx, it) }
}

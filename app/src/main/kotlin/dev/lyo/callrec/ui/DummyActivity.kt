// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui

import android.app.Activity
import android.os.Bundle

/**
 * Invisible activity launched from `CallMonitorService.onTaskRemoved`: briefly
 * bringing the process to the foreground keeps the service from being killed
 * after the app is swiped from Recents.
 */
class DummyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}

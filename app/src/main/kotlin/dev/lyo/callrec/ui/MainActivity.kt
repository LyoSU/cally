// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dev.lyo.callrec.App
import dev.lyo.callrec.notify.CompletedRecordingNotification
import dev.lyo.callrec.notify.DaemonHealthNotification
import dev.lyo.callrec.permissions.SetupStatus
import dev.lyo.callrec.ui.nav.CallrecApp
import dev.lyo.callrec.ui.theme.CallrecTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var pendingCallId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        Log.i("Callrec", "[MainActivity] onCreate begin")
        installSplashScreen()
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )

        val container = (application as App).container
        container.shizuku.attach()
        container.shizuku.refresh()

        val initialStatus = SetupStatus.probe(this, container)
        Log.i("Callrec", "[MainActivity] initial setup status: $initialStatus")
        // On recreation the restored back stack already reflects the deep
        // link; reading it again would push playback back on top.
        if (savedInstanceState == null) {
            pendingCallId = intent?.getStringExtra(CompletedRecordingNotification.EXTRA_OPEN_CALL_ID)
        }

        setContent {
            CallrecTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    CallrecApp(
                        container = container,
                        // Shizuku may not have answered yet at cold start; the
                        // resume check in CallrecApp waits for it before
                        // sending the user to setup. Decide the first screen
                        // on what doesn't depend on Shizuku.
                        startWithOnboarding = !initialStatus.copy(shizukuReady = true).allReady,
                        initialPlaybackCallId = pendingCallId,
                    )
                }
            }
        }
    }

    // singleTop: notification taps while we're running land here, not in onCreate.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        intent.getStringExtra(CompletedRecordingNotification.EXTRA_OPEN_CALL_ID)?.let {
            pendingCallId = it
        }

        if (intent.getBooleanExtra(DaemonHealthNotification.EXTRA_FROM_HEALTH_NOTIF, false)) {
            val container = (application as App).container
            container.appScope.launch {
                container.shizuku.verifyHealth()
                container.shizuku.refresh()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as App).container.shizuku.refresh()
    }

    override fun onDestroy() {
        (application as App).container.shizuku.detach()
        super.onDestroy()
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.onboarding

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.lyo.callrec.R
import dev.lyo.callrec.di.AppContainer
import dev.lyo.callrec.permissions.AppPermissions
import dev.lyo.callrec.permissions.BatteryOptimizations
import dev.lyo.callrec.permissions.rememberPermissionsState
import dev.lyo.callrec.recorder.DaemonHealth
import kotlinx.coroutines.launch

private const val SHIZUKU_FORK_URL = "https://github.com/thedjchi/Shizuku"
private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

/** Setup checklist; "Continue" unlocks once every step is done. */
@Composable
fun OnboardingScreen(
    container: AppContainer,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val state by container.shizuku.health.collectAsState()
    val scope = rememberCoroutineScope()
    val (perms, requestPerms) = rememberPermissionsState()
    val grantedSet by perms.granted.collectAsState()
    val allRuntimeGranted = grantedSet.containsAll(AppPermissions.essential)

    val shizukuInstalled = state !is DaemonHealth.NotInstalled
    val shizukuActivated = state !is DaemonHealth.NotInstalled && state !is DaemonHealth.NotRunning
    // Idle is only ever set after checkSelfPermission() came back GRANTED, so
    // it satisfies this step just as much as Bound does — otherwise returning
    // to onboarding between calls would show the grant as undone.
    val shizukuPermitted = state is DaemonHealth.Bound || state is DaemonHealth.Idle

    // Overlay and battery exemption have no change broadcast. Granting them
    // happens in a system Settings activity, so returning here always passes
    // through RESUMED, which is when we re-read them.
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    var batteryExempt by remember { mutableStateOf(BatteryOptimizations.isIgnoring(ctx)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.currentStateFlow.collect {
            if (it.isAtLeast(Lifecycle.State.RESUMED)) {
                overlayGranted = Settings.canDrawOverlays(ctx)
                batteryExempt = BatteryOptimizations.isIgnoring(ctx)
            }
        }
    }

    // Result is ignored: rememberPermissionsState re-reads grants on resume.
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    // shizukuPermitted already implies installed and activated.
    val readyToContinue = shizukuPermitted && allRuntimeGranted && overlayGranted && batteryExempt

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = 24.dp, vertical = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )

            Spacer(Modifier.height(8.dp))

            StepCard(
                index = 1,
                icon = Icons.Outlined.Download,
                title = stringResource(R.string.onboarding_step_install),
                done = shizukuInstalled,
                action = if (!shizukuInstalled) {
                    { openShizukuStorePage(ctx) }
                } else {
                    null
                },
                actionLabel = stringResource(R.string.onboarding_open_shizuku),
            )
            StepCard(
                index = 2,
                icon = Icons.Outlined.Bolt,
                title = stringResource(R.string.onboarding_step_activate),
                desc = stringResource(R.string.onboarding_step_activate_desc),
                done = shizukuActivated,
                action = if (shizukuInstalled && !shizukuActivated) {
                    { openShizukuApp(ctx) }
                } else {
                    null
                },
                actionLabel = stringResource(R.string.onboarding_open_shizuku),
            )
            StepCard(
                index = 3,
                icon = Icons.Outlined.Verified,
                title = stringResource(R.string.onboarding_step_grant),
                done = shizukuPermitted,
                action = if (shizukuActivated && !shizukuPermitted) {
                    { scope.launch { container.shizuku.requestPermission() } }
                } else {
                    null
                },
                actionLabel = stringResource(R.string.onboarding_step_grant),
            )
            // The notification step exists only on Android 13+, so the
            // numbering of the steps after it has to follow.
            var stepIdx = 4
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Read from the observed grant set, not checkSelfPermission(),
                // so the card turns green as soon as the user returns.
                val notifGranted = AppPermissions.POST_NOTIFICATIONS in grantedSet
                StepCard(
                    index = stepIdx++,
                    icon = Icons.Outlined.Bolt,
                    title = stringResource(R.string.onboarding_notif_perm_title),
                    desc = stringResource(R.string.onboarding_notif_perm_body),
                    done = notifGranted,
                    action = if (!notifGranted) {
                        { notifPermLauncher.launch(AppPermissions.POST_NOTIFICATIONS) }
                    } else {
                        null
                    },
                    actionLabel = stringResource(R.string.onboarding_notif_perm_title),
                )
            }
            StepCard(
                index = stepIdx++,
                icon = Icons.Outlined.LockOpen,
                title = stringResource(R.string.onboarding_step_perms),
                desc = stringResource(R.string.onboarding_step_perms_desc),
                done = allRuntimeGranted,
                action = if (!allRuntimeGranted) requestPerms else null,
                actionLabel = stringResource(R.string.onboarding_step_overlay_action),
            )
            StepCard(
                index = stepIdx++,
                icon = Icons.Outlined.Layers,
                title = stringResource(R.string.onboarding_step_overlay),
                desc = stringResource(R.string.onboarding_step_overlay_desc),
                done = overlayGranted,
                action = if (!overlayGranted) {
                    {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            "package:${ctx.packageName}".toUri(),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { ctx.startActivity(intent) }
                    }
                } else {
                    null
                },
                actionLabel = stringResource(R.string.onboarding_step_overlay_action),
            )
            StepCard(
                index = stepIdx++,
                icon = Icons.Outlined.BatteryFull,
                title = stringResource(R.string.onboarding_step_battery),
                desc = stringResource(R.string.onboarding_step_battery_desc),
                done = batteryExempt,
                action = if (!batteryExempt) {
                    { BatteryOptimizations.requestExemption(ctx) }
                } else {
                    null
                },
                actionLabel = stringResource(R.string.onboarding_step_battery_action),
            )

            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        stringResource(R.string.onboarding_shizuku_tip_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.onboarding_shizuku_tip_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(
                        onClick = { uriHandler.openUri(SHIZUKU_FORK_URL) },
                    ) {
                        Text(stringResource(R.string.onboarding_shizuku_tip_cta))
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = {
                    container.shizuku.refresh()
                    overlayGranted = Settings.canDrawOverlays(ctx)
                    batteryExempt = BatteryOptimizations.isIgnoring(ctx)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.onboarding_recheck))
            }

            AnimatedVisibility(
                visible = state is DaemonHealth.NoPermission,
                enter = fadeIn(spring(stiffness = 200f)),
                exit = fadeOut(tween(150)),
            ) {
                Text(
                    text = stringResource(
                        R.string.err_shizuku_denied_manual,
                        stringResource(R.string.err_shizuku_denied),
                    ),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Button(
                onClick = {
                    scope.launch {
                        container.settings.setOnboardingDone(true)
                        onDone()
                    }
                },
                enabled = readyToContinue,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.onboarding_continue)) }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StepCard(
    index: Int,
    icon: ImageVector,
    title: String,
    desc: String? = null,
    done: Boolean,
    action: (() -> Unit)?,
    actionLabel: String,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (done) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (done) {
                        Icon(
                            Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp),
                        )
                    } else {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "$index. $title",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    // A finished step needs no explanation.
                    if (desc != null && !done) {
                        Text(
                            desc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (action != null) {
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = action) { Text(actionLabel) }
                }
            }
        }
    }
}

// The community fork restarts itself and keeps ADB pairing; upstream (and its
// Play Store listing) is rarely updated.
private fun openShizukuStorePage(ctx: Context) {
    val web = Intent(Intent.ACTION_VIEW, "$SHIZUKU_FORK_URL/releases".toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(web) }
}

private fun openShizukuApp(ctx: Context) {
    val launch = ctx.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
    if (launch != null) {
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(launch) }
    } else {
        openShizukuStorePage(ctx)
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.onboarding

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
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
import dev.lyo.callrec.ui.components.ambientBackground
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SHIZUKU_FORK_URL = "https://github.com/rushiranpise/Shizuku-Next"
private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

private class Step(
    val icon: ImageVector,
    val title: String,
    val desc: String?,
    val done: Boolean,
    val actionLabel: String,
    val action: () -> Unit,
)

/**
 * One step at a time: a progress bar, the next thing to do in one big card,
 * one button. When everything is green the screen says so and moves on by
 * itself.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnboardingScreen(
    container: AppContainer,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val state by container.shizuku.health.collectAsState()
    val scope = rememberCoroutineScope()
    val (perms, requestPerms) = rememberPermissionsState()
    val grantedSet by perms.granted.collectAsState()
    val allRuntimeGranted = grantedSet.containsAll(AppPermissions.essential)

    val shizukuInstalled = state !is DaemonHealth.NotInstalled
    val shizukuActivated = state !is DaemonHealth.NotInstalled && state !is DaemonHealth.NotRunning
    // This step is about the grant only. A daemon problem (Stale, Unhealthy)
    // is not something the user can fix here, so it must not hold setup up.
    val shizukuPermitted = shizukuActivated && state !is DaemonHealth.NoPermission

    // Overlay and battery exemption have no change broadcast; both are granted
    // in a system Settings screen, so re-read them whenever we resume.
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    var batteryExempt by remember { mutableStateOf(BatteryOptimizations.isIgnoring(ctx)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.currentStateFlow.collect {
            if (it.isAtLeast(Lifecycle.State.RESUMED)) {
                container.shizuku.refresh()
                overlayGranted = Settings.canDrawOverlays(ctx)
                batteryExempt = BatteryOptimizations.isIgnoring(ctx)
            }
        }
    }

    // Result is ignored: rememberPermissionsState re-reads grants on resume.
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val allow = stringResource(R.string.onboarding_step_overlay_action)
    val openShizuku = stringResource(R.string.onboarding_open_shizuku)
    val steps = buildList {
        add(
            Step(
                Icons.Outlined.Download,
                stringResource(R.string.onboarding_step_install),
                stringResource(R.string.onboarding_step_install_desc),
                shizukuInstalled,
                openShizuku,
            ) { openShizukuStorePage(ctx) },
        )
        add(
            Step(
                Icons.Outlined.Bolt,
                stringResource(R.string.onboarding_step_activate),
                stringResource(R.string.onboarding_step_activate_desc),
                shizukuActivated,
                openShizuku,
            ) { openShizukuApp(ctx) },
        )
        add(
            Step(
                Icons.Outlined.Verified,
                stringResource(R.string.onboarding_step_grant),
                if (state is DaemonHealth.NoPermission) {
                    stringResource(R.string.err_shizuku_denied_manual, stringResource(R.string.err_shizuku_denied))
                } else {
                    null
                },
                shizukuPermitted,
                stringResource(R.string.onboarding_step_grant),
            ) { scope.launch { container.shizuku.requestPermission() } },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(
                Step(
                    Icons.Outlined.Notifications,
                    stringResource(R.string.onboarding_notif_perm_title),
                    stringResource(R.string.onboarding_notif_perm_body),
                    AppPermissions.POST_NOTIFICATIONS in grantedSet,
                    allow,
                ) { notifPermLauncher.launch(AppPermissions.POST_NOTIFICATIONS) },
            )
        }
        add(
            Step(
                Icons.Outlined.LockOpen,
                stringResource(R.string.onboarding_step_perms),
                stringResource(R.string.onboarding_step_perms_desc),
                allRuntimeGranted,
                allow,
                requestPerms,
            ),
        )
        add(
            Step(
                Icons.Outlined.Layers,
                stringResource(R.string.onboarding_step_overlay),
                stringResource(R.string.onboarding_step_overlay_desc),
                overlayGranted,
                allow,
            ) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    "package:${ctx.packageName}".toUri(),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { ctx.startActivity(intent) }
            },
        )
        add(
            Step(
                Icons.Outlined.BatteryFull,
                stringResource(R.string.onboarding_step_battery),
                stringResource(R.string.onboarding_step_battery_desc),
                batteryExempt,
                stringResource(R.string.onboarding_step_battery_action),
            ) { BatteryOptimizations.requestExemption(ctx) },
        )
    }

    val doneCount = steps.count { it.done }
    val current = steps.indexOfFirst { !it.done }
    val allDone = current == -1

    LaunchedEffect(allDone) {
        if (allDone) {
            container.settings.setOnboardingDone(true)
            delay(900)
            onDone()
        }
    }

    val progress by animateFloatAsState(
        targetValue = doneCount / steps.size.toFloat(),
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "progress",
    )

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .ambientBackground()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(24.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(20.dp))
            LinearWavyProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            AnimatedContent(
                targetState = if (allDone) steps.size else current + 1,
                transitionSpec = {
                    (slideInVertically { it } + fadeIn()) togetherWith (slideOutVertically { -it } + fadeOut())
                },
                label = "counter",
            ) { n ->
                Text(
                    stringResource(R.string.onboarding_progress, n, steps.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val slideSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = if (allDone) -1 else current,
                    transitionSpec = {
                        val forward = targetState > initialState || targetState == -1
                        val dir = if (forward) 1 else -1
                        (
                            slideInHorizontally(slideSpec) { it / 3 * dir } +
                                fadeIn() + scaleIn(initialScale = 0.92f)
                            ) togetherWith (
                            slideOutHorizontally { -it / 3 * dir } + fadeOut() + scaleOut(targetScale = 0.92f)
                            )
                    },
                    label = "step",
                ) { idx ->
                    if (idx == -1) AllSet() else StepCard(steps[idx])
                }
            }

            // Finished steps as a quiet row of ticks, so progress is felt, not read.
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) {
                steps.forEachIndexed { i, step ->
                    val active = i == current
                    val width by animateDpAsState(
                        if (active) 28.dp else 10.dp,
                        MaterialTheme.motionScheme.fastSpatialSpec(),
                        label = "dot",
                    )
                    val color by animateColorAsState(
                        when {
                            step.done -> MaterialTheme.colorScheme.primary
                            active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                            else -> MaterialTheme.colorScheme.outlineVariant
                        },
                        label = "dotColor",
                    )
                    Box(Modifier.size(width = width, height = 10.dp).clip(CircleShape).background(color))
                }
            }
        }
    }
}

@Composable
private fun StepCard(step: Step) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // A gently breathing icon draws the eye to the one thing to do.
            val breathe by rememberInfiniteTransition(label = "breathe").animateFloat(
                initialValue = 1f,
                targetValue = 1.06f,
                animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
                label = "breathe",
            )
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .graphicsLayer {
                        scaleX = breathe
                        scaleY = breathe
                    }
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    step.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(40.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                step.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            if (step.desc != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    step.desc,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = step.action,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text(step.actionLabel, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun AllSet() {
    val scale = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) {
        scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .clip(MaterialShapes.Sunny.toShape())
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(56.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.onboarding_all_set),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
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

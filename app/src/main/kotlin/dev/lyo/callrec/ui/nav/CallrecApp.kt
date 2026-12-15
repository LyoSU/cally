// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.nav

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.lyo.callrec.di.AppContainer
import dev.lyo.callrec.permissions.SetupStatus
import dev.lyo.callrec.ui.legal.LegalDisclaimerSheet
import dev.lyo.callrec.ui.onboarding.OnboardingScreen
import dev.lyo.callrec.ui.playback.PlaybackScreen
import dev.lyo.callrec.ui.primary.PrimaryScreen
import dev.lyo.callrec.ui.settings.SettingsScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Route strings must stay stable: saved navigation state refers to them. */
object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val SETTINGS = "settings"
    fun playback(callId: String) = "playback/$callId"
    const val PLAYBACK_PATTERN = "playback/{callId}"
}

@Composable
fun CallrecApp(
    container: AppContainer,
    startWithOnboarding: Boolean,
    /** Call to open in playback, from the completed-recording notification. */
    initialPlaybackCallId: String? = null,
    nav: NavHostController = rememberNavController(),
) {
    // Keyed on the id so later navigation isn't hijacked.
    LaunchedEffect(initialPlaybackCallId) {
        val id = initialPlaybackCallId ?: return@LaunchedEffect
        nav.navigate(Routes.playback(id)) { launchSingleTop = true }
    }
    val daemonHealth by container.shizuku.health.collectAsStateWithLifecycle()
    val start = if (startWithOnboarding) Routes.ONBOARDING else Routes.HOME

    // Defaults to true so returning users don't see the sheet flash while
    // DataStore loads. The flag is versioned (`disclaimer_accepted_v1`); bump
    // it to show the sheet again after a material text change.
    val disclaimerAccepted by container.settings.disclaimerAccepted
        .collectAsStateWithLifecycle(initialValue = true)
    val disclaimerScope = rememberCoroutineScope()

    // On every resume, send the user back to onboarding if a prerequisite
    // was lost (Shizuku stopped, overlay or battery exemption revoked), so
    // they can see why recording stopped working.
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentRoute = nav.currentBackStackEntryAsState().value?.destination?.route
    LaunchedEffect(lifecycle) {
        lifecycle.currentStateFlow.collect { stage ->
            if (stage.isAtLeast(Lifecycle.State.RESUMED)) {
                var status = SetupStatus.probe(ctx, container)
                // Right after a cold start Shizuku hasn't answered yet; give it
                // a moment before calling the setup broken.
                if (!status.shizukuReady) {
                    withTimeoutOrNull(3_000) { container.shizuku.health.first { !it.needsSetup } }
                    status = SetupStatus.probe(ctx, container)
                }
                if (!status.allReady &&
                    currentRoute != null &&
                    currentRoute != Routes.ONBOARDING
                ) {
                    nav.navigate(Routes.ONBOARDING) {
                        popUpTo(Routes.HOME) { inclusive = false }
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = nav,
            startDestination = start,
            enterTransition = {
                fadeIn(animationSpec = tween(220)) +
                    slideInVertically(animationSpec = tween(280)) { it / 16 }
            },
            exitTransition = {
                fadeOut(animationSpec = tween(180)) +
                    slideOutVertically(animationSpec = tween(220)) { -it / 32 }
            },
            popEnterTransition = { fadeIn(animationSpec = tween(220)) },
            popExitTransition = { fadeOut(animationSpec = tween(160)) },
        ) {
            composable(Routes.ONBOARDING) {
                OnboardingScreen(
                    container = container,
                    onDone = {
                        nav.navigate(Routes.HOME) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.HOME) {
                PrimaryScreen(
                    container = container,
                    daemonHealth = daemonHealth,
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                    onOpenPlayback = { id -> nav.navigate(Routes.playback(id)) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    container = container,
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.PLAYBACK_PATTERN) { entry ->
                val id = entry.arguments?.getString("callId").orEmpty()
                PlaybackScreen(
                    container = container,
                    callId = id,
                    onBack = { nav.popBackStack() },
                )
            }
        }

        if (!disclaimerAccepted) {
            LegalDisclaimerSheet(
                requireAck = true,
                onAccept = {
                    disclaimerScope.launch {
                        container.settings.setDisclaimerAccepted(true)
                    }
                },
                onDismiss = {},
            )
        }
    }
}

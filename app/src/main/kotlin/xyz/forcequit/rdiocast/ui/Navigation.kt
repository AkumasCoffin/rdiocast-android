package xyz.forcequit.rdiocast.ui

import android.content.Intent
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import xyz.forcequit.rdiocast.BackgroundPermissions
import xyz.forcequit.rdiocast.audio.AudioService
import xyz.forcequit.rdiocast.data.client.ConnectionState
import xyz.forcequit.rdiocast.ui.components.rememberPermissionStatus
import xyz.forcequit.rdiocast.ui.screens.ConnectScreen
import xyz.forcequit.rdiocast.ui.screens.HelpScreen
import xyz.forcequit.rdiocast.ui.screens.LivefeedScreen
import xyz.forcequit.rdiocast.ui.screens.SearchScreen
import xyz.forcequit.rdiocast.ui.screens.SelectorScreen
import xyz.forcequit.rdiocast.ui.theme.RdioBackground

private const val TAG = "RdioNav"

private object Routes {
    const val CONNECT = "connect"
    const val LIVEFEED = "livefeed"
    const val SELECTOR = "selector"
    const val SEARCH = "search"
    const val HELP = "help"
}

@Composable
fun RdioApp() {
    val vm: ScannerViewModel = viewModel()
    val navController = rememberNavController()
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permissions = rememberPermissionStatus()

    // Cold starts land on the Connect screen so the user can pick a profile.
    // The ON_RESUME hook below only auto-retries once we've actually been
    // Connected in this process — fixes the "stuck on connect page after
    // returning from background" case where the socket died (Doze froze
    // the backoff timer, or transient network loss) and the user would
    // otherwise have to manually re-tap their profile.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.onActivityResumed()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Foreground-service promotion. We send ACTION_ENTER_FG from inside this
    // LaunchedEffect because Android 12+ refuses startForeground() unless
    // the caller is in a foreground context — and a Composable's
    // LaunchedEffect only runs while the activity is composing, which is
    // guaranteed to be a foreground (TOP) state. If we did this from
    // AudioService's own state observer instead, the call would land on a
    // background coroutine after the activity backgrounded and Android
    // would throw ForegroundServiceStartNotAllowedException.
    //
    // While the activity is in the background the composition pauses, the
    // effect doesn't re-fire on state changes, and the service stays
    // foreground (we never sent EXIT_FG). When the user comes back to the
    // foreground, this effect re-runs and re-promotes if needed.
    //
    // Also keyed on the permission, so allowing it from the permissions window
    // takes effect on a feed that is already connected.
    LaunchedEffect(state, permissions.background) {
        val connectedLike = state is ConnectionState.Connected ||
            state is ConnectionState.Authenticating ||
            state is ConnectionState.Connecting ||
            // Waiting to try again, which has to carry on in the background.
            state is ConnectionState.Error
        // Background mode requires the OS-level battery-optimization
        // exemption. Without it, OEM power-restrictions (Samsung NETD DNS
        // blocks, etc.) defeat any FGS we'd try to promote — so don't even
        // bother dispatching ENTER_FG. The user is asked for the exemption
        // once at first launch via MainActivity.maybeAskBatteryOptimization
        // and can allow it later from the permissions window, or change it
        // any time in Settings > Apps > Rdiocast > Battery.
        val canRunBg = BackgroundPermissions.canRunInBackground(context)
        val shouldBeForeground = connectedLike && canRunBg
        val action = if (shouldBeForeground) AudioService.ACTION_ENTER_FG
            else AudioService.ACTION_EXIT_FG
        val intent = Intent(context, AudioService::class.java).apply { this.action = action }
        Log.i(TAG, "FG-intent dispatch: state=$state canRunBg=$canRunBg -> $action")
        try {
            if (shouldBeForeground) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "AudioService FG intent dispatch failed: ${t.message}")
        }
    }

    LaunchedEffect(state) {
        val route = navController.currentBackStackEntry?.destination?.route
        Log.d(TAG, "LaunchedEffect(state): state=$state, route=$route")
        when (state) {
            ConnectionState.Connected -> {
                if ((route == Routes.CONNECT || route == null) && vm.openFeedOnConnect) {
                    vm.openFeedOnConnect = false
                    // Keep CONNECT on the back stack (inclusive = false) so a
                    // system-back press from LIVEFEED returns to the picker
                    // instead of exiting the app to the home screen. Without
                    // this, the first connect popped the only entry and the
                    // next back tap killed the process — which read to
                    // multi-profile users as "tapping connection 2 kicks me
                    // out of the app."
                    Log.d(TAG, "  -> navigate(LIVEFEED)")
                    navController.navigate(Routes.LIVEFEED) {
                        popUpTo(Routes.CONNECT) { inclusive = false }
                        launchSingleTop = true
                    }
                } else {
                    Log.d(TAG, "  -> Connected, no nav")
                }
            }
            ConnectionState.Disconnected,
            ConnectionState.AuthFailed,
            ConnectionState.Expired,
            ConnectionState.TooMany,
            ConnectionState.InvalidUrl,
            is ConnectionState.Error -> {
                if (route != Routes.CONNECT) {
                    Log.d(TAG, "  -> popBackStack(CONNECT, inclusive=false)")
                    // Pop back to the existing CONNECT entry rather than
                    // pushing a fresh one — paired with the inclusive=false
                    // navigate above, this keeps the stack tidy at [CONNECT]
                    // after a disconnect, no matter how many connect/
                    // disconnect cycles happened during the session.
                    vm.openFeedOnConnect = true
                    navController.popBackStack(Routes.CONNECT, inclusive = false)
                } else {
                    Log.d(TAG, "  -> Disconnected and already on CONNECT, no nav")
                }
            }
            else -> Log.d(TAG, "  -> intermediate state, no nav")
        }
    }

    RdioBackground {
        NavHost(navController = navController, startDestination = Routes.CONNECT) {
            composable(Routes.CONNECT) {
                ConnectScreen(
                    vm = vm,
                    permissions = permissions,
                    onOpenFeed = {
                        navController.navigate(Routes.LIVEFEED) { launchSingleTop = true }
                    },
                )
            }
            composable(Routes.LIVEFEED) {
                LivefeedScreen(
                    vm = vm,
                    onOpenSelector = { navController.navigate(Routes.SELECTOR) },
                    onOpenSearch = { navController.navigate(Routes.SEARCH) },
                    onOpenHelp = { navController.navigate(Routes.HELP) { launchSingleTop = true } },
                    onOpenConnections = {
                        navController.popBackStack(Routes.CONNECT, inclusive = false)
                    },
                )
            }
            composable(Routes.SELECTOR) {
                SelectorScreen(vm = vm, onBack = { navController.popBackStack() })
            }
            composable(Routes.SEARCH) {
                SearchScreen(vm = vm, onBack = { navController.popBackStack() })
            }
            composable(Routes.HELP) {
                HelpScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}

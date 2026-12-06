package org.adaway.ui.compose

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import org.adaway.helper.PreferenceHelper
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.ui.compose.check.DomainCheckScreen
import org.adaway.ui.compose.help.HelpScreen
import org.adaway.ui.compose.help.SupportScreen
import org.adaway.ui.compose.home.HomeScreen
import org.adaway.ui.compose.hosts.HostsSourcesScreen
import org.adaway.ui.compose.lists.ListsScreen
import org.adaway.ui.compose.log.LogScreen
import org.adaway.ui.compose.prefs.PrefsBackupScreen
import org.adaway.ui.compose.prefs.PrefsExcludedAppsScreen
import org.adaway.ui.compose.prefs.PrefsMainScreen
import org.adaway.ui.compose.prefs.PrefsRootScreen
import org.adaway.ui.compose.prefs.PrefsUpdateScreen
import org.adaway.ui.compose.prefs.PrefsVpnScreen
import org.adaway.ui.compose.stats.StatsScreen
import org.adaway.ui.compose.theme.ThemeController
import org.adaway.ui.compose.update.UpdateScreen
import org.adaway.ui.compose.welcome.WelcomeScreen

/**
 * External intent route keys (used by notifications and deep links).
 */
object Routes {
    const val UPDATE = "update"
}

/**
 * Type-safe Navigation Compose destinations.
 */
sealed interface AppRoute {
    @Serializable data object Welcome : AppRoute
    @Serializable data object Home : AppRoute
    @Serializable data object Hosts : AppRoute
    @Serializable data class Lists(val tab: Int = 0) : AppRoute
    @Serializable data object Log : AppRoute
    @Serializable data object Stats : AppRoute
    @Serializable data class Check(val domain: String = "") : AppRoute
    @Serializable data object Prefs : AppRoute
    @Serializable data object PrefsVpn : AppRoute
    @Serializable data object PrefsExcludedApps : AppRoute
    @Serializable data object PrefsRoot : AppRoute
    @Serializable data object PrefsUpdate : AppRoute
    @Serializable data object PrefsBackup : AppRoute
    @Serializable data object Update : AppRoute
    @Serializable data object Help : AppRoute
    @Serializable data object Support : AppRoute
}

private fun resolveExternalRoute(route: String?): AppRoute? = when (route) {
    Routes.UPDATE -> AppRoute.Update
    else -> null
}

private val M3EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
private const val SHARED_AXIS_DURATION_MS = 300
private const val SHARED_AXIS_EXIT_FADE_MS = 90
private const val SHARED_AXIS_ENTER_FADE_MS = SHARED_AXIS_DURATION_MS - SHARED_AXIS_EXIT_FADE_MS
private const val SHARED_AXIS_SLIDE_FRACTION = 0.12f

@Composable
fun MinatoApp(initialRoute: String? = null) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val externalStartRoute = resolveExternalRoute(initialRoute)
    val startDestination: AppRoute = when {
        PreferenceHelper.getAdBlockMethod(context) == AdBlockMethod.UNDEFINED -> AppRoute.Welcome
        externalStartRoute != null -> externalStartRoute
        else -> AppRoute.Home
    }

    LaunchedEffect(initialRoute) {
        val target = resolveExternalRoute(initialRoute) ?: return@LaunchedEffect
        if (PreferenceHelper.getAdBlockMethod(context) != AdBlockMethod.UNDEFINED) {
            navController.navigate(target) {
                launchSingleTop = true
            }
        }
    }

    // Symmetric Material 3 Shared-Axis X transitions (Predictive Back friendly)
    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = {
            slideInHorizontally(
                initialOffsetX = { fullWidth -> (fullWidth * SHARED_AXIS_SLIDE_FRACTION).toInt() },
                animationSpec = tween(durationMillis = SHARED_AXIS_DURATION_MS, easing = M3EmphasizedDecelerate)
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = SHARED_AXIS_ENTER_FADE_MS,
                    delayMillis = SHARED_AXIS_EXIT_FADE_MS,
                    easing = LinearOutSlowInEasing
                )
            )
        },
        exitTransition = {
            slideOutHorizontally(
                targetOffsetX = { fullWidth -> -(fullWidth * SHARED_AXIS_SLIDE_FRACTION).toInt() },
                animationSpec = tween(durationMillis = SHARED_AXIS_DURATION_MS, easing = M3EmphasizedDecelerate)
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = SHARED_AXIS_EXIT_FADE_MS,
                    easing = FastOutLinearInEasing
                )
            )
        },
        popEnterTransition = {
            slideInHorizontally(
                initialOffsetX = { fullWidth -> -(fullWidth * SHARED_AXIS_SLIDE_FRACTION).toInt() },
                animationSpec = tween(durationMillis = SHARED_AXIS_DURATION_MS, easing = M3EmphasizedDecelerate)
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = SHARED_AXIS_ENTER_FADE_MS,
                    delayMillis = SHARED_AXIS_EXIT_FADE_MS,
                    easing = LinearOutSlowInEasing
                )
            )
        },
        popExitTransition = {
            slideOutHorizontally(
                targetOffsetX = { fullWidth -> (fullWidth * SHARED_AXIS_SLIDE_FRACTION).toInt() },
                animationSpec = tween(durationMillis = SHARED_AXIS_DURATION_MS, easing = M3EmphasizedDecelerate)
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = SHARED_AXIS_EXIT_FADE_MS,
                    easing = FastOutLinearInEasing
                )
            )
        }
    ) {
        composable<AppRoute.Welcome> {
            WelcomeScreen(
                onFinished = {
                    navController.navigate(AppRoute.Home) {
                        popUpTo<AppRoute.Welcome> { inclusive = true }
                    }
                }
            )
        }
        composable<AppRoute.Home> {
            HomeScreen(
                onNavigateHosts = { navController.navigate(AppRoute.Hosts) },
                onNavigateLists = { tab -> navController.navigate(AppRoute.Lists(tab)) },
                onNavigateLog = { navController.navigate(AppRoute.Log) },
                onNavigateStats = { navController.navigate(AppRoute.Stats) },
                onNavigateDomainCheck = { navController.navigate(AppRoute.Check()) },
                onNavigatePrefs = { navController.navigate(AppRoute.Prefs) },
                onNavigateUpdate = { navController.navigate(AppRoute.Update) },
                onNavigateHelp = { navController.navigate(AppRoute.Help) },
                onNavigateSupport = { navController.navigate(AppRoute.Support) }
            )
        }
        composable<AppRoute.Hosts> {
            HostsSourcesScreen(onBack = { navController.popBackStack() })
        }
        composable<AppRoute.Lists> { backStackEntry ->
            val route = backStackEntry.toRoute<AppRoute.Lists>()
            ListsScreen(initialTab = route.tab, onBack = { navController.popBackStack() })
        }
        composable<AppRoute.Log> {
            LogScreen(
                onBack = { navController.popBackStack() },
                onCheckDomain = { domain -> navController.navigate(AppRoute.Check(domain)) }
            )
        }
        composable<AppRoute.Stats> {
            StatsScreen(
                onBack = { navController.popBackStack() },
                onCheckDomain = { domain -> navController.navigate(AppRoute.Check(domain)) }
            )
        }
        composable<AppRoute.Check> { backStackEntry ->
            val route = backStackEntry.toRoute<AppRoute.Check>()
            DomainCheckScreen(initialDomain = route.domain, onBack = { navController.popBackStack() })
        }
        composable<AppRoute.Prefs> {
            PrefsMainScreen(
                onBack = { navController.popBackStack() },
                onNavigateVpn = { navController.navigate(AppRoute.PrefsVpn) },
                onNavigateRoot = { navController.navigate(AppRoute.PrefsRoot) },
                onNavigateUpdate = { navController.navigate(AppRoute.PrefsUpdate) },
                onNavigateBackup = { navController.navigate(AppRoute.PrefsBackup) },
                onThemeChanged = { ThemeController.refresh(context) }
            )
        }
        composable<AppRoute.PrefsVpn> {
            PrefsVpnScreen(
                onBack = { navController.popBackStack() },
                onNavigateExcludedApps = { navController.navigate(AppRoute.PrefsExcludedApps) }
            )
        }
        composable<AppRoute.PrefsExcludedApps> {
            PrefsExcludedAppsScreen(onBack = { navController.popBackStack() })
        }
        composable<AppRoute.PrefsRoot> {
            PrefsRootScreen(onBack = { navController.popBackStack() })
        }
        composable<AppRoute.PrefsUpdate> {
            PrefsUpdateScreen(onBack = { navController.popBackStack() })
        }
        composable<AppRoute.PrefsBackup> {
            PrefsBackupScreen(onBack = { navController.popBackStack() })
        }
        composable<AppRoute.Update> {
            UpdateScreen(onBack = { navController.popBackStack() })
        }
        composable<AppRoute.Help> {
            HelpScreen(onBack = { navController.popBackStack() })
        }
        composable<AppRoute.Support> {
            SupportScreen(onBack = { navController.popBackStack() })
        }
    }
}

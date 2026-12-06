package org.adaway.ui.compose

import android.net.Uri
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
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

object Routes {
    const val WELCOME = "welcome"
    const val HOME = "home"
    const val HOSTS = "hosts"
    const val LISTS = "lists/{tab}"
    const val LOG = "log"
    const val STATS = "stats"
    const val CHECK = "check?domain={domain}"
    const val PREFS = "prefs"
    const val PREFS_VPN = "prefs/vpn"
    const val PREFS_EXCLUDED_APPS = "prefs/excluded_apps"
    const val PREFS_ROOT = "prefs/root"
    const val PREFS_UPDATE = "prefs/update"
    const val PREFS_BACKUP = "prefs/backup"
    const val UPDATE = "update"
    const val HELP = "help"
    const val SUPPORT = "support"

    fun lists(tab: Int = 0) = "lists/$tab"
    fun check(domain: String = "") = "check?domain=${Uri.encode(domain)}"
}

@Composable
fun MinatoApp(initialRoute: String? = null) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val startDestination = when {
        PreferenceHelper.getAdBlockMethod(context) == AdBlockMethod.UNDEFINED -> Routes.WELCOME
        !initialRoute.isNullOrBlank() -> initialRoute
        else -> Routes.HOME
    }

    LaunchedEffect(initialRoute) {
        if (!initialRoute.isNullOrBlank() &&
            PreferenceHelper.getAdBlockMethod(context) != AdBlockMethod.UNDEFINED &&
            navController.currentDestination?.route != initialRoute
        ) {
            navController.navigate(initialRoute) {
                launchSingleTop = true
            }
        }
    }

    val m3Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = {
            slideInHorizontally(
                initialOffsetX = { fullWidth -> fullWidth / 6 },
                animationSpec = tween(durationMillis = 320, easing = m3Easing)
            ) + fadeIn(animationSpec = tween(durationMillis = 260, easing = m3Easing))
        },
        exitTransition = {
            slideOutHorizontally(
                targetOffsetX = { fullWidth -> -fullWidth / 10 },
                animationSpec = tween(durationMillis = 260, easing = m3Easing)
            ) + fadeOut(animationSpec = tween(durationMillis = 180))
        },
        popEnterTransition = {
            slideInHorizontally(
                initialOffsetX = { fullWidth -> -fullWidth / 10 },
                animationSpec = tween(durationMillis = 300, easing = m3Easing)
            ) + fadeIn(animationSpec = tween(durationMillis = 240, easing = m3Easing))
        },
        popExitTransition = {
            slideOutHorizontally(
                targetOffsetX = { fullWidth -> fullWidth / 6 },
                animationSpec = tween(durationMillis = 260, easing = m3Easing)
            ) + fadeOut(animationSpec = tween(durationMillis = 200))
        }
    ) {
        composable(Routes.WELCOME) {
            WelcomeScreen(
                onFinished = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.WELCOME) { inclusive = true }
                    }
                }
            )
        }
        composable(Routes.HOME) {
            HomeScreen(
                onNavigateHosts = { navController.navigate(Routes.HOSTS) },
                onNavigateLists = { tab -> navController.navigate(Routes.lists(tab)) },
                onNavigateLog = { navController.navigate(Routes.LOG) },
                onNavigateStats = { navController.navigate(Routes.STATS) },
                onNavigateDomainCheck = { navController.navigate(Routes.check()) },
                onNavigatePrefs = { navController.navigate(Routes.PREFS) },
                onNavigateUpdate = { navController.navigate(Routes.UPDATE) },
                onNavigateHelp = { navController.navigate(Routes.HELP) },
                onNavigateSupport = { navController.navigate(Routes.SUPPORT) }
            )
        }
        composable(Routes.HOSTS) {
            HostsSourcesScreen(onBack = { navController.popBackStack() })
        }
        composable(
            route = Routes.LISTS,
            arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 })
        ) { backStackEntry ->
            val tab = backStackEntry.arguments?.getInt("tab") ?: 0
            ListsScreen(initialTab = tab, onBack = { navController.popBackStack() })
        }
        composable(Routes.LOG) {
            LogScreen(
                onBack = { navController.popBackStack() },
                onCheckDomain = { domain -> navController.navigate(Routes.check(domain)) }
            )
        }
        composable(Routes.STATS) {
            StatsScreen(
                onBack = { navController.popBackStack() },
                onCheckDomain = { domain -> navController.navigate(Routes.check(domain)) }
            )
        }
        composable(
            route = Routes.CHECK,
            arguments = listOf(navArgument("domain") { type = NavType.StringType; defaultValue = "" })
        ) { backStackEntry ->
            val domain = backStackEntry.arguments?.getString("domain").orEmpty()
            DomainCheckScreen(initialDomain = domain, onBack = { navController.popBackStack() })
        }
        composable(Routes.PREFS) {
            PrefsMainScreen(
                onBack = { navController.popBackStack() },
                onNavigateVpn = { navController.navigate(Routes.PREFS_VPN) },
                onNavigateRoot = { navController.navigate(Routes.PREFS_ROOT) },
                onNavigateUpdate = { navController.navigate(Routes.PREFS_UPDATE) },
                onNavigateBackup = { navController.navigate(Routes.PREFS_BACKUP) },
                onThemeChanged = { ThemeController.refresh(context) }
            )
        }
        composable(Routes.PREFS_VPN) {
            PrefsVpnScreen(
                onBack = { navController.popBackStack() },
                onNavigateExcludedApps = { navController.navigate(Routes.PREFS_EXCLUDED_APPS) }
            )
        }
        composable(Routes.PREFS_EXCLUDED_APPS) {
            PrefsExcludedAppsScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.PREFS_ROOT) {
            PrefsRootScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.PREFS_UPDATE) {
            PrefsUpdateScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.PREFS_BACKUP) {
            PrefsBackupScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.UPDATE) {
            UpdateScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.HELP) {
            HelpScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SUPPORT) {
            SupportScreen(onBack = { navController.popBackStack() })
        }
    }
}

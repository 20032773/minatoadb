package org.adaway.helper

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import org.adaway.R
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.util.Constants
import org.adaway.vpn.VpnStatus

object PreferenceHelper {
    private const val VPN_STARTED_AT_KEY = "vpnStartedAt"
    private const val ROOT_STARTED_AT_KEY = "rootStartedAt"
    private const val HAPTIC_FEEDBACK_KEY = "hapticFeedback"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Observe changes to [getAdBlockMethod] reactively without polling or main-thread re-reads.
     */
    fun observeAdBlockMethod(context: Context): Flow<AdBlockMethod> = callbackFlow {
        val appContext = context.applicationContext
        val sharedPrefs = prefs(appContext)
        val key = appContext.getString(R.string.pref_ad_block_method_key)
        trySend(getAdBlockMethod(appContext))
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == null || changedKey == key) {
                trySend(getAdBlockMethod(appContext))
            }
        }
        sharedPrefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { sharedPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    @JvmStatic
    fun getDynamicColors(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_dynamic_colors_key),
        context.resources.getBoolean(R.bool.pref_dynamic_colors_def)
    )

    @JvmStatic
    fun setDynamicColors(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_dynamic_colors_key), enabled).apply()
    }

    @JvmStatic
    fun getHapticFeedback(context: Context): Boolean = prefs(context).getBoolean(HAPTIC_FEEDBACK_KEY, true)

    @JvmStatic
    fun setHapticFeedback(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(HAPTIC_FEEDBACK_KEY, enabled).apply()
    }

    @JvmStatic
    fun getDarkThemeModeKey(context: Context): String = prefs(context).getString(
        context.getString(R.string.pref_dark_theme_mode_key),
        context.resources.getString(R.string.pref_dark_theme_mode_def)
    ) ?: "MODE_NIGHT_FOLLOW_SYSTEM"

    @JvmStatic
    fun setDarkThemeModeKey(context: Context, mode: String) {
        prefs(context).edit().putString(context.getString(R.string.pref_dark_theme_mode_key), mode).apply()
    }

    @JvmStatic
    fun getDarkThemeMode(context: Context): Int = when (getDarkThemeModeKey(context)) {
        "MODE_NIGHT_NO" -> AppCompatDelegate.MODE_NIGHT_NO
        "MODE_NIGHT_YES" -> AppCompatDelegate.MODE_NIGHT_YES
        else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    }

    @JvmStatic
    fun getUpdateCheck(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_update_check_key),
        context.resources.getBoolean(R.bool.pref_update_check_def)
    )

    @JvmStatic
    fun setUpdateCheck(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_update_check_key), enabled).apply()
    }

    @JvmStatic
    fun getNeverReboot(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_never_reboot_key),
        context.resources.getBoolean(R.bool.pref_never_reboot_def)
    )

    @JvmStatic
    fun setNeverReboot(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_never_reboot_key), value).apply()
    }

    @JvmStatic
    fun getEnableIpv6(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_enable_ipv6_key),
        context.resources.getBoolean(R.bool.pref_enable_ipv6_def)
    )

    @JvmStatic
    fun setEnableIpv6(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_enable_ipv6_key), enabled).apply()
    }

    @JvmStatic
    fun getUpdateCheckAppStartup(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_update_check_app_startup_key),
        context.resources.getBoolean(R.bool.pref_update_check_app_startup_def)
    )

    @JvmStatic
    fun setUpdateCheckAppStartup(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_update_check_app_startup_key), enabled).apply()
    }

    @JvmStatic
    fun getUpdateCheckAppDaily(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_update_check_app_daily_key),
        context.resources.getBoolean(R.bool.pref_update_check_app_daily_def)
    )

    @JvmStatic
    fun setUpdateCheckAppDaily(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_update_check_app_daily_key), enabled).apply()
    }

    @JvmStatic
    fun getIncludeBetaReleases(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_update_include_beta_releases_key),
        context.resources.getBoolean(R.bool.pref_update_include_beta_releases_def)
    )

    @JvmStatic
    fun setIncludeBetaReleases(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_update_include_beta_releases_key), enabled).apply()
    }

    @JvmStatic
    fun getUpdateCheckHostsDaily(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_update_check_hosts_daily_key),
        context.resources.getBoolean(R.bool.pref_update_check_hosts_daily_def)
    )

    @JvmStatic
    fun setUpdateCheckHostsDaily(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_update_check_hosts_daily_key), enabled).apply()
    }

    @JvmStatic
    fun getAutomaticUpdateDaily(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_automatic_update_daily_key),
        context.resources.getBoolean(R.bool.pref_automatic_update_daily_def)
    )

    @JvmStatic
    fun setAutomaticUpdateDaily(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_automatic_update_daily_key), enabled).apply()
    }

    @JvmStatic
    fun getUpdateOnlyOnWifi(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_update_only_on_wifi_key),
        context.resources.getBoolean(R.bool.pref_update_only_on_wifi_def)
    )

    @JvmStatic
    fun setUpdateOnlyOnWifi(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_update_only_on_wifi_key), enabled).apply()
    }

    @JvmStatic
    fun getRedirectionIpv4(context: Context): String = prefs(context).getString(
        context.getString(R.string.pref_redirection_ipv4_key),
        context.getString(R.string.pref_redirection_ipv4_def)
    ) ?: context.getString(R.string.pref_redirection_ipv4_def)

    @JvmStatic
    fun setRedirectionIpv4(context: Context, ip: String) {
        prefs(context).edit().putString(context.getString(R.string.pref_redirection_ipv4_key), ip).apply()
    }

    @JvmStatic
    fun getRedirectionIpv6(context: Context): String = prefs(context).getString(
        context.getString(R.string.pref_redirection_ipv6_key),
        context.getString(R.string.pref_redirection_ipv6_def)
    ) ?: context.getString(R.string.pref_redirection_ipv6_def)

    @JvmStatic
    fun setRedirectionIpv6(context: Context, ip: String) {
        prefs(context).edit().putString(context.getString(R.string.pref_redirection_ipv6_key), ip).apply()
    }

    @JvmStatic
    fun getAdBlockMethod(context: Context): AdBlockMethod = AdBlockMethod.fromCode(
        prefs(context).getInt(
            context.getString(R.string.pref_ad_block_method_key),
            context.resources.getInteger(R.integer.pref_ad_block_method_key_def)
        )
    )

    @JvmStatic
    fun setAbBlockMethod(context: Context, method: AdBlockMethod) {
        prefs(context).edit().putInt(context.getString(R.string.pref_ad_block_method_key), method.toCode()).apply()
    }

    @JvmStatic
    fun getVpnServiceStatus(context: Context): VpnStatus = VpnStatus.fromCode(
        prefs(context).getInt(
            context.getString(R.string.pref_vpn_service_status_key),
            context.resources.getInteger(R.integer.pref_vpn_service_status_def)
        )
    )

    @JvmStatic
    fun setVpnServiceStatus(context: Context, status: VpnStatus) {
        prefs(context).edit().putInt(context.getString(R.string.pref_vpn_service_status_key), status.toCode()).apply()
    }

    @JvmStatic
    fun getVpnStartedAt(context: Context): Long = prefs(context).getLong(VPN_STARTED_AT_KEY, 0L)

    @JvmStatic
    fun setVpnStartedAt(context: Context, startedAt: Long) {
        prefs(context).edit().putLong(VPN_STARTED_AT_KEY, startedAt).apply()
    }

    @JvmStatic
    fun getRootStartedAt(context: Context): Long = prefs(context).getLong(ROOT_STARTED_AT_KEY, 0L)

    @JvmStatic
    fun setRootStartedAt(context: Context, startedAt: Long) {
        prefs(context).edit().putLong(ROOT_STARTED_AT_KEY, startedAt).apply()
    }

    fun observeStartedAt(context: Context, method: AdBlockMethod): Flow<Long> = callbackFlow {
        val appContext = context.applicationContext
        val sharedPrefs = prefs(appContext)
        val key = when (method) {
            AdBlockMethod.VPN -> VPN_STARTED_AT_KEY
            AdBlockMethod.ROOT -> ROOT_STARTED_AT_KEY
            AdBlockMethod.UNDEFINED -> {
                trySend(0L)
                close()
                return@callbackFlow
            }
        }
        trySend(sharedPrefs.getLong(key, 0L))
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == null || changedKey == key) {
                trySend(sharedPrefs.getLong(key, 0L))
            }
        }
        sharedPrefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { sharedPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    @JvmStatic
    fun getVpnServiceOnBoot(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_vpn_service_on_boot_key),
        context.resources.getBoolean(R.bool.pref_vpn_service_on_boot_def)
    )

    @JvmStatic
    fun setVpnServiceOnBoot(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_vpn_service_on_boot_key), enabled).apply()
    }

    @JvmStatic
    fun getVpnWifiPauseEnabled(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_vpn_wifi_pause_key),
        context.resources.getBoolean(R.bool.pref_vpn_wifi_pause_def)
    )

    @JvmStatic
    fun setVpnWifiPauseEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_vpn_wifi_pause_key), enabled).apply()
    }

    @JvmStatic
    fun getVpnWifiPauseSsids(context: Context): String = prefs(context).getString(
        context.getString(R.string.pref_vpn_wifi_pause_ssids_key),
        ""
    ) ?: ""

    @JvmStatic
    fun setVpnWifiPauseSsids(context: Context, ssids: String) {
        prefs(context).edit().putString(context.getString(R.string.pref_vpn_wifi_pause_ssids_key), ssids).apply()
    }

    @JvmStatic
    fun getDiagnosticLogEnabled(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_diagnostic_log_key),
        context.resources.getBoolean(R.bool.pref_diagnostic_log_def)
    )

    @JvmStatic
    fun setDiagnosticLogEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_diagnostic_log_key), enabled).apply()
    }

    @JvmStatic
    fun getVpnWatchdogEnabled(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_vpn_watchdog_enabled_key),
        context.resources.getBoolean(R.bool.pref_vpn_watchdog_enabled_def)
    )

    @JvmStatic
    fun setVpnWatchdogEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_vpn_watchdog_enabled_key), enabled).apply()
    }

    @JvmStatic
    fun getDebugEnabled(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_enable_debug_key),
        context.resources.getBoolean(R.bool.pref_enable_debug_def)
    )

    @JvmStatic
    fun setDebugEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_enable_debug_key), enabled).apply()
    }

    @JvmStatic
    fun getTelemetryEnabled(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_enable_telemetry_key),
        context.resources.getBoolean(R.bool.pref_enable_telemetry_def)
    )

    @JvmStatic
    fun setTelemetryEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(context.getString(R.string.pref_enable_telemetry_key), enabled).apply()
    }

    @JvmStatic
    fun getDisplayTelemetryConsent(context: Context): Boolean = prefs(context).getBoolean(
        context.getString(R.string.pref_display_telemetry_consent_key),
        context.resources.getBoolean(R.bool.pref_display_telemetry_consent_def)
    )

    @JvmStatic
    fun setDisplayTelemetryConsent(context: Context, displayTelemetryConsent: Boolean) {
        prefs(context).edit()
            .putBoolean(context.getString(R.string.pref_display_telemetry_consent_key), displayTelemetryConsent)
            .apply()
    }

    @JvmStatic
    fun getVpnExcludedSystemApps(context: Context): String = prefs(context).getString(
        context.getString(R.string.pref_vpn_excluded_system_apps_key),
        context.getString(R.string.pref_vpn_excluded_system_apps_default)
    ) ?: context.getString(R.string.pref_vpn_excluded_system_apps_default)

    @JvmStatic
    fun setVpnExcludedSystemApps(context: Context, value: String) {
        prefs(context).edit().putString(context.getString(R.string.pref_vpn_excluded_system_apps_key), value).apply()
    }

    @JvmStatic
    fun getVpnDnsMode(context: Context): String = prefs(context).getString(
        context.getString(R.string.pref_vpn_dns_mode_key),
        context.getString(R.string.pref_vpn_dns_mode_default)
    ) ?: context.getString(R.string.pref_vpn_dns_mode_default)

    @JvmStatic
    fun setVpnDnsMode(context: Context, mode: String) {
        prefs(context).edit().putString(context.getString(R.string.pref_vpn_dns_mode_key), mode).apply()
    }

    @JvmStatic
    fun getVpnCustomDnsServers(context: Context): String = prefs(context).getString(
        context.getString(R.string.pref_vpn_custom_dns_key),
        context.getString(R.string.pref_vpn_custom_dns_default)
    ) ?: context.getString(R.string.pref_vpn_custom_dns_default)

    @JvmStatic
    fun setVpnCustomDnsServers(context: Context, servers: String) {
        prefs(context).edit().putString(context.getString(R.string.pref_vpn_custom_dns_key), servers).apply()
    }

    @JvmStatic
    fun getVpnDohUrl(context: Context): String = prefs(context).getString(
        context.getString(R.string.pref_vpn_doh_url_key),
        context.getString(R.string.pref_vpn_doh_url_default)
    ) ?: context.getString(R.string.pref_vpn_doh_url_default)

    @JvmStatic
    fun setVpnDohUrl(context: Context, url: String) {
        prefs(context).edit().putString(context.getString(R.string.pref_vpn_doh_url_key), url).apply()
    }

    @JvmStatic
    fun getVpnExcludedApps(context: Context): Set<String> = prefs(context).getStringSet(
        context.getString(R.string.pref_vpn_excluded_user_apps_key),
        emptySet()
    ) ?: emptySet()

    @JvmStatic
    fun setVpnExcludedApps(context: Context, excludedApplicationPackageNames: Set<String>) {
        prefs(context).edit()
            .putStringSet(
                context.getString(R.string.pref_vpn_excluded_user_apps_key),
                excludedApplicationPackageNames
            )
            .apply()
    }
}

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.adaway.ui.compose.prefs

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.material.color.DynamicColors
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.helper.BatteryOptimizationHelper
import org.adaway.helper.PreferenceHelper
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.model.backup.BackupExporter
import org.adaway.model.backup.BackupImporter
import org.adaway.model.error.HostErrorException
import org.adaway.model.source.SourceUpdateService
import org.adaway.model.update.ApkUpdateService
import org.adaway.ui.compose.theme.HapticsController
import org.adaway.ui.compose.theme.rememberMinatoHaptics
import org.adaway.util.Constants
import org.adaway.util.log.DiagnosticLog
import org.adaway.vpn.VpnServiceControls
import org.adaway.vpn.WifiPauseTracker
import org.adaway.vpn.dns.DnsServerMapper
import org.adaway.vpn.dns.DohClient
import org.adaway.vpn.dns.NativeDns
import timber.log.Timber
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrefsMainScreen(
    onBack: () -> Unit,
    onNavigateVpn: () -> Unit,
    onNavigateRoot: () -> Unit,
    onNavigateUpdate: () -> Unit,
    onNavigateBackup: () -> Unit,
    onThemeChanged: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()

    var darkThemeModeKey by remember { mutableStateOf(PreferenceHelper.getDarkThemeModeKey(context)) }
    var dynamicColors by remember { mutableStateOf(PreferenceHelper.getDynamicColors(context)) }
    var hapticFeedbackEnabled by remember { mutableStateOf(PreferenceHelper.getHapticFeedback(context)) }
    var adBlockMethod by remember { mutableStateOf(PreferenceHelper.getAdBlockMethod(context)) }
    var debugEnabled by remember { mutableStateOf(PreferenceHelper.getDebugEnabled(context)) }
    var diagnosticLogEnabled by remember { mutableStateOf(PreferenceHelper.getDiagnosticLogEnabled(context)) }
    var diagnosticLogSize by remember { mutableLongStateOf(DiagnosticLog.getSize(appContext)) }

    var showDarkThemeDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showMethodDialog by remember { mutableStateOf(false) }
    var showDiagnosticShareDialog by remember { mutableStateOf(false) }
    var switchingTarget by remember { mutableStateOf<AdBlockMethod?>(null) }
    var showRootMissingDialog by remember { mutableStateOf(false) }

    val darkThemeLabels = stringArrayResource(R.array.pref_dark_theme_modes)
    val darkThemeValues = stringArrayResource(R.array.pref_dark_theme_mode_entry_values)
    val languageTags = stringArrayResource(R.array.app_languages)
    val systemLanguageLabel = stringResource(R.string.pref_language_system)

    val languageEntries = remember(languageTags, systemLanguageLabel) {
        buildList {
            add(null to systemLanguageLabel)
            for (tag in languageTags) {
                val locale = Locale.forLanguageTag(tag)
                val display = locale.getDisplayName(locale)
                val label = if (display.isEmpty()) {
                    tag
                } else {
                    display.replaceFirstChar { ch -> ch.titlecase(locale) }
                }
                add(tag to label)
            }
        }
    }

    val currentLocaleTag = remember {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) null else locales[0]?.toLanguageTag()
    }
    val selectedLanguageIndex = remember(languageEntries, currentLocaleTag) {
        if (currentLocaleTag == null) {
            0
        } else {
            val exact = languageEntries.indexOfFirst { (tag, _) ->
                tag != null && tag.equals(currentLocaleTag, ignoreCase = true)
            }
            if (exact >= 0) {
                exact
            } else {
                val currentLang = Locale.forLanguageTag(currentLocaleTag).language
                val byLang = languageEntries.indexOfFirst { (tag, _) ->
                    tag != null && Locale.forLanguageTag(tag).language == currentLang
                }
                if (byLang >= 0) byLang else 0
            }
        }
    }

    fun performMethodSwitch(target: AdBlockMethod) {
        switchingTarget = target
        scope.launch {
            withContext(Dispatchers.IO) {
                val app = appContext as AdAwayApplication
                val previous = app.adBlockModel
                val wasApplied = previous.isAppliedNow || previous.isPaused
                try {
                    previous.resume()
                    if (wasApplied) {
                        previous.revert()
                    }
                } catch (e: HostErrorException) {
                    Timber.w(e, "Failed to disable previous ad blocking method.")
                }
                if (previous.method == AdBlockMethod.ROOT) {
                    previous.isRecordingLogs = false
                }
                PreferenceHelper.setAbBlockMethod(appContext, target)
                val next = app.adBlockModel
                try {
                    if (wasApplied) {
                        next.apply()
                    }
                } catch (e: HostErrorException) {
                    Timber.w(e, "Failed to enable new ad blocking method.")
                }
            }
            adBlockMethod = target
            switchingTarget = null
            val methodName = context.getString(
                if (target == AdBlockMethod.ROOT) R.string.home_method_root else R.string.home_method_vpn
            )
            Toast.makeText(
                context,
                context.getString(R.string.pref_ad_block_method_switched, methodName),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val prepareVpnLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            performMethodSwitch(AdBlockMethod.VPN)
        }
    }

    fun requestMethodSwitch(target: AdBlockMethod) {
        if (target == adBlockMethod) return
        if (target == AdBlockMethod.VPN) {
            val prepareIntent = VpnService.prepare(context)
            if (prepareIntent != null) {
                prepareVpnLauncher.launch(prepareIntent)
            } else {
                performMethodSwitch(AdBlockMethod.VPN)
            }
        } else if (target == AdBlockMethod.ROOT) {
            switchingTarget = AdBlockMethod.ROOT
            scope.launch {
                val rooted = withContext(Dispatchers.IO) {
                    Shell.getShell()
                    Shell.isAppGrantedRoot() == true
                }
                if (rooted) {
                    performMethodSwitch(AdBlockMethod.ROOT)
                } else {
                    switchingTarget = null
                    showRootMissingDialog = true
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pref_main_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.welcome_back_button)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            SectionHeader(stringResource(R.string.pref_general_category))

            val currentThemeLabel = darkThemeValues.indexOf(darkThemeModeKey)
                .takeIf { it in darkThemeLabels.indices }
                ?.let { darkThemeLabels[it] }
                ?: darkThemeLabels.lastOrNull().orEmpty()

            PreferenceRow(
                title = stringResource(R.string.pref_dark_theme),
                summary = currentThemeLabel,
                onClick = { showDarkThemeDialog = true }
            )

            if (DynamicColors.isDynamicColorAvailable()) {
                PreferenceSwitchRow(
                    title = stringResource(R.string.pref_dynamic_colors),
                    summary = stringResource(R.string.pref_dynamic_colors_summary),
                    checked = dynamicColors,
                    onCheckedChange = { enabled ->
                        dynamicColors = enabled
                        PreferenceHelper.setDynamicColors(context, enabled)
                        onThemeChanged()
                    }
                )
            }

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_haptic_feedback),
                summary = stringResource(R.string.pref_haptic_feedback_summary),
                checked = hapticFeedbackEnabled,
                onCheckedChange = { enabled ->
                    hapticFeedbackEnabled = enabled
                    HapticsController.setEnabled(context, enabled)
                }
            )

            PreferenceRow(
                title = stringResource(R.string.pref_language),
                summary = languageEntries[selectedLanguageIndex].second,
                onClick = { showLanguageDialog = true }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.pref_ad_block_category))

            val currentMethodLabel = when (adBlockMethod) {
                AdBlockMethod.ROOT -> stringResource(R.string.home_method_root)
                AdBlockMethod.VPN -> stringResource(R.string.home_method_vpn)
                AdBlockMethod.UNDEFINED -> stringResource(R.string.home_method_none)
            }

            PreferenceRow(
                title = stringResource(R.string.pref_ad_block_method),
                summary = currentMethodLabel,
                onClick = { showMethodDialog = true }
            )

            PreferenceNavigationRow(
                title = stringResource(R.string.pref_vpn_ad_blocker_configuration),
                enabled = adBlockMethod == AdBlockMethod.VPN,
                onClick = onNavigateVpn
            )

            PreferenceNavigationRow(
                title = stringResource(R.string.pref_root_ad_blocker_configuration),
                enabled = adBlockMethod == AdBlockMethod.ROOT,
                onClick = onNavigateRoot
            )

            PreferenceNavigationRow(
                title = stringResource(R.string.pref_update_configuration),
                onClick = onNavigateUpdate
            )

            PreferenceNavigationRow(
                title = stringResource(R.string.pref_backup_restore),
                onClick = onNavigateBackup
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.pref_debug_category))

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_enable_debug),
                summary = stringResource(R.string.pref_enable_debug_summary),
                checked = debugEnabled,
                onCheckedChange = { enabled ->
                    debugEnabled = enabled
                    PreferenceHelper.setDebugEnabled(context, enabled)
                }
            )

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_diagnostic_log),
                summary = stringResource(R.string.pref_diagnostic_log_summary),
                checked = diagnosticLogEnabled,
                onCheckedChange = { enabled ->
                    diagnosticLogEnabled = enabled
                    PreferenceHelper.setDiagnosticLogEnabled(context, enabled)
                    DiagnosticLog.setEnabled(appContext, enabled)
                    diagnosticLogSize = DiagnosticLog.getSize(appContext)
                }
            )

            PreferenceRow(
                title = stringResource(R.string.pref_diagnostic_log_share),
                summary = stringResource(
                    R.string.pref_diagnostic_log_share_summary,
                    Formatter.formatShortFileSize(context, diagnosticLogSize)
                ),
                onClick = {
                    diagnosticLogSize = DiagnosticLog.getSize(appContext)
                    showDiagnosticShareDialog = true
                }
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showDarkThemeDialog) {
        RadioSelectionDialog(
            title = stringResource(R.string.pref_dark_theme),
            options = darkThemeValues.indices.map { idx ->
                darkThemeValues[idx] to darkThemeLabels[idx]
            },
            selectedValue = darkThemeModeKey,
            onSelect = { selected ->
                darkThemeModeKey = selected
                PreferenceHelper.setDarkThemeModeKey(context, selected)
                AppCompatDelegate.setDefaultNightMode(PreferenceHelper.getDarkThemeMode(context))
                onThemeChanged()
                showDarkThemeDialog = false
            },
            onDismiss = { showDarkThemeDialog = false }
        )
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.pref_language)) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                    items(languageEntries.indices.toList()) { index ->
                        val (tag, label) = languageEntries[index]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showLanguageDialog = false
                                    AppCompatDelegate.setApplicationLocales(
                                        if (tag == null) {
                                            LocaleListCompat.getEmptyLocaleList()
                                        } else {
                                            LocaleListCompat.forLanguageTags(tag)
                                        }
                                    )
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = index == selectedLanguageIndex,
                                onClick = {
                                    showLanguageDialog = false
                                    AppCompatDelegate.setApplicationLocales(
                                        if (tag == null) {
                                            LocaleListCompat.getEmptyLocaleList()
                                        } else {
                                            LocaleListCompat.forLanguageTags(tag)
                                        }
                                    )
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.button_cancel))
                }
            }
        )
    }

    if (showMethodDialog) {
        RadioSelectionDialog(
            title = stringResource(R.string.pref_ad_block_method),
            options = listOf(
                AdBlockMethod.ROOT to stringResource(R.string.home_method_root),
                AdBlockMethod.VPN to stringResource(R.string.home_method_vpn)
            ),
            selectedValue = adBlockMethod,
            onSelect = { target ->
                showMethodDialog = false
                requestMethodSwitch(target)
            },
            onDismiss = { showMethodDialog = false }
        )
    }

    switchingTarget?.let { target ->
        AlertDialog(
            onDismissRequest = {},
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ContainedLoadingIndicator()
                    Text(
                        text = stringResource(
                            R.string.pref_ad_block_method_switching,
                            stringResource(
                                if (target == AdBlockMethod.ROOT) {
                                    R.string.home_method_root
                                } else {
                                    R.string.home_method_vpn
                                }
                            )
                        ),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            },
            confirmButton = {}
        )
    }

    if (showRootMissingDialog) {
        AlertDialog(
            onDismissRequest = { showRootMissingDialog = false },
            title = { Text(stringResource(R.string.welcome_root_missing_title)) },
            text = { Text(stringResource(R.string.welcome_root_missile_description)) },
            confirmButton = {
                TextButton(onClick = { showRootMissingDialog = false }) {
                    Text(stringResource(R.string.button_close))
                }
            }
        )
    }

    if (showDiagnosticShareDialog) {
        AlertDialog(
            onDismissRequest = { showDiagnosticShareDialog = false },
            title = { Text(stringResource(R.string.pref_diagnostic_log_share)) },
            text = { Text(stringResource(R.string.pref_diagnostic_log_share_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiagnosticShareDialog = false
                        scope.launch {
                            val shareIntent = withContext(Dispatchers.IO) {
                                try {
                                    DiagnosticLog.createShareIntent(appContext)
                                } catch (e: IOException) {
                                    Timber.w(e, "Failed to export the diagnostic log.")
                                    null
                                }
                            }
                            if (shareIntent == null) {
                                Toast.makeText(
                                    context,
                                    R.string.pref_diagnostic_log_empty,
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                context.startActivity(shareIntent)
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.pref_diagnostic_log_share_button))
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showDiagnosticShareDialog = false
                            DiagnosticLog.clear(appContext)
                            diagnosticLogSize = 0L
                        }
                    ) {
                        Text(stringResource(R.string.pref_diagnostic_log_clear))
                    }
                    TextButton(onClick = { showDiagnosticShareDialog = false }) {
                        Text(stringResource(R.string.button_cancel))
                    }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrefsVpnScreen(
    onBack: () -> Unit,
    onNavigateExcludedApps: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current

    var startOnBoot by remember { mutableStateOf(PreferenceHelper.getVpnServiceOnBoot(context)) }
    var watchdogEnabled by remember { mutableStateOf(PreferenceHelper.getVpnWatchdogEnabled(context)) }
    var enableIpv6 by remember { mutableStateOf(PreferenceHelper.getEnableIpv6(context)) }
    var dnsMode by remember { mutableStateOf(PreferenceHelper.getVpnDnsMode(context)) }
    var customDns by remember { mutableStateOf(PreferenceHelper.getVpnCustomDnsServers(context)) }
    var dohUrl by remember { mutableStateOf(PreferenceHelper.getVpnDohUrl(context)) }
    var wifiPauseEnabled by remember { mutableStateOf(PreferenceHelper.getVpnWifiPauseEnabled(context)) }
    var wifiPauseSsids by remember { mutableStateOf(PreferenceHelper.getVpnWifiPauseSsids(context)) }
    var excludedSystemApps by remember { mutableStateOf(PreferenceHelper.getVpnExcludedSystemApps(context)) }
    var excludedUserAppCount by remember { mutableStateOf(PreferenceHelper.getVpnExcludedApps(context).size) }

    var hasLocationPermission by remember { mutableStateOf(WifiPauseTracker.hasPermission(context)) }
    var hasBackgroundLocation by remember {
        mutableStateOf(
            context.checkSelfPermission(ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }
    var isLocationEnabled by remember { mutableStateOf(isDeviceLocationEnabled(context)) }
    var ignoringBatteryOpt by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }

    var showDnsModeDialog by remember { mutableStateOf(false) }
    var showCustomDnsDialog by remember { mutableStateOf(false) }
    var showDohUrlDialog by remember { mutableStateOf(false) }
    var showWifiSsidsDialog by remember { mutableStateOf(false) }
    var showExcludedSystemAppsDialog by remember { mutableStateOf(false) }
    var showLocationPermissionDialog by remember { mutableStateOf(false) }
    var showBackgroundLocationDialog by remember { mutableStateOf(false) }

    fun refreshSystemStates() {
        hasLocationPermission = WifiPauseTracker.hasPermission(context)
        hasBackgroundLocation =
            context.checkSelfPermission(ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        isLocationEnabled = isDeviceLocationEnabled(context)
        ignoringBatteryOpt = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
        excludedUserAppCount = PreferenceHelper.getVpnExcludedApps(context).size
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshSystemStates()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        refreshSystemStates()
        VpnServiceControls.restart(appContext)
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshSystemStates()
        if (WifiPauseTracker.hasPermission(context) &&
            context.checkSelfPermission(ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            showBackgroundLocationDialog = true
        }
        VpnServiceControls.restart(appContext)
    }

    val dnsModeEntries = stringArrayResource(R.array.pref_vpn_dns_mode_entries)
    val dnsModeValues = stringArrayResource(R.array.pref_vpn_dns_mode_values)
    val excludedSysEntries = stringArrayResource(R.array.pref_vpn_excluded_system_apps_entries)
    val excludedSysValues = stringArrayResource(R.array.pref_vpn_excluded_system_apps_values)

    val wifiPauseSummary = when {
        !wifiPauseEnabled -> stringResource(R.string.pref_vpn_wifi_pause_summary)
        !hasLocationPermission -> stringResource(R.string.pref_vpn_wifi_pause_missing_permission)
        !hasBackgroundLocation -> stringResource(R.string.pref_vpn_wifi_pause_missing_background)
        !isLocationEnabled -> stringResource(R.string.pref_vpn_wifi_pause_location_off)
        else -> stringResource(R.string.pref_vpn_wifi_pause_summary)
    }

    val parsedSsids = remember(wifiPauseSsids) { WifiPauseTracker.parseSsids(wifiPauseSsids) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pref_vpn_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.welcome_back_button)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            PreferenceSwitchRow(
                title = stringResource(R.string.pref_vpn_service_on_boot),
                checked = startOnBoot,
                onCheckedChange = { enabled ->
                    startOnBoot = enabled
                    PreferenceHelper.setVpnServiceOnBoot(context, enabled)
                }
            )

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_vpn_service_monitor),
                summary = stringResource(R.string.pref_vpn_service_monitor_description),
                checked = watchdogEnabled,
                onCheckedChange = { enabled ->
                    watchdogEnabled = enabled
                    PreferenceHelper.setVpnWatchdogEnabled(context, enabled)
                    VpnServiceControls.restart(appContext)
                }
            )

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_enable_ipv6),
                checked = enableIpv6,
                onCheckedChange = { enabled ->
                    enableIpv6 = enabled
                    PreferenceHelper.setEnableIpv6(context, enabled)
                    VpnServiceControls.restart(appContext)
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.pref_vpn_dns_category))

            val currentDnsModeLabel = dnsModeValues.indexOf(dnsMode)
                .takeIf { it in dnsModeEntries.indices }
                ?.let { dnsModeEntries[it] }
                ?: dnsMode

            PreferenceRow(
                title = stringResource(R.string.pref_vpn_dns_mode),
                summary = currentDnsModeLabel,
                onClick = { showDnsModeDialog = true }
            )

            if (dnsMode == "custom") {
                PreferenceRow(
                    title = stringResource(R.string.pref_vpn_custom_dns),
                    summary = customDns,
                    onClick = { showCustomDnsDialog = true }
                )
            }

            if (dnsMode == "doh") {
                PreferenceRow(
                    title = stringResource(R.string.pref_vpn_doh_url),
                    summary = dohUrl,
                    onClick = { showDohUrlDialog = true }
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.pref_vpn_wifi_pause_category))

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_vpn_wifi_pause),
                summary = wifiPauseSummary,
                checked = wifiPauseEnabled,
                onCheckedChange = { enabled ->
                    wifiPauseEnabled = enabled
                    PreferenceHelper.setVpnWifiPauseEnabled(context, enabled)
                    if (enabled) {
                        if (!WifiPauseTracker.hasPermission(context)) {
                            showLocationPermissionDialog = true
                        } else if (
                            context.checkSelfPermission(ACCESS_BACKGROUND_LOCATION) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            showBackgroundLocationDialog = true
                        }
                    }
                    VpnServiceControls.restart(appContext)
                }
            )

            PreferenceRow(
                title = stringResource(R.string.pref_vpn_wifi_pause_ssids),
                summary = if (parsedSsids.isEmpty()) {
                    stringResource(R.string.pref_vpn_wifi_pause_ssids_none)
                } else {
                    parsedSsids.joinToString(", ")
                },
                onClick = { showWifiSsidsDialog = true }
            )

            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                FilledTonalButton(
                    onClick = {
                        if (!WifiPauseTracker.hasPermission(context)) {
                            showLocationPermissionDialog = true
                            return@FilledTonalButton
                        }
                        val ssid = WifiPauseTracker.getCurrentSsid(context)
                        if (ssid == null) {
                            Toast.makeText(
                                context,
                                R.string.pref_vpn_wifi_pause_add_failed,
                                Toast.LENGTH_LONG
                            ).show()
                            return@FilledTonalButton
                        }
                        val updated = LinkedHashSet(WifiPauseTracker.parseSsids(wifiPauseSsids))
                        updated.add(ssid)
                        val serialized = updated.joinToString("\n")
                        wifiPauseSsids = serialized
                        PreferenceHelper.setVpnWifiPauseSsids(context, serialized)
                        Toast.makeText(
                            context,
                            context.getString(R.string.pref_vpn_wifi_pause_added, ssid),
                            Toast.LENGTH_SHORT
                        ).show()
                        VpnServiceControls.restart(appContext)
                    }
                ) {
                    Text(stringResource(R.string.pref_vpn_wifi_pause_add))
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.pref_vpn_excluded_apps))

            val currentExcludedSysLabel = excludedSysValues.indexOf(excludedSystemApps)
                .takeIf { it in excludedSysEntries.indices }
                ?.let { excludedSysEntries[it] }
                ?: excludedSystemApps

            PreferenceRow(
                title = stringResource(R.string.pref_vpn_exclude_system_apps),
                summary = currentExcludedSysLabel,
                onClick = { showExcludedSystemAppsDialog = true }
            )

            PreferenceNavigationRow(
                title = stringResource(R.string.pref_vpn_exclude_user_apps),
                summary = if (excludedUserAppCount > 0) {
                    "$excludedUserAppCount"
                } else {
                    stringResource(R.string.pref_vpn_excluded_apps_description)
                },
                onClick = onNavigateExcludedApps
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.pref_background_category))

            PreferenceRow(
                title = stringResource(R.string.pref_battery_optimization),
                summary = stringResource(
                    if (ignoringBatteryOpt) {
                        R.string.pref_battery_optimization_off
                    } else {
                        R.string.pref_battery_optimization_on
                    }
                ),
                onClick = {
                    if (ignoringBatteryOpt) {
                        BatteryOptimizationHelper.openAppDetails(context)
                    } else {
                        BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context)
                    }
                }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!ignoringBatteryOpt) {
                    FilledTonalButton(
                        onClick = {
                            BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context)
                        }
                    ) {
                        Text(stringResource(R.string.welcome_battery_button))
                    }
                }
                FilledTonalButton(
                    onClick = { BatteryOptimizationHelper.openAppDetails(context) }
                ) {
                    Text(stringResource(R.string.pref_background_restrictions))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showDnsModeDialog) {
        RadioSelectionDialog(
            title = stringResource(R.string.pref_vpn_dns_mode),
            options = dnsModeValues.indices.map { idx ->
                dnsModeValues[idx] to dnsModeEntries[idx]
            },
            selectedValue = dnsMode,
            onSelect = { selected ->
                dnsMode = selected
                PreferenceHelper.setVpnDnsMode(context, selected)
                VpnServiceControls.restart(appContext)
                showDnsModeDialog = false
            },
            onDismiss = { showDnsModeDialog = false }
        )
    }

    if (showCustomDnsDialog) {
        TextInputDialog(
            title = stringResource(R.string.pref_vpn_custom_dns),
            supportingText = stringResource(R.string.pref_vpn_custom_dns_description),
            initialValue = customDns,
            validate = { input ->
                try {
                    val parsed = DnsServerMapper.parseDnsServers(input)
                    if (parsed.isEmpty()) {
                        context.getString(R.string.pref_vpn_custom_dns_invalid, input)
                    } else {
                        null
                    }
                } catch (e: IllegalArgumentException) {
                    context.getString(R.string.pref_vpn_custom_dns_invalid, e.message ?: input)
                }
            },
            onConfirm = { validValue ->
                val trimmed = validValue.trim()
                customDns = trimmed
                PreferenceHelper.setVpnCustomDnsServers(context, trimmed)
                VpnServiceControls.restart(appContext)
                showCustomDnsDialog = false
            },
            onDismiss = { showCustomDnsDialog = false }
        )
    }

    if (showDohUrlDialog) {
        TextInputDialog(
            title = stringResource(R.string.pref_vpn_doh_url),
            initialValue = dohUrl,
            validate = { input ->
                if (DohClient.parseUrl(input) == null) {
                    context.getString(R.string.pref_vpn_doh_url_invalid)
                } else {
                    null
                }
            },
            onConfirm = { validValue ->
                val trimmed = validValue.trim()
                dohUrl = trimmed
                PreferenceHelper.setVpnDohUrl(context, trimmed)
                VpnServiceControls.restart(appContext)
                showDohUrlDialog = false
            },
            onDismiss = { showDohUrlDialog = false }
        )
    }

    if (showWifiSsidsDialog) {
        val initialLines = remember(wifiPauseSsids) {
            WifiPauseTracker.parseSsids(wifiPauseSsids).joinToString("\n")
        }
        TextInputDialog(
            title = stringResource(R.string.pref_vpn_wifi_pause_ssids),
            supportingText = stringResource(R.string.pref_vpn_wifi_pause_ssids_description),
            initialValue = initialLines,
            singleLine = false,
            minLines = 3,
            validate = { null },
            onConfirm = { newValue ->
                val normalized = WifiPauseTracker.parseSsids(newValue).joinToString("\n")
                wifiPauseSsids = normalized
                PreferenceHelper.setVpnWifiPauseSsids(context, normalized)
                VpnServiceControls.restart(appContext)
                showWifiSsidsDialog = false
            },
            onDismiss = { showWifiSsidsDialog = false }
        )
    }

    if (showExcludedSystemAppsDialog) {
        RadioSelectionDialog(
            title = stringResource(R.string.pref_vpn_exclude_system_apps),
            options = excludedSysValues.indices.map { idx ->
                excludedSysValues[idx] to excludedSysEntries[idx]
            },
            selectedValue = excludedSystemApps,
            onSelect = { selected ->
                excludedSystemApps = selected
                PreferenceHelper.setVpnExcludedSystemApps(context, selected)
                VpnServiceControls.restart(appContext)
                showExcludedSystemAppsDialog = false
            },
            onDismiss = { showExcludedSystemAppsDialog = false }
        )
    }

    if (showLocationPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showLocationPermissionDialog = false },
            title = { Text(stringResource(R.string.pref_vpn_wifi_pause_permission_title)) },
            text = { Text(stringResource(R.string.pref_vpn_wifi_pause_permission_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLocationPermissionDialog = false
                        locationPermissionLauncher.launch(
                            arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
                        )
                    }
                ) {
                    Text(stringResource(R.string.pref_vpn_wifi_pause_permission_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLocationPermissionDialog = false }) {
                    Text(stringResource(R.string.button_cancel))
                }
            }
        )
    }

    if (showBackgroundLocationDialog) {
        AlertDialog(
            onDismissRequest = { showBackgroundLocationDialog = false },
            title = { Text(stringResource(R.string.pref_vpn_wifi_pause_background_title)) },
            text = { Text(stringResource(R.string.pref_vpn_wifi_pause_background_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBackgroundLocationDialog = false
                        backgroundLocationLauncher.launch(ACCESS_BACKGROUND_LOCATION)
                    }
                ) {
                    Text(stringResource(R.string.pref_vpn_wifi_pause_permission_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackgroundLocationDialog = false }) {
                    Text(stringResource(R.string.button_cancel))
                }
            }
        )
    }
}

private data class InstalledUserApp(
    val label: String,
    val packageName: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrefsExcludedAppsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext

    var apps by remember { mutableStateOf<List<InstalledUserApp>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var excludedPackages by remember {
        mutableStateOf(PreferenceHelper.getVpnExcludedApps(context).toSet())
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val selfPackage = context.packageName
            pm.getInstalledApplications(0)
                .asSequence()
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .filter { it.packageName != selfPackage }
                .map { info ->
                    InstalledUserApp(
                        label = pm.getApplicationLabel(info).toString(),
                        packageName = info.packageName
                    )
                }
                .sortedBy { it.label.lowercase(Locale.getDefault()) }
                .toList()
        }
        apps = loaded
        isLoading = false
    }

    fun updateExcluded(newSet: Set<String>) {
        excludedPackages = newSet
        PreferenceHelper.setVpnExcludedApps(context, newSet)
        VpnServiceControls.restart(appContext)
    }

    val filteredApps = remember(apps, searchQuery) {
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            apps
        } else {
            apps.filter {
                it.label.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pref_vpn_exclude_user_apps_activity)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.welcome_back_button)
                        )
                    }
                },
                actions = {
                    IconButton(
                        enabled = !isLoading && apps.isNotEmpty(),
                        onClick = { updateExcluded(apps.map { it.packageName }.toSet()) }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SelectAll,
                            contentDescription = stringResource(R.string.pref_vpn_exclude_user_apps_select_all)
                        )
                    }
                    IconButton(
                        enabled = !isLoading && excludedPackages.isNotEmpty(),
                        onClick = { updateExcluded(emptySet()) }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Deselect,
                            contentDescription = stringResource(R.string.pref_vpn_exclude_user_apps_deselect_all)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = null)
                        }
                    }
                },
                placeholder = { Text(stringResource(R.string.pref_vpn_excluded_apps)) }
            )

            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    ContainedLoadingIndicator()
                }
            } else {
                val haptics = rememberMinatoHaptics()
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val isExcluded = app.packageName in excludedPackages
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = app.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = app.packageName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingContent = {
                                Checkbox(
                                    checked = isExcluded,
                                    onCheckedChange = { checked ->
                                        haptics.toggle(checked)
                                        val updated = if (checked) {
                                            excludedPackages + app.packageName
                                        } else {
                                            excludedPackages - app.packageName
                                        }
                                        updateExcluded(updated)
                                    }
                                )
                            },
                            modifier = Modifier.clickable {
                                haptics.toggle(!isExcluded)
                                val updated = if (isExcluded) {
                                    excludedPackages - app.packageName
                                } else {
                                    excludedPackages + app.packageName
                                }
                                updateExcluded(updated)
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrefsRootScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var redirectionIpv4 by remember { mutableStateOf(PreferenceHelper.getRedirectionIpv4(context)) }
    var enableIpv6 by remember { mutableStateOf(PreferenceHelper.getEnableIpv6(context)) }
    var redirectionIpv6 by remember { mutableStateOf(PreferenceHelper.getRedirectionIpv6(context)) }

    var showIpv4Dialog by remember { mutableStateOf(false) }
    var showIpv6Dialog by remember { mutableStateOf(false) }

    var loadingHosts by remember { mutableStateOf(false) }
    var hostsPreview by remember { mutableStateOf<Pair<String, String>?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pref_root_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.welcome_back_button)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            SectionHeader(stringResource(R.string.pref_hosts_redirection))

            PreferenceRow(
                title = stringResource(R.string.pref_redirection_ipv4),
                summary = redirectionIpv4,
                onClick = { showIpv4Dialog = true }
            )

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_enable_ipv6),
                checked = enableIpv6,
                onCheckedChange = { enabled ->
                    enableIpv6 = enabled
                    PreferenceHelper.setEnableIpv6(context, enabled)
                }
            )

            PreferenceRow(
                title = stringResource(R.string.pref_redirection_ipv6),
                summary = redirectionIpv6,
                enabled = enableIpv6,
                onClick = { showIpv6Dialog = true }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.pref_hosts_installation))

            PreferenceRow(
                title = stringResource(R.string.pref_root_open_hosts),
                summary = Constants.ANDROID_SYSTEM_ETC_HOSTS,
                enabled = !loadingHosts,
                onClick = {
                    loadingHosts = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            val lines = Shell.cmd("wc -l < ${Constants.ANDROID_SYSTEM_ETC_HOSTS}").exec()
                            val head = Shell.cmd("head -n 500 ${Constants.ANDROID_SYSTEM_ETC_HOSTS}").exec()
                            val count = if (lines.isSuccess && lines.out.isNotEmpty()) {
                                lines.out[0].trim()
                            } else {
                                "?"
                            }
                            count to head.out.joinToString("\n")
                        }
                        loadingHosts = false
                        hostsPreview = result
                    }
                }
            )

            if (loadingHosts) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LoadingIndicator(modifier = Modifier.height(24.dp).width(24.dp))
                    Text(
                        text = stringResource(R.string.hosts_content),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showIpv4Dialog) {
        TextInputDialog(
            title = stringResource(R.string.pref_redirection_ipv4),
            initialValue = redirectionIpv4,
            validate = { input ->
                val address = NativeDns.parseInetAddress(input)
                if (address is Inet4Address) null else context.getString(R.string.pref_redirection_invalid)
            },
            onConfirm = { validValue ->
                val trimmed = validValue.trim()
                redirectionIpv4 = trimmed
                PreferenceHelper.setRedirectionIpv4(context, trimmed)
                showIpv4Dialog = false
            },
            onDismiss = { showIpv4Dialog = false }
        )
    }

    if (showIpv6Dialog) {
        TextInputDialog(
            title = stringResource(R.string.pref_redirection_ipv6),
            initialValue = redirectionIpv6,
            validate = { input ->
                val address = NativeDns.parseInetAddress(input)
                if (address is Inet6Address) null else context.getString(R.string.pref_redirection_invalid)
            },
            onConfirm = { validValue ->
                val trimmed = validValue.trim()
                redirectionIpv6 = trimmed
                PreferenceHelper.setRedirectionIpv6(context, trimmed)
                showIpv6Dialog = false
            },
            onDismiss = { showIpv6Dialog = false }
        )
    }

    hostsPreview?.let { (lineCount, content) ->
        AlertDialog(
            onDismissRequest = { hostsPreview = null },
            title = { Text(Constants.ANDROID_SYSTEM_ETC_HOSTS) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.pref_root_hosts_lines, lineCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        SelectionContainer {
                            Text(
                                text = content,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace
                                )
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { hostsPreview = null }) {
                    Text(stringResource(R.string.button_close))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrefsUpdateScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current

    var checkAppStartup by remember { mutableStateOf(PreferenceHelper.getUpdateCheckAppStartup(context)) }
    var checkAppDaily by remember { mutableStateOf(PreferenceHelper.getUpdateCheckAppDaily(context)) }
    var includeBeta by remember { mutableStateOf(PreferenceHelper.getIncludeBetaReleases(context)) }
    var checkHostsDaily by remember { mutableStateOf(PreferenceHelper.getUpdateCheckHostsDaily(context)) }
    var automaticHostsDaily by remember { mutableStateOf(PreferenceHelper.getAutomaticUpdateDaily(context)) }
    var updateOnlyOnWifi by remember { mutableStateOf(PreferenceHelper.getUpdateOnlyOnWifi(context)) }

    var notificationsDisabled by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsDisabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pref_update_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.welcome_back_button)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            if (notificationsDisabled) {
                PreferenceRow(
                    title = stringResource(R.string.pref_update_enable_notifications),
                    summary = stringResource(R.string.pref_update_enable_notifications_summary),
                    onClick = {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        context.startActivity(intent)
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            }

            SectionHeader(stringResource(R.string.pref_update_app_category))

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_update_check_app_startup),
                checked = checkAppStartup,
                onCheckedChange = { enabled ->
                    checkAppStartup = enabled
                    PreferenceHelper.setUpdateCheckAppStartup(context, enabled)
                }
            )

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_update_check_app_daily),
                checked = checkAppDaily,
                onCheckedChange = { enabled ->
                    checkAppDaily = enabled
                    PreferenceHelper.setUpdateCheckAppDaily(context, enabled)
                    ApkUpdateService.syncPreferences(appContext)
                }
            )

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_update_include_beta_releases),
                checked = includeBeta,
                onCheckedChange = { enabled ->
                    includeBeta = enabled
                    PreferenceHelper.setIncludeBetaReleases(context, enabled)
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.pref_update_hosts_category))

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_update_check_hosts_daily),
                checked = checkHostsDaily,
                onCheckedChange = { enabled ->
                    checkHostsDaily = enabled
                    PreferenceHelper.setUpdateCheckHostsDaily(context, enabled)
                    SourceUpdateService.syncPreferences(appContext)
                }
            )

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_update_sync_on_update),
                checked = automaticHostsDaily,
                onCheckedChange = { enabled ->
                    automaticHostsDaily = enabled
                    PreferenceHelper.setAutomaticUpdateDaily(context, enabled)
                }
            )

            PreferenceSwitchRow(
                title = stringResource(R.string.pref_update_sync_unmetered_only),
                checked = updateOnlyOnWifi,
                onCheckedChange = { enabled ->
                    updateOnlyOnWifi = enabled
                    PreferenceHelper.setUpdateOnlyOnWifi(context, enabled)
                    if (checkHostsDaily) {
                        SourceUpdateService.enable(appContext, enabled)
                    } else {
                        SourceUpdateService.syncPreferences(appContext)
                    }
                }
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrefsBackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                BackupExporter.exportToBackup(appContext, uri)
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                BackupImporter.importFromBackup(appContext, uri)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pref_backup_restore_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.welcome_back_button)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            PreferenceRow(
                title = stringResource(R.string.pref_backup),
                summary = stringResource(R.string.pref_backup_summary),
                onClick = { exportLauncher.launch("adaway-backup.json") }
            )

            PreferenceRow(
                title = stringResource(R.string.pref_restore),
                summary = stringResource(R.string.pref_restore_summary),
                onClick = { importLauncher.launch(arrayOf("application/json")) }
            )
        }
    }
}

private fun isDeviceLocationEnabled(context: Context): Boolean {
    val locationManager = context.getSystemService(LocationManager::class.java)
    return locationManager == null || locationManager.isLocationEnabled
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun PreferenceRow(
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = summary?.let { { Text(it) } },
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.38f)
            .clickable(enabled = enabled, onClick = onClick)
    )
}

@Composable
private fun PreferenceNavigationRow(
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = summary?.let { { Text(it) } },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null
            )
        },
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.38f)
            .clickable(enabled = enabled, onClick = onClick)
    )
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val haptics = rememberMinatoHaptics()
    fun handleToggle(newChecked: Boolean) {
        haptics.toggle(newChecked)
        onCheckedChange(newChecked)
    }
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = summary?.let { { Text(it) } },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = ::handleToggle,
                enabled = enabled
            )
        },
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.38f)
            .clickable(enabled = enabled) { handleToggle(!checked) }
    )
}

@Composable
private fun <T> RadioSelectionDialog(
    title: String,
    options: List<Pair<T, String>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberMinatoHaptics()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.tick()
                                onSelect(value)
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = value == selectedValue,
                            onClick = {
                                haptics.tick()
                                onSelect(value)
                            }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.button_cancel))
            }
        }
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    initialValue: String,
    supportingText: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    validate: (String) -> String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberMinatoHaptics()
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (supportingText != null) {
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        errorMessage = null
                    },
                    singleLine = singleLine,
                    minLines = minLines,
                    isError = errorMessage != null,
                    supportingText = errorMessage?.let { err -> { Text(err) } },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val error = validate(text)
                    if (error != null) {
                        haptics.reject()
                        errorMessage = error
                    } else {
                        haptics.confirm()
                        onConfirm(text)
                    }
                }
            ) {
                Text(stringResource(R.string.button_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.button_cancel))
            }
        }
    )
}

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.adaway.ui.compose.welcome

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.helper.BatteryOptimizationHelper
import org.adaway.helper.PreferenceHelper
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.model.error.HostError
import org.adaway.model.error.HostErrorException
import org.adaway.ui.compose.theme.ExpressiveShapes
import org.adaway.ui.compose.theme.MorphingExpressiveBadge
import org.adaway.ui.compose.theme.rememberMinatoHaptics
import timber.log.Timber

@Composable
fun WelcomeScreen(
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val app = remember(context) { context.applicationContext as AdAwayApplication }

    var currentStep by remember { mutableIntStateOf(0) }
    var selectedMethod by remember { mutableStateOf(PreferenceHelper.getAdBlockMethod(context)) }
    var checkingRoot by remember { mutableStateOf(false) }
    var showRootMissingDialog by remember { mutableStateOf(false) }
    var showVpnBlockedDialog by remember { mutableStateOf(false) }

    // Step 2: Sync state
    var isSyncing by remember { mutableStateOf(false) }
    var syncSucceeded by remember { mutableStateOf(false) }
    var syncError by remember { mutableStateOf<HostError?>(null) }

    // Step 3: Battery optimization status
    var ignoringBattery by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ignoringBattery = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            PreferenceHelper.setAbBlockMethod(context, AdBlockMethod.VPN)
            selectedMethod = AdBlockMethod.VPN
            currentStep = 1
        } else {
            showVpnBlockedDialog = true
        }
    }

    fun selectRootMethod() {
        if (checkingRoot) return
        scope.launch {
            checkingRoot = true
            val granted = withContext(Dispatchers.IO) {
                Shell.getShell()
                Shell.isAppGrantedRoot() == true
            }
            checkingRoot = false
            if (granted) {
                PreferenceHelper.setAbBlockMethod(context, AdBlockMethod.ROOT)
                selectedMethod = AdBlockMethod.ROOT
                currentStep = 1
            } else {
                showRootMissingDialog = true
            }
        }
    }

    fun selectVpnMethod() {
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            try {
                vpnPermissionLauncher.launch(prepareIntent)
            } catch (e: ActivityNotFoundException) {
                Timber.w(e, "Failed to launch VPN permission dialog.")
                showVpnBlockedDialog = true
            }
        } else {
            PreferenceHelper.setAbBlockMethod(context, AdBlockMethod.VPN)
            selectedMethod = AdBlockMethod.VPN
            currentStep = 1
        }
    }

    fun runInitialSync() {
        if (isSyncing) return
        scope.launch {
            isSyncing = true
            syncError = null
            syncSucceeded = false
            try {
                withContext(Dispatchers.IO) {
                    app.sourceModel.retrieveHostsSources()
                    app.adBlockModel.apply()
                }
                syncSucceeded = true
            } catch (e: HostErrorException) {
                Timber.w(e, "Initial sync failed.")
                syncError = e.error
            } finally {
                isSyncing = false
            }
        }
    }

    // Automatically start syncing upon entering step 2
    LaunchedEffect(currentStep) {
        if (currentStep == 1 && !syncSucceeded && !isSyncing && syncError == null) {
            runInitialSync()
        }
    }

    val sourceState by app.sourceModel.state.collectAsState()
    val adBlockState by app.adBlockModel.state.collectAsState()

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top step indicator
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.welcome_step_progress, currentStep + 1, 3),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                LinearWavyProgressIndicator(
                    progress = { (currentStep + 1) / 3f },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Main step content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (currentStep) {
                    0 -> MethodSelectionStep(
                        checkingRoot = checkingRoot,
                        onSelectRoot = ::selectRootMethod,
                        onSelectVpn = ::selectVpnMethod
                    )

                    1 -> InitialSyncStep(
                        isSyncing = isSyncing,
                        syncSucceeded = syncSucceeded,
                        syncError = syncError,
                        statusText = sourceState.ifBlank { adBlockState },
                        onRetry = ::runInitialSync
                    )

                    else -> FinishStep(
                        method = selectedMethod,
                        ignoringBattery = ignoringBattery,
                        onRequestBattery = {
                            BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context)
                        },
                        onOpenAppDetails = {
                            BatteryOptimizationHelper.openAppDetails(context)
                        }
                    )
                }
            }

            // Bottom navigation bar
            val haptics = rememberMinatoHaptics()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (currentStep > 0) {
                    OutlinedButton(
                        onClick = {
                            haptics.tick()
                            currentStep -= 1
                        },
                        enabled = !isSyncing
                    ) {
                        Text(text = stringResource(R.string.welcome_back_button))
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                when (currentStep) {
                    0 -> {
                        // Method cards advance automatically when chosen
                    }

                    1 -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!syncSucceeded) {
                                TextButton(
                                    onClick = {
                                        haptics.tick()
                                        currentStep = 2
                                    },
                                    enabled = !isSyncing
                                ) {
                                    Text(text = stringResource(R.string.welcome_skip))
                                }
                            }
                            Button(
                                onClick = {
                                    haptics.click()
                                    currentStep = 2
                                },
                                enabled = syncSucceeded && !isSyncing
                            ) {
                                Text(text = stringResource(R.string.welcome_next_button))
                            }
                        }
                    }

                    else -> {
                        Button(onClick = onFinished) {
                            Text(text = stringResource(R.string.welcome_finish_button))
                        }
                    }
                }
            }
        }
    }

    if (showRootMissingDialog) {
        AlertDialog(
            onDismissRequest = { showRootMissingDialog = false },
            title = { Text(text = stringResource(R.string.welcome_root_missing_title)) },
            text = { Text(text = stringResource(R.string.welcome_root_missile_description)) },
            confirmButton = {
                TextButton(onClick = { showRootMissingDialog = false }) {
                    Text(text = stringResource(R.string.button_close))
                }
            }
        )
    }

    if (showVpnBlockedDialog) {
        AlertDialog(
            onDismissRequest = { showVpnBlockedDialog = false },
            title = { Text(text = stringResource(R.string.welcome_vpn_alwayson_title)) },
            text = { Text(text = stringResource(R.string.welcome_vpn_alwayson_blocked_description)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showVpnBlockedDialog = false
                        try {
                            context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                        } catch (e: ActivityNotFoundException) {
                            Timber.w(e, "Failed to open VPN settings.")
                        }
                    }
                ) {
                    Text(text = stringResource(R.string.welcome_vpn_alwayson_settings_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showVpnBlockedDialog = false }) {
                    Text(text = stringResource(R.string.button_close))
                }
            }
        )
    }
}

@Composable
private fun MethodSelectionStep(
    checkingRoot: Boolean,
    onSelectRoot: () -> Unit,
    onSelectVpn: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Icon(
            imageVector = Icons.Filled.Shield,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .padding(14.dp)
                .size(36.dp)
        )
    }

    Text(
        text = stringResource(R.string.welcome_method_header),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold
    )

    Text(
        text = stringResource(R.string.welcome_method_summary),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    MethodOptionCard(
        title = stringResource(R.string.home_method_vpn),
        icon = Icons.Filled.VpnKey,
        highlights = listOf(
            "Works on any Android device without root",
            "Local DNS VPN with Rust rule engine & statistics",
            "Runs in the background"
        ),
        loading = false,
        onClick = onSelectVpn
    )

    MethodOptionCard(
        title = stringResource(R.string.home_method_root),
        icon = Icons.Filled.Terminal,
        highlights = listOf(
            stringResource(R.string.welcome_root_method_text1),
            stringResource(R.string.welcome_root_method_text2),
            stringResource(R.string.welcome_root_method_text3)
        ),
        loading = checkingRoot,
        onClick = onSelectRoot
    )
}

@Composable
private fun MethodOptionCard(
    title: String,
    icon: ImageVector,
    highlights: List<String>,
    loading: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        enabled = !loading,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (loading) {
                    LoadingIndicator(modifier = Modifier.size(28.dp))
                }
            }
            highlights.forEach { bullet ->
                Text(
                    text = "• $bullet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun InitialSyncStep(
    isSyncing: Boolean,
    syncSucceeded: Boolean,
    syncError: HostError?,
    statusText: String,
    onRetry: () -> Unit
) {
    val icon = when {
        syncSucceeded -> Icons.Filled.CheckCircle
        syncError != null -> Icons.Filled.ErrorOutline
        else -> Icons.Filled.Sync
    }
    val containerColor = when {
        syncSucceeded -> MaterialTheme.colorScheme.primaryContainer
        syncError != null -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when {
        syncSucceeded -> MaterialTheme.colorScheme.onPrimaryContainer
        syncError != null -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    if (isSyncing) {
        ContainedLoadingIndicator(modifier = Modifier.size(64.dp))
    } else {
        MorphingExpressiveBadge(
            targetShape = when {
                syncSucceeded -> ExpressiveShapes.SOFT_BURST
                syncError != null -> ExpressiveShapes.COOKIE_9
                else -> ExpressiveShapes.COOKIE_12
            },
            containerColor = containerColor,
            modifier = Modifier.size(64.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(32.dp)
            )
        }
    }

    Text(
        text = if (syncSucceeded) {
            stringResource(R.string.welcome_synced_header)
        } else {
            stringResource(R.string.welcome_sync_header)
        },
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold
    )

    Text(
        text = stringResource(R.string.welcome_sync_summary),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    if (isSyncing) {
        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (statusText.isNotBlank()) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    if (syncError != null) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(syncError.messageKey),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(syncError.detailsKey),
                    style = MaterialTheme.typography.bodySmall
                )
                FilledTonalButton(onClick = onRetry) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.welcome_sync_retry_logo))
                }
            }
        }
    }
}

@Composable
private fun FinishStep(
    method: AdBlockMethod,
    ignoringBattery: Boolean,
    onRequestBattery: () -> Unit,
    onOpenAppDetails: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Icon(
            imageVector = if (method == AdBlockMethod.VPN) {
                Icons.Filled.BatteryChargingFull
            } else {
                Icons.Filled.CheckCircle
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .padding(14.dp)
                .size(36.dp)
        )
    }

    if (method == AdBlockMethod.VPN) {
        Text(
            text = stringResource(R.string.welcome_battery_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = stringResource(R.string.welcome_battery_summary),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (ignoringBattery) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (ignoringBattery) {
                        stringResource(R.string.pref_battery_optimization_off)
                    } else {
                        stringResource(R.string.pref_battery_optimization_on)
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!ignoringBattery) {
                    Button(onClick = onRequestBattery) {
                        Text(text = stringResource(R.string.welcome_battery_button))
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.elevatedCardColors()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.pref_background_restrictions),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.pref_background_restrictions_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = onOpenAppDetails) {
                    Text(text = stringResource(R.string.welcome_open_app_info))
                }
            }
        }
    } else {
        Text(
            text = stringResource(R.string.welcome_done_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = stringResource(R.string.welcome_done_root_summary),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

package org.adaway.ui.compose.home

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.util.Date
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.db.AppDatabase
import org.adaway.helper.PreferenceHelper
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.model.error.HostErrorException
import org.adaway.ui.compose.theme.ExpressiveShapes
import org.adaway.ui.compose.theme.MorphingExpressiveBadge
import org.adaway.ui.compose.theme.WavyLinearProgressIndicator
import org.adaway.ui.compose.theme.rememberMinatoHaptics
import org.adaway.util.PrivateDnsUtils
import java.text.NumberFormat

private const val GITHUB_PROJECT_URL = "https://github.com/20032773/minatoadb"
private const val PAUSE_DURATION_MS = 5L * 60L * 1000L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    onNavigateHosts: () -> Unit,
    onNavigateLists: (Int) -> Unit,
    onNavigateLog: () -> Unit,
    onNavigateStats: () -> Unit,
    onNavigateDomainCheck: () -> Unit,
    onNavigatePrefs: () -> Unit,
    onNavigateUpdate: () -> Unit,
    onNavigateHelp: () -> Unit,
    onNavigateSupport: () -> Unit,
    homeViewModel: HomeViewModel = viewModel()
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as AdAwayApplication }
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val haptics = rememberMinatoHaptics()

    val method by homeViewModel.adBlockMethod.collectAsState()
    val adBlockModel = remember(method) { app.adBlockModel }
    val sourceModel = app.sourceModel
    val updateModel = app.updateModel

    val isApplied by adBlockModel.isApplied.collectAsState()
    val pausedUntil by adBlockModel.pausedUntil.collectAsState()
    val adBlockState by adBlockModel.state.collectAsState()
    val sourceState by sourceModel.state.collectAsState()
    val manifest by updateModel.manifest.collectAsState()
    val hasAppUpdate = manifest?.updateAvailable == true

    val blockedCount by homeViewModel.blockedCount.collectAsState()
    val allowedCount by homeViewModel.allowedCount.collectAsState()
    val redirectCount by homeViewModel.redirectCount.collectAsState()
    val upToDateSources by homeViewModel.upToDateSources.collectAsState()
    val outdatedSources by homeViewModel.outdatedSources.collectAsState()
    val strictPrivateDns by homeViewModel.strictPrivateDns.collectAsState()
    val startedAt by homeViewModel.startedAt.collectAsState()

    var isBusy by remember { mutableStateOf(false) }
    var isSyncingSources by remember { mutableStateOf(false) }
    var errorDialog by remember { mutableStateOf<HostErrorException?>(null) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val isPaused = pausedUntil > nowMs
    val remainingPauseMs = (pausedUntil - nowMs).coerceAtLeast(0L)
    val lifecycleOwner = LocalLifecycleOwner.current

    // Tick only while the Home screen is visible (STARTED): updates pause countdown & uptime timer
    LaunchedEffect(lifecycleOwner, pausedUntil, isApplied, startedAt) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            nowMs = System.currentTimeMillis()
            while (pausedUntil > System.currentTimeMillis() || (isApplied && startedAt > 0L)) {
                delay(if (pausedUntil > System.currentTimeMillis()) 500L else 1000L)
                nowMs = System.currentTimeMillis()
            }
        }
    }

    fun performApply() {
        if (isBusy) return
        scope.launch {
            isBusy = true
            try {
                withContext(Dispatchers.IO) { adBlockModel.apply() }
                haptics.confirm()
            } catch (e: HostErrorException) {
                haptics.reject()
                errorDialog = e
            } finally {
                isBusy = false
            }
        }
    }

    fun performCheckUpdates() {
        if (isBusy || isSyncingSources) return
        haptics.click()
        scope.launch {
            isSyncingSources = true
            try {
                withContext(Dispatchers.IO) { sourceModel.checkForUpdate() }
                haptics.confirm()
            } catch (e: HostErrorException) {
                haptics.reject()
                errorDialog = e
            } finally {
                isSyncingSources = false
            }
        }
    }

    fun performSyncAndApply() {
        if (isBusy || isSyncingSources) return
        haptics.click()
        scope.launch {
            isSyncingSources = true
            try {
                withContext(Dispatchers.IO) {
                    sourceModel.retrieveHostsSources()
                    adBlockModel.apply()
                }
                haptics.confirm()
            } catch (e: HostErrorException) {
                haptics.reject()
                errorDialog = e
            } finally {
                isSyncingSources = false
            }
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            performApply()
        }
    }

    fun toggleAdBlocking() {
        if (isBusy) return
        haptics.click()
        if (isApplied) {
            scope.launch {
                isBusy = true
                try {
                    withContext(Dispatchers.IO) {
                        if (adBlockModel.isPaused) adBlockModel.resume()
                        adBlockModel.revert()
                    }
                    haptics.toggle(false)
                } catch (e: HostErrorException) {
                    haptics.reject()
                    errorDialog = e
                } finally {
                    isBusy = false
                }
            }
        } else {
            if (method == AdBlockMethod.VPN) {
                val prepareIntent = VpnService.prepare(context)
                if (prepareIntent != null) {
                    vpnPermissionLauncher.launch(prepareIntent)
                    return
                }
            }
            performApply()
        }
    }

    fun togglePause() {
        if (isBusy) return
        haptics.click()
        scope.launch {
            isBusy = true
            try {
                val resuming = adBlockModel.isPaused
                withContext(Dispatchers.IO) {
                    if (resuming) adBlockModel.resume() else adBlockModel.pause()
                }
                haptics.toggle(resuming)
            } catch (e: HostErrorException) {
                haptics.reject()
                errorDialog = e
            } finally {
                isBusy = false
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                // Drawer header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_dove),
                            contentDescription = stringResource(R.string.app_logo),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "v${updateModel.versionName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                Spacer(Modifier.height(4.dp))

                fun drawerClick(action: () -> Unit) {
                    haptics.tick()
                    scope.launch {
                        drawerState.close()
                        action()
                    }
                }

                val itemPadding = NavigationDrawerItemDefaults.ItemPadding
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.drawer_home)) },
                    selected = true,
                    onClick = { scope.launch { drawerState.close() } },
                    icon = { Icon(painterResource(R.drawable.ic_home_24dp), null) },
                    modifier = Modifier.padding(itemPadding)
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.hosts_title)) },
                    selected = false,
                    onClick = { drawerClick(onNavigateHosts) },
                    icon = { Icon(painterResource(R.drawable.ic_collections_bookmark_24dp), null) },
                    modifier = Modifier.padding(itemPadding)
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.lists_title)) },
                    selected = false,
                    onClick = { drawerClick { onNavigateLists(0) } },
                    icon = { Icon(painterResource(R.drawable.ic_list_24dp), null) },
                    modifier = Modifier.padding(itemPadding)
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.shortcut_dns_requests)) },
                    selected = false,
                    onClick = { drawerClick(onNavigateLog) },
                    icon = { Icon(painterResource(R.drawable.ic_outline_rule_24), null) },
                    modifier = Modifier.padding(itemPadding)
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.stats_title)) },
                    selected = false,
                    onClick = { drawerClick(onNavigateStats) },
                    icon = { Icon(painterResource(R.drawable.ic_bar_chart_24dp), null) },
                    modifier = Modifier.padding(itemPadding)
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.domain_check_title)) },
                    selected = false,
                    onClick = { drawerClick(onNavigateDomainCheck) },
                    icon = { Icon(painterResource(R.drawable.ic_manage_search_24dp), null) },
                    modifier = Modifier.padding(itemPadding)
                )

                HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))

                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.preferences_drawer_item)) },
                    selected = false,
                    onClick = { drawerClick(onNavigatePrefs) },
                    icon = { Icon(painterResource(R.drawable.ic_settings_24dp), null) },
                    modifier = Modifier.padding(itemPadding)
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.drawer_check_app_update)) },
                    selected = false,
                    onClick = { drawerClick(onNavigateUpdate) },
                    icon = { Icon(painterResource(R.drawable.ic_system_update_24dp), null) },
                    badge = if (hasAppUpdate) { { Badge() } } else null,
                    modifier = Modifier.padding(itemPadding)
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.menu_help)) },
                    selected = false,
                    onClick = { drawerClick(onNavigateHelp) },
                    icon = { Icon(painterResource(R.drawable.ic_help_24dp), null) },
                    modifier = Modifier.padding(itemPadding)
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.support_title)) },
                    selected = false,
                    onClick = { drawerClick(onNavigateSupport) },
                    icon = { Icon(painterResource(R.drawable.baseline_favorite_24), null) },
                    modifier = Modifier.padding(itemPadding)
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.github_project_drawer_item)) },
                    selected = false,
                    onClick = {
                        drawerClick {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_PROJECT_URL)))
                            } catch (_: Exception) {
                            }
                        }
                    },
                    icon = { Icon(painterResource(R.drawable.ic_github_24dp), null) },
                    modifier = Modifier.padding(itemPadding)
                )
            }
        }
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_menu_24dp),
                                contentDescription = stringResource(R.string.open_drawer_button_description)
                            )
                        }
                    },
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    actions = {
                        if (hasAppUpdate) {
                            IconButton(onClick = onNavigateUpdate) {
                                BadgedBox(badge = { Badge() }) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_system_update_24dp),
                                        contentDescription = stringResource(R.string.update_title)
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { performSyncAndApply() },
                            enabled = !isBusy && !isSyncingSources
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_sync_24dp),
                                contentDescription = stringResource(R.string.update_button)
                            )
                        }
                        IconButton(onClick = onNavigateLog) {
                            Icon(
                                painter = painterResource(R.drawable.ic_playlist_add_24dp),
                                contentDescription = stringResource(R.string.show_log_button)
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
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Private DNS strict-mode warning
                strictPrivateDns?.let { server ->
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text(
                                text = stringResource(R.string.private_dns_warning_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.private_dns_warning_message, server),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(Modifier.height(8.dp))
                            TextButton(
                                onClick = {
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                                    } catch (_: Exception) {
                                    }
                                }
                            ) {
                                Text(
                                    text = stringResource(R.string.private_dns_warning_open_settings),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // M3E Hero Status Card (36dp corner radius + 88dp morphing badge)
                val targetHeroContainer = when {
                    isPaused -> MaterialTheme.colorScheme.tertiaryContainer
                    isApplied -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
                val heroContainerColor by animateColorAsState(
                    targetValue = targetHeroContainer,
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                    label = "heroContainer"
                )
                val heroContentColor = when {
                    isPaused -> MaterialTheme.colorScheme.onTertiaryContainer
                    isApplied -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurface
                }
                val badgeShape = when {
                    isBusy || isSyncingSources -> ExpressiveShapes.SOFT_BURST
                    isPaused -> ExpressiveShapes.COOKIE_9
                    isApplied -> ExpressiveShapes.COOKIE_12
                    else -> ExpressiveShapes.CIRCLE
                }
                val badgeColor = when {
                    isPaused -> MaterialTheme.colorScheme.tertiary
                    isApplied -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                }
                val badgeIconTint = when {
                    isPaused -> MaterialTheme.colorScheme.onTertiary
                    isApplied -> MaterialTheme.colorScheme.onPrimary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }

                Card(
                    shape = RoundedCornerShape(36.dp),
                    colors = CardDefaults.cardColors(containerColor = heroContainerColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            MorphingExpressiveBadge(
                                targetShape = badgeShape,
                                containerColor = badgeColor,
                                activeLoading = isApplied && !isPaused,
                                modifier = Modifier.size(88.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_dove),
                                    contentDescription = stringResource(R.string.app_logo),
                                    tint = badgeIconTint,
                                    modifier = Modifier.size(40.dp)
                                )
                            }

                            Surface(
                                onClick = onNavigateUpdate,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                            ) {
                                Text(
                                    text = updateModel.versionName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(20.dp))

                        val statusTitle = when {
                            isPaused -> stringResource(R.string.home_status_paused_title)
                            isApplied -> stringResource(R.string.home_status_on)
                            else -> stringResource(R.string.home_status_off)
                        }
                        Text(
                            text = statusTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = heroContentColor
                        )

                        Spacer(Modifier.height(4.dp))

                        val methodName = when (method) {
                            AdBlockMethod.ROOT -> stringResource(R.string.home_method_root)
                            AdBlockMethod.VPN -> stringResource(R.string.home_method_vpn)
                            AdBlockMethod.UNDEFINED -> ""
                        }
                        val subtitleText = when {
                            isPaused -> {
                                val mins = (remainingPauseMs / 60_000L).toInt()
                                val secs = ((remainingPauseMs % 60_000L) / 1000L).toInt()
                                val remainingStr = String.format("%d:%02d", mins, secs)
                                val resumeTimeStr = DateFormat.getTimeFormat(context).format(Date(pausedUntil))
                                stringResource(R.string.home_status_paused_remaining, remainingStr, resumeTimeStr)
                            }
                            isBusy && adBlockState.isNotBlank() -> "$methodName · $adBlockState"
                            isApplied && startedAt > 0L -> {
                                val elapsedSec = ((nowMs - startedAt) / 1000L).coerceAtLeast(0L)
                                stringResource(
                                    R.string.home_status_running_for,
                                    methodName,
                                    DateUtils.formatElapsedTime(elapsedSec)
                                )
                            }
                            adBlockState.isNotBlank() -> "$methodName · $adBlockState"
                            else -> methodName
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = heroContentColor.copy(alpha = 0.85f)
                        )

                        if (isPaused) {
                            Spacer(Modifier.height(12.dp))
                            WavyLinearProgressIndicator(
                                indicatorColor = MaterialTheme.colorScheme.tertiary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                progress = (remainingPauseMs.toFloat() / PAUSE_DURATION_MS.toFloat()).coerceIn(0f, 1f)
                            )
                        } else if (isBusy) {
                            Spacer(Modifier.height(12.dp))
                            WavyLinearProgressIndicator(
                                indicatorColor = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                progress = null
                            )
                        }

                        Spacer(Modifier.height(20.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { toggleAdBlocking() },
                                enabled = !isBusy,
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_power_24dp),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(
                                        if (isApplied) R.string.home_button_disable else R.string.home_button_enable
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (isApplied || isPaused) {
                                FilledTonalButton(
                                    onClick = { togglePause() },
                                    enabled = !isBusy,
                                    shapes = ButtonDefaults.shapes(),
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(56.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_timer_24dp),
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(
                                            if (isPaused) R.string.home_button_resume else R.string.home_button_pause
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Tonal Statistic Cards (24dp corner radius, surfaceContainerHigh)
                val numberFormat = remember { NumberFormat.getIntegerInstance() }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatCountCard(
                        iconRes = R.drawable.baseline_block_24,
                        iconTint = MaterialTheme.colorScheme.error,
                        count = numberFormat.format(blockedCount),
                        label = stringResource(R.string.blocked_hosts_label),
                        onClick = { onNavigateLists(0) },
                        modifier = Modifier.weight(1f)
                    )
                    StatCountCard(
                        iconRes = R.drawable.baseline_check_24,
                        iconTint = MaterialTheme.colorScheme.tertiary,
                        count = numberFormat.format(allowedCount),
                        label = stringResource(R.string.allowed_hosts_label),
                        onClick = { onNavigateLists(1) },
                        modifier = Modifier.weight(1f)
                    )
                    StatCountCard(
                        iconRes = R.drawable.baseline_compare_arrows_24,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        count = numberFormat.format(redirectCount),
                        label = stringResource(R.string.redirect_hosts_label),
                        onClick = { onNavigateLists(2) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Dedicated Hosts Sources Card (matching original M3E card)
                Card(
                    onClick = onNavigateHosts,
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_collections_bookmark_24dp),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(Modifier.width(16.dp))
                            Text(
                                text = stringResource(R.string.hosts_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { performCheckUpdates() },
                                enabled = !isBusy && !isSyncingSources
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_sync_24dp),
                                    contentDescription = stringResource(R.string.check_hosts_update_description)
                                )
                            }
                            FilledIconButton(
                                onClick = { performSyncAndApply() },
                                enabled = !isBusy && !isSyncingSources,
                                colors = IconButtonDefaults.filledIconButtonColors()
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_get_app_24dp),
                                    contentDescription = stringResource(R.string.update_hosts_description)
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Text(
                            text = pluralStringResource(
                                R.plurals.up_to_date_source_label,
                                upToDateSources,
                                upToDateSources
                            ),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = pluralStringResource(
                                R.plurals.outdated_source_label,
                                outdatedSources,
                                outdatedSources
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (isSyncingSources) {
                            Spacer(Modifier.height(12.dp))
                            WavyLinearProgressIndicator(
                                indicatorColor = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                progress = null
                            )
                        }

                        if (sourceState.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = sourceState,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Shortcuts Row 1: DNS Log / Stats / Domain Check (secondaryContainer, 24dp corners)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ShortcutCard(
                        iconRes = R.drawable.ic_outline_rule_24,
                        label = stringResource(R.string.log_label),
                        onClick = onNavigateLog,
                        modifier = Modifier.weight(1f)
                    )
                    ShortcutCard(
                        iconRes = R.drawable.ic_bar_chart_24dp,
                        label = stringResource(R.string.stats_title),
                        onClick = onNavigateStats,
                        modifier = Modifier.weight(1f)
                    )
                    ShortcutCard(
                        iconRes = R.drawable.ic_manage_search_24dp,
                        label = stringResource(R.string.domain_check_title),
                        onClick = onNavigateDomainCheck,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Shortcuts Row 2: Preferences / Help / Support
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ShortcutCard(
                        iconRes = R.drawable.ic_settings_24dp,
                        label = stringResource(R.string.preferences_drawer_item),
                        onClick = onNavigatePrefs,
                        modifier = Modifier.weight(1f)
                    )
                    ShortcutCard(
                        iconRes = R.drawable.ic_help_24dp,
                        label = stringResource(R.string.help_label),
                        onClick = onNavigateHelp,
                        modifier = Modifier.weight(1f)
                    )
                    ShortcutCard(
                        iconRes = R.drawable.baseline_favorite_24,
                        label = stringResource(R.string.support_label),
                        onClick = onNavigateSupport,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    errorDialog?.let { err ->
        AlertDialog(
            onDismissRequest = { errorDialog = null },
            title = { Text(stringResource(err.error.messageKey)) },
            text = { Text(stringResource(err.error.detailsKey)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        errorDialog = null
                        performSyncAndApply()
                    }
                ) {
                    Text(stringResource(R.string.welcome_sync_retry_logo))
                }
            },
            dismissButton = {
                TextButton(onClick = { errorDialog = null }) {
                    Text(stringResource(R.string.button_close))
                }
            }
        )
    }
}

@Composable
private fun StatCountCard(
    iconRes: Int,
    iconTint: Color,
    count: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = count,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ShortcutCard(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

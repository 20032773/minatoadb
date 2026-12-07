@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.adaway.ui.compose.log

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.db.AppDatabase
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostsSource
import org.adaway.db.entity.ListType
import org.adaway.model.error.HostErrorException
import org.adaway.model.vpn.AppKeys
import org.adaway.ui.compose.theme.rememberMinatoHaptics
import org.adaway.util.Clipboard

private data class LogRowItem(
    val host: String,
    val appLabels: List<String>,
    val status: ListType
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(
    onBack: () -> Unit,
    onCheckDomain: (String) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as AdAwayApplication
    val adBlockModel = remember(app) { app.adBlockModel }
    val db = remember(context) { AppDatabase.getInstance(context) }
    val scope = rememberCoroutineScope()
    val haptics = rememberMinatoHaptics()
    val snackbarHostState = remember { SnackbarHostState() }

    var isRecording by remember { mutableStateOf(adBlockModel.isRecordingLogs) }
    var sortAlphabetical by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var allEntries by remember { mutableStateOf<List<LogRowItem>>(emptyList()) }

    LaunchedEffect(refreshTrigger, sortAlphabetical) {
        isLoading = true
        allEntries = withContext(Dispatchers.IO) {
            val rawLogs = adBlockModel.logs
            val ordered = if (sortAlphabetical) {
                rawLogs.sorted()
            } else {
                rawLogs.asReversed()
            }
            val entryDao = db.hostEntryDao()
            ordered.map { host ->
                val labels = adBlockModel.getLogApps(host)
                    .map { key -> AppKeys.getLabel(context, key) }
                    .distinct()
                val status = entryDao.getTypeForHost(host)
                LogRowItem(host = host, appLabels = labels, status = status)
            }
        }
        isLoading = false
    }

    val filteredEntries = remember(allEntries, searchQuery) {
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            allEntries
        } else {
            allEntries.filter { entry ->
                entry.host.contains(query, ignoreCase = true) ||
                    entry.appLabels.any { it.contains(query, ignoreCase = true) }
            }
        }
    }

    fun addQuickRule(host: String, type: ListType) {
        scope.launch {
            withContext(Dispatchers.IO) {
                val dao = db.hostsListItemDao()
                val existingId = dao.getHostId(host).orElse(0)
                val item = HostListItem().apply {
                    id = existingId
                    this.host = host
                    this.type = type
                    this.isEnabled = true
                    this.redirection = null
                    this.sourceId = HostsSource.USER_SOURCE_ID
                }
                dao.insert(item)
                db.hostEntryDao().sync()
                if (adBlockModel.isAppliedNow) {
                    try {
                        adBlockModel.apply()
                    } catch (_: HostErrorException) {
                        // Keep DB updated even if VPN could not be re-applied
                    }
                }
            }
            refreshTrigger++
            val labelRes = if (type == ListType.BLOCKED) {
                R.string.domain_check_blocked
            } else {
                R.string.domain_check_allowed
            }
            snackbarHostState.showSnackbar("${context.getString(labelRes)}: $host")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            stringResource(R.string.shortcut_dns_requests),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (sortAlphabetical) {
                                stringResource(R.string.log_sort_alphabetical)
                            } else {
                                stringResource(R.string.log_sort_top_level_domain)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.button_close)
                        )
                    }
                },
                actions = {
                    Switch(
                        checked = isRecording,
                        onCheckedChange = { enabled ->
                            haptics.toggle(enabled)
                            isRecording = enabled
                            adBlockModel.isRecordingLogs = enabled
                            if (enabled) refreshTrigger++
                        }
                    )
                    IconButton(onClick = {
                        haptics.tick()
                        sortAlphabetical = !sortAlphabetical
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Sort,
                            contentDescription = stringResource(R.string.log_sort_alphabetical)
                        )
                    }
                    IconButton(onClick = {
                        haptics.tick()
                        refreshTrigger++
                    }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh"
                        )
                    }
                    IconButton(
                        onClick = {
                            haptics.confirm()
                            adBlockModel.clearLogs()
                            refreshTrigger++
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "Clear"
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.log_search_hint)) },
                leadingIcon = {
                    Icon(imageVector = Icons.Default.Search, contentDescription = null)
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.button_close)
                            )
                        }
                    }
                } else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    ContainedLoadingIndicator()
                }
            } else if (filteredEntries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = if (allEntries.isEmpty()) {
                                stringResource(R.string.log_start_recording)
                            } else {
                                stringResource(R.string.log_share_empty)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!isRecording) {
                            Button(
                                onClick = {
                                    isRecording = true
                                    adBlockModel.isRecordingLogs = true
                                    refreshTrigger++
                                }
                            ) {
                                Text(stringResource(R.string.log_toggle_recording_description))
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredEntries, key = { it.host }) { entry ->
                        LogEntryCard(
                            entry = entry,
                            onBlock = { addQuickRule(entry.host, ListType.BLOCKED) },
                            onAllow = { addQuickRule(entry.host, ListType.ALLOWED) },
                            onCheckDomain = { onCheckDomain(entry.host) },
                            onCopy = { Clipboard.copyHostToClipboard(context, entry.host) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LogEntryCard(
    entry: LogRowItem,
    onBlock: () -> Unit,
    onAllow: () -> Unit,
    onCheckDomain: () -> Unit,
    onCopy: () -> Unit
) {
    val (badgeText, badgeContainer, badgeContent) = when (entry.status) {
        ListType.BLOCKED -> Triple(
            stringResource(R.string.domain_check_blocked),
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
        ListType.REDIRECTED -> Triple(
            stringResource(R.string.domain_check_redirected),
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer
        )
        ListType.ALLOWED -> Triple(
            stringResource(R.string.domain_check_allowed),
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = entry.host,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = badgeContainer
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeContent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (entry.appLabels.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    entry.appLabels.forEach { label ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onBlock,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Block,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.domain_check_rule_blocked))
                }
                TextButton(
                    onClick = onAllow,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.domain_check_rule_allowed))
                }
                TextButton(
                    onClick = onCheckDomain,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FindInPage,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.domain_check_button))
                }
                IconButton(onClick = onCopy) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

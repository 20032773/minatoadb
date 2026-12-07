@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.adaway.ui.compose.lists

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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
import org.adaway.ui.compose.theme.rememberMinatoHaptics
import org.adaway.util.Clipboard
import org.adaway.util.RegexUtils

private const val MAX_DISPLAYED_ITEMS = 500

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListsScreen(initialTab: Int = 0, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as AdAwayApplication
    val db = remember(context) { AppDatabase.getInstance(context) }
    val scope = rememberCoroutineScope()
    val haptics = rememberMinatoHaptics()

    val tabs = remember { listOf(ListType.BLOCKED, ListType.ALLOWED, ListType.REDIRECTED) }
    var selectedTab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var includeSources by rememberSaveable { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    var rawItems by remember { mutableStateOf<List<HostListItem>>(emptyList()) }
    var displayedItems by remember { mutableStateOf<List<HostListItem>>(emptyList()) }
    var totalMatchingCount by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }

    var showAddDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<HostListItem?>(null) }

    val currentType = tabs[selectedTab]

    LaunchedEffect(includeSources, refreshTrigger) {
        isLoading = true
        rawItems = withContext(Dispatchers.IO) {
            if (includeSources) {
                db.hostsListItemDao().getAll()
            } else {
                db.hostsListItemDao().getUserList()
            }
        }
        isLoading = false
    }

    LaunchedEffect(rawItems, currentType, searchQuery) {
        val result = withContext(Dispatchers.Default) {
            val query = searchQuery.trim()
            val filtered = rawItems.filter { item ->
                item.type == currentType && (query.isEmpty() || item.host.contains(query, ignoreCase = true))
            }
            Pair(filtered.size, filtered.take(MAX_DISPLAYED_ITEMS))
        }
        totalMatchingCount = result.first
        displayedItems = result.second
    }

    fun syncAndApply() {
        db.hostEntryDao().sync()
        if (app.adBlockModel.isAppliedNow) {
            try {
                app.adBlockModel.apply()
            } catch (_: HostErrorException) {
                // Applying may fail if VPN was revoked; DB is still synced
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.lists_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.button_close)
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                haptics.click()
                showAddDialog = true
            }) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.lists_add)
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, type ->
                    val titleRes = when (type) {
                        ListType.BLOCKED -> R.string.lists_tab_blocked
                        ListType.ALLOWED -> R.string.lists_tab_allowed
                        ListType.REDIRECTED -> R.string.lists_tab_redirected
                    }
                    Tab(
                        selected = selectedTab == index,
                        onClick = {
                            if (selectedTab != index) haptics.tick()
                            selectedTab = index
                        },
                        text = { Text(stringResource(titleRes)) }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.lists_menu_filter_hint)) },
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
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !includeSources,
                        onClick = { includeSources = false },
                        label = { Text(stringResource(R.string.lists_title)) }
                    )
                    FilterChip(
                        selected = includeSources,
                        onClick = { includeSources = true },
                        label = { Text(stringResource(R.string.hosts_title)) }
                    )
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    ContainedLoadingIndicator()
                }
            } else if (displayedItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.hosts_not_available),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 88.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(displayedItems, key = { it.id }) { item ->
                        HostListItemCard(
                            item = item,
                            onCopy = {
                                haptics.tick()
                                Clipboard.copyHostToClipboard(context, item.host)
                            },
                            onToggleEnabled = {
                                val nextEnabled = !item.isEnabled
                                haptics.toggle(nextEnabled)
                                scope.launch(Dispatchers.IO) {
                                    val updated = HostListItem().apply {
                                        id = item.id
                                        host = item.host
                                        type = item.type
                                        isEnabled = nextEnabled
                                        redirection = item.redirection
                                        sourceId = item.sourceId
                                    }
                                    db.hostsListItemDao().update(updated)
                                    syncAndApply()
                                    withContext(Dispatchers.Main) { refreshTrigger++ }
                                }
                            },
                            onEdit = { editingItem = item },
                            onDelete = {
                                haptics.confirm()
                                scope.launch(Dispatchers.IO) {
                                    db.hostsListItemDao().delete(item)
                                    syncAndApply()
                                    withContext(Dispatchers.Main) { refreshTrigger++ }
                                }
                            }
                        )
                    }

                    if (totalMatchingCount > MAX_DISPLAYED_ITEMS) {
                        item(key = "footer_limit") {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.lists_showing_partial,
                                        displayedItems.size,
                                        totalMatchingCount
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        HostRuleEditorDialog(
            type = currentType,
            initialItem = null,
            onDismiss = { showAddDialog = false },
            onSave = { host, ip ->
                showAddDialog = false
                scope.launch(Dispatchers.IO) {
                    val existingId = db.hostsListItemDao().getHostId(host).orElse(0)
                    val newItem = HostListItem().apply {
                        id = existingId
                        this.host = host
                        type = currentType
                        isEnabled = true
                        redirection = ip
                        sourceId = HostsSource.USER_SOURCE_ID
                    }
                    db.hostsListItemDao().insert(newItem)
                    syncAndApply()
                    withContext(Dispatchers.Main) { refreshTrigger++ }
                }
            }
        )
    }

    editingItem?.let { item ->
        HostRuleEditorDialog(
            type = item.type,
            initialItem = item,
            onDismiss = { editingItem = null },
            onSave = { host, ip ->
                editingItem = null
                scope.launch(Dispatchers.IO) {
                    val updated = HostListItem().apply {
                        id = item.id
                        this.host = host
                        type = item.type
                        isEnabled = item.isEnabled
                        redirection = ip
                        sourceId = HostsSource.USER_SOURCE_ID
                    }
                    db.hostsListItemDao().update(updated)
                    syncAndApply()
                    withContext(Dispatchers.Main) { refreshTrigger++ }
                }
            }
        )
    }
}

@Composable
private fun HostListItemCard(
    item: HostListItem,
    onCopy: () -> Unit,
    onToggleEnabled: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val isUserItem = item.sourceId == HostsSource.USER_SOURCE_ID

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.host,
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.type == ListType.REDIRECTED && !item.redirection.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "→ ${item.redirection}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                if (isUserItem) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = item.isEnabled,
                        onCheckedChange = { onToggleEnabled() }
                    )
                } else {
                    IconButton(onClick = onCopy) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy"
                        )
                    }
                }
            }

            if (isUserItem) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onCopy) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy"
                        )
                    }
                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.checkbox_list_context_edit)
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.checkbox_list_context_delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HostRuleEditorDialog(
    type: ListType,
    initialItem: HostListItem?,
    onDismiss: () -> Unit,
    onSave: (host: String, ip: String?) -> Unit
) {
    var host by remember(initialItem) { mutableStateOf(initialItem?.host ?: "") }
    var ip by remember(initialItem) { mutableStateOf(initialItem?.redirection ?: "") }

    val trimmedHost = host.trim()
    val trimmedIp = ip.trim()
    val hostValid = if (type == ListType.ALLOWED) {
        RegexUtils.isValidWildcardHostname(trimmedHost)
    } else {
        RegexUtils.isValidHostname(trimmedHost)
    }
    val ipValid = type != ListType.REDIRECTED || RegexUtils.isValidIP(trimmedIp)
    val canSave = hostValid && ipValid

    val titleRes = when {
        initialItem == null && type == ListType.BLOCKED -> R.string.list_add_dialog_black
        initialItem == null && type == ListType.ALLOWED -> R.string.list_add_dialog_white
        initialItem == null -> R.string.list_add_dialog_redirect
        type == ListType.BLOCKED -> R.string.list_edit_dialog_black
        type == ListType.ALLOWED -> R.string.list_edit_dialog_white
        else -> R.string.list_edit_dialog_redirect
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text(stringResource(R.string.list_dialog_hostname)) },
                    supportingText = if (type == ListType.ALLOWED) {
                        { Text(stringResource(R.string.list_dialog_wildcard)) }
                    } else null,
                    isError = host.isNotEmpty() && !hostValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )

                if (type == ListType.REDIRECTED) {
                    OutlinedTextField(
                        value = ip,
                        onValueChange = { ip = it },
                        label = { Text(stringResource(R.string.list_dialog_ip)) },
                        isError = ip.isNotEmpty() && !ipValid,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        trimmedHost,
                        if (type == ListType.REDIRECTED) trimmedIp else null
                    )
                },
                enabled = canSave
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

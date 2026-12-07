@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.adaway.ui.compose.hosts

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import org.adaway.db.entity.HostsSource
import org.adaway.model.error.HostErrorException
import org.adaway.ui.compose.theme.rememberMinatoHaptics
import java.text.NumberFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostsSourcesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as AdAwayApplication
    val db = remember(context) { AppDatabase.getInstance(context) }
    val sources by remember(db) { db.hostsSourceDao().observeAll() }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = rememberMinatoHaptics()

    var isSyncing by remember { mutableStateOf(false) }
    var syncError by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingSource by remember { mutableStateOf<HostsSource?>(null) }
    var deletingSource by remember { mutableStateOf<HostsSource?>(null) }

    fun syncSources() {
        if (isSyncing) return
        haptics.click()
        scope.launch {
            isSyncing = true
            try {
                withContext(Dispatchers.IO) {
                    app.sourceModel.retrieveHostsSources()
                    app.adBlockModel.apply()
                }
                haptics.confirm()
                snackbarHostState.showSnackbar(context.getString(R.string.apply_success_subtitle))
            } catch (e: HostErrorException) {
                haptics.reject()
                val message = context.getString(e.error.messageKey)
                val details = context.getString(e.error.detailsKey)
                syncError = "$message\n\n$details"
            } catch (e: Exception) {
                haptics.reject()
                syncError = e.message ?: context.getString(R.string.status_failure)
            } finally {
                isSyncing = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.hosts_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.button_close)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = ::syncSources,
                        enabled = !isSyncing
                    ) {
                        if (isSyncing) {
                            LoadingIndicator(modifier = Modifier.size(24.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Default.Sync,
                                contentDescription = stringResource(R.string.status_apply_sources)
                            )
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                haptics.click()
                showAddDialog = true
            }) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.hosts_add_dialog_title)
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isSyncing) {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (sources.isEmpty()) {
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
                        top = 12.dp,
                        bottom = 88.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(sources, key = { it.id }) { source ->
                        HostSourceCard(
                            source = source,
                            onToggleEnabled = { checked ->
                                haptics.toggle(checked)
                                scope.launch(Dispatchers.IO) {
                                    db.hostsSourceDao().setEnabled(source.id, checked)
                                }
                            },
                            onEdit = { editingSource = source },
                            onDelete = { deletingSource = source }
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        HostSourceEditorDialog(
            initialSource = null,
            onDismiss = { showAddDialog = false },
            onSave = { label, url, allowEnabled, redirectEnabled ->
                showAddDialog = false
                scope.launch(Dispatchers.IO) {
                    val source = HostsSource().apply {
                        this.label = label
                        this.url = url
                        this.isEnabled = true
                        this.isAllowEnabled = allowEnabled
                        this.isRedirectEnabled = redirectEnabled
                    }
                    db.hostsSourceDao().insert(source)
                }
            }
        )
    }

    editingSource?.let { source ->
        HostSourceEditorDialog(
            initialSource = source,
            onDismiss = { editingSource = null },
            onSave = { label, url, allowEnabled, redirectEnabled ->
                editingSource = null
                scope.launch(Dispatchers.IO) {
                    val updated = HostsSource().apply {
                        id = source.id
                        this.label = label
                        this.url = url
                        isEnabled = source.isEnabled
                        isAllowEnabled = allowEnabled
                        isRedirectEnabled = redirectEnabled
                        localModificationDate = source.localModificationDate
                        onlineModificationDate = source.onlineModificationDate
                        entityTag = source.entityTag
                        size = source.size
                    }
                    db.hostsSourceDao().update(updated)
                }
            }
        )
    }

    deletingSource?.let { source ->
        AlertDialog(
            onDismissRequest = { deletingSource = null },
            title = { Text(stringResource(R.string.checkbox_list_context_delete)) },
            text = { Text(source.label.ifBlank { source.url }) },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.confirm()
                        deletingSource = null
                        scope.launch(Dispatchers.IO) {
                            db.hostsSourceDao().delete(source)
                        }
                    }
                ) {
                    Text(stringResource(R.string.checkbox_list_context_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingSource = null }) {
                    Text(stringResource(R.string.button_cancel))
                }
            }
        )
    }

    syncError?.let { errorMessage ->
        AlertDialog(
            onDismissRequest = { syncError = null },
            title = { Text(stringResource(R.string.status_failure)) },
            text = { Text(errorMessage) },
            confirmButton = {
                TextButton(onClick = { syncError = null }) {
                    Text(stringResource(R.string.button_close))
                }
            }
        )
    }
}

@Composable
private fun HostSourceCard(
    source: HostsSource,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val numberFormat = remember { NumberFormat.getIntegerInstance() }
    val countText = if (source.size > 0) {
        stringResource(R.string.hosts_count, numberFormat.format(source.size))
    } else {
        stringResource(R.string.hosts_not_available)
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
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = source.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = source.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = source.isEnabled,
                    onCheckedChange = onToggleEnabled
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = countText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (source.isAllowEnabled) {
                        SourceBadge(stringResource(R.string.source_edit_format_allow_list))
                    }
                    if (source.isRedirectEnabled) {
                        SourceBadge(stringResource(R.string.lists_tab_redirected))
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.checkbox_list_context_edit)
                        )
                    }
                    if (source.id != HostsSource.USER_SOURCE_ID) {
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
}

@Composable
private fun SourceBadge(text: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun HostSourceEditorDialog(
    initialSource: HostsSource?,
    onDismiss: () -> Unit,
    onSave: (label: String, url: String, allowEnabled: Boolean, redirectEnabled: Boolean) -> Unit
) {
    val context = LocalContext.current
    var label by remember(initialSource) { mutableStateOf(initialSource?.label ?: "") }
    var url by remember(initialSource) { mutableStateOf(initialSource?.url ?: "https://") }
    var allowEnabled by remember(initialSource) { mutableStateOf(initialSource?.isAllowEnabled ?: false) }
    var redirectEnabled by remember(initialSource) { mutableStateOf(initialSource?.isRedirectEnabled ?: false) }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Some providers do not support persistable permissions
            }
            url = uri.toString()
            if (label.isBlank()) {
                label = uri.lastPathSegment?.substringAfterLast('/') ?: "Local hosts"
            }
        }
    }

    val trimmedLabel = label.trim()
    val trimmedUrl = url.trim()
    val isUrlValid = HostsSource.isValidUrl(trimmedUrl)
    val canSave = trimmedLabel.isNotEmpty() && isUrlValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initialSource == null) R.string.hosts_add_dialog_title
                    else R.string.hosts_edit_dialog_title
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.source_edit_label)) },
                    singleLine = true,
                    isError = label.isNotEmpty() && trimmedLabel.isEmpty(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.source_edit_url_location)) },
                    singleLine = true,
                    isError = url.isNotEmpty() && url != "https://" && !isUrlValid,
                    supportingText = if (url.isNotEmpty() && url != "https://" && !isUrlValid) {
                        { Text(stringResource(R.string.source_edit_location_invalid)) }
                    } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedButton(
                    onClick = { openDocumentLauncher.launch(arrayOf("text/plain", "*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.source_edit_file))
                }

                val dialogHaptics = rememberMinatoHaptics()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.source_edit_format_allow_list),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = allowEnabled,
                        onCheckedChange = {
                            dialogHaptics.toggle(it)
                            allowEnabled = it
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.source_edit_redirected_hosts),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = redirectEnabled,
                        onCheckedChange = {
                            dialogHaptics.toggle(it)
                            redirectEnabled = it
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(trimmedLabel, trimmedUrl, allowEnabled, redirectEnabled) },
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

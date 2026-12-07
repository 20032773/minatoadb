@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.adaway.ui.compose.update

import android.text.format.DateFormat
import android.text.format.Formatter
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.model.update.ApkDownloads
import org.adaway.model.update.Manifest
import org.adaway.ui.compose.theme.ExpressiveShapes
import org.adaway.ui.compose.theme.MorphingExpressiveBadge
import org.adaway.ui.compose.theme.rememberMinatoHaptics
import timber.log.Timber
import java.io.IOException
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val updateModel = remember(appContext) {
        (appContext as AdAwayApplication).updateModel
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val manifest by updateModel.manifest.collectAsState()
    var isChecking by remember { mutableStateOf(false) }
    var checkFailed by remember { mutableStateOf(false) }

    var isDownloading by remember { mutableStateOf(false) }
    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var totalBytes by remember { mutableLongStateOf(-1L) }

    var downloads by remember { mutableStateOf<List<ApkDownloads.Download>>(emptyList()) }
    val haptics = rememberMinatoHaptics()

    fun refreshDownloads() {
        scope.launch {
            downloads = withContext(Dispatchers.IO) {
                ApkDownloads.list(appContext)
            }
        }
    }

    fun checkForUpdates() {
        if (isChecking || isDownloading) return
        haptics.click()
        isChecking = true
        checkFailed = false
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                updateModel.checkForUpdate()
            }
            isChecking = false
            checkFailed = !ok
            if (ok) {
                haptics.confirm()
            } else {
                haptics.reject()
                snackbarHostState.showSnackbar(context.getString(R.string.update_check_failed))
            }
        }
    }

    fun downloadAndInstall(targetManifest: Manifest) {
        if (isDownloading) return
        haptics.click()
        isDownloading = true
        downloadedBytes = 0L
        totalBytes = -1L
        scope.launch {
            val installer = withContext(Dispatchers.IO) {
                try {
                    updateModel.download(targetManifest) { downloaded, total ->
                        scope.launch(Dispatchers.Main) {
                            downloadedBytes = downloaded
                            totalBytes = total
                        }
                    }
                } catch (e: IOException) {
                    Timber.w(e, "Failed to download the update.")
                    null
                }
            }
            isDownloading = false
            refreshDownloads()
            if (installer != null) {
                try {
                    ApkDownloads.install(context, installer)
                } catch (e: RuntimeException) {
                    Timber.w(e, "Failed to open the package installer.")
                }
            } else {
                snackbarHostState.showSnackbar(context.getString(R.string.update_download_failed))
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshDownloads()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        refreshDownloads()
        checkForUpdates()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.update_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.welcome_back_button)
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val currentManifest = manifest
            val updateAvailable = currentManifest != null && currentManifest.updateAvailable

            // Status & Check card (M3E hero card + morphing badge + wavy progress)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(32.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (updateAvailable) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (isChecking) {
                            ContainedLoadingIndicator(modifier = Modifier.size(56.dp))
                        } else {
                            MorphingExpressiveBadge(
                                targetShape = if (updateAvailable) ExpressiveShapes.SOFT_BURST else ExpressiveShapes.COOKIE_12,
                                containerColor = if (updateAvailable) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer
                                },
                                modifier = Modifier.size(56.dp)
                            ) {
                                Icon(
                                    imageVector = if (updateAvailable) {
                                        Icons.Filled.SystemUpdate
                                    } else {
                                        Icons.Filled.CheckCircle
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp),
                                    tint = if (updateAvailable) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                )
                            }
                        }
                        Column {
                            val headerText = when {
                                isDownloading -> stringResource(R.string.update_updating_header)
                                isChecking -> stringResource(R.string.update_checking_header)
                                updateAvailable -> stringResource(R.string.update_update_available_header)
                                checkFailed -> stringResource(R.string.update_check_failed_header)
                                else -> stringResource(R.string.update_up_to_date_header)
                            }
                            Text(
                                text = headerText,
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = if (updateAvailable) {
                                    stringResource(
                                        R.string.update_new_version,
                                        currentManifest.version,
                                        updateModel.versionName
                                    )
                                } else {
                                    stringResource(
                                        R.string.update_current_version,
                                        updateModel.versionName
                                    )
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (isDownloading) {
                        if (totalBytes > 0L) {
                            val progress = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            LinearWavyProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = stringResource(
                                    R.string.update_progress_label,
                                    Formatter.formatShortFileSize(context, downloadedBytes),
                                    Formatter.formatShortFileSize(context, totalBytes)
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (updateAvailable) {
                                Button(
                                    onClick = { downloadAndInstall(currentManifest) },
                                    shapes = ButtonDefaults.shapes()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.update_update_button))
                                }
                            }
                            OutlinedButton(
                                enabled = !isChecking,
                                onClick = { checkForUpdates() },
                                shapes = ButtonDefaults.shapes()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    stringResource(
                                        if (isChecking) {
                                            R.string.update_checking_button
                                        } else {
                                            R.string.update_check_button
                                        }
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Latest release & changelog card
            if (currentManifest != null && currentManifest.changelog.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(
                                if (updateAvailable) {
                                    R.string.update_new_changelog_title
                                } else {
                                    R.string.update_last_changelog_title
                                }
                            ) + " (${currentManifest.version})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = currentManifest.changelog.trim(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Downloaded APK installers card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.update_versions_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (downloads.isEmpty()) {
                            stringResource(R.string.update_versions_no_installer)
                        } else {
                            stringResource(R.string.update_versions_summary)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    downloads.forEachIndexed { index, download ->
                        if (index > 0) {
                            HorizontalDivider()
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = download.version,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                val sizeText = stringResource(
                                    R.string.update_version_installer,
                                    Formatter.formatShortFileSize(context, download.size)
                                )
                                val dateText = if (download.date > 0L) {
                                    " · " + DateFormat.getMediumDateFormat(context)
                                        .format(Date(download.date))
                                } else {
                                    ""
                                }
                                Text(
                                    text = sizeText + dateText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilledTonalButton(
                                    enabled = !isDownloading,
                                    onClick = {
                                        try {
                                            ApkDownloads.install(context, download.file)
                                        } catch (e: RuntimeException) {
                                            Timber.w(e, "Failed to open the package installer.")
                                        }
                                    }
                                ) {
                                    Text(stringResource(R.string.update_version_install))
                                }
                                IconButton(
                                    enabled = !isDownloading,
                                    onClick = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                ApkDownloads.remove(download.file)
                                            }
                                            refreshDownloads()
                                            snackbarHostState.showSnackbar(
                                                context.getString(R.string.update_versions_deleted)
                                            )
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.update_version_delete)
                                    )
                                }
                            }
                        }
                    }

                    if (downloads.isNotEmpty()) {
                        val totalSize = downloads.sumOf { it.size }
                        Spacer(modifier = Modifier.height(4.dp))
                        TextButton(
                            enabled = !isDownloading,
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        ApkDownloads.removeAll(appContext)
                                    }
                                    refreshDownloads()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.update_versions_deleted)
                                    )
                                }
                            }
                        ) {
                            Text(
                                stringResource(
                                    R.string.update_versions_delete_all,
                                    Formatter.formatShortFileSize(context, totalSize)
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

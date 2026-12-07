@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.adaway.ui.compose.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.model.vpn.AppKeys
import org.adaway.model.vpn.DnsStats
import org.adaway.ui.compose.theme.rememberMinatoHaptics
import java.text.DateFormat
import java.text.NumberFormat
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

private data class StatsUiState(
    val snapshot: DnsStats.Snapshot,
    val appLabels: Map<String, String>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    onBack: () -> Unit,
    onCheckDomain: (String) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as AdAwayApplication
    val dnsStats = remember(app) { app.adBlockModel.stats }
    val scope = rememberCoroutineScope()

    var refreshTrigger by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(dnsStats != null) }
    var uiState by remember { mutableStateOf<StatsUiState?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(dnsStats, refreshTrigger) {
        if (dnsStats == null) {
            isLoading = false
            uiState = null
            return@LaunchedEffect
        }
        isLoading = true
        uiState = withContext(Dispatchers.IO) {
            val snap = dnsStats.snapshot(7, 20)
            val labels = snap.topApps.associate { entry ->
                entry.name to AppKeys.getLabel(context, entry.name)
            }
            StatsUiState(snapshot = snap, appLabels = labels)
        }
        isLoading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.button_close)
                        )
                    }
                },
                actions = {
                    if (dnsStats != null) {
                        IconButton(onClick = { refreshTrigger++ }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh"
                            )
                        }
                        IconButton(onClick = { showResetDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.RestartAlt,
                                contentDescription = stringResource(R.string.stats_reset)
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (dnsStats == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.stats_vpn_only),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else if (isLoading && uiState == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                ContainedLoadingIndicator()
            }
        } else {
            val state = uiState ?: return@Scaffold
            val snapshot = state.snapshot
            val numberFormat = remember { NumberFormat.getIntegerInstance() }
            val sinceDate = remember(snapshot.since) {
                DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(snapshot.since))
            }
            val maxHostBlocked = remember(snapshot.topBlockedHosts) {
                snapshot.topBlockedHosts.maxOfOrNull { it.blocked }?.coerceAtLeast(1L) ?: 1L
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "summary_cards") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SummaryStatCard(
                            title = stringResource(R.string.stats_today),
                            blocked = snapshot.today.blocked,
                            total = snapshot.today.total,
                            numberFormat = numberFormat,
                            modifier = Modifier.weight(1f)
                        )
                        SummaryStatCard(
                            title = stringResource(R.string.stats_period_30_days),
                            blocked = snapshot.blocked,
                            total = snapshot.total,
                            numberFormat = numberFormat,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                item(key = "since_caption") {
                    Text(
                        text = stringResource(R.string.stats_since, sinceDate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                item(key = "bar_chart") {
                    SevenDayBarChartCard(
                        days = snapshot.days,
                        numberFormat = numberFormat
                    )
                }

                item(key = "top_domains_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.stats_top_hosts),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.stats_top_hosts_summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (snapshot.topBlockedHosts.isEmpty()) {
                    item(key = "top_domains_empty") {
                        Text(
                            text = stringResource(R.string.stats_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    items(snapshot.topBlockedHosts, key = { "host_${it.name}" }) { entry ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onCheckDomain(entry.name) },
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = numberFormat.format(entry.blocked),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { (entry.blocked.toFloat() / maxHostBlocked.toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(CircleShape)
                                )
                            }
                        }
                    }
                }

                item(key = "top_apps_header") {
                    Text(
                        text = stringResource(R.string.stats_top_apps),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (snapshot.topApps.isEmpty()) {
                    item(key = "top_apps_empty") {
                        Text(
                            text = stringResource(R.string.stats_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    items(snapshot.topApps, key = { "app_${it.name}" }) { entry ->
                        val label = state.appLabels[entry.name] ?: entry.name
                        val pct = formatBlockRate(entry.blocked, entry.total)
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.stats_app_requests,
                                            numberFormat.format(entry.total)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = numberFormat.format(entry.blocked),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = pct,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showResetDialog && dnsStats != null) {
        val haptics = rememberMinatoHaptics()
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(stringResource(R.string.stats_reset)) },
            text = { Text(stringResource(R.string.stats_reset_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.confirm()
                        showResetDialog = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                dnsStats.reset()
                            }
                            refreshTrigger++
                        }
                    }
                ) {
                    Text(stringResource(R.string.stats_reset_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.button_cancel))
                }
            }
        )
    }
}

@Composable
private fun SummaryStatCard(
    title: String,
    blocked: Long,
    total: Long,
    numberFormat: NumberFormat,
    modifier: Modifier = Modifier
) {
    val rate = formatBlockRate(blocked, total)
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = numberFormat.format(blocked),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(
                    R.string.stats_today_summary,
                    numberFormat.format(total),
                    rate
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SevenDayBarChartCard(
    days: List<DnsStats.Day>,
    numberFormat: NumberFormat
) {
    val blockedColor = MaterialTheme.colorScheme.primary
    val allowedColor = MaterialTheme.colorScheme.surfaceVariant
    val maxTotal = remember(days) {
        days.maxOfOrNull { it.total }?.coerceAtLeast(1L) ?: 1L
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.stats_last_days),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendDot(color = blockedColor, label = stringResource(R.string.stats_legend_blocked))
                    LegendDot(color = allowedColor, label = stringResource(R.string.stats_legend_total))
                }
            }

            if (days.isNotEmpty()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                ) {
                    val slotWidth = size.width / days.size
                    val barWidth = (slotWidth * 0.52f).coerceAtLeast(8.dp.toPx())
                    val cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())

                    days.forEachIndexed { index, day ->
                        val left = index * slotWidth + (slotWidth - barWidth) / 2f
                        val totalFraction = (day.total.toFloat() / maxTotal.toFloat()).coerceIn(0f, 1f)
                        val blockedFraction = (day.blocked.toFloat() / maxTotal.toFloat()).coerceIn(0f, totalFraction)

                        val totalHeight = size.height * totalFraction
                        val blockedHeight = size.height * blockedFraction

                        if (totalHeight > 0f) {
                            drawRoundRect(
                                color = allowedColor,
                                topLeft = Offset(left, size.height - totalHeight),
                                size = Size(barWidth, totalHeight),
                                cornerRadius = cornerRadius
                            )
                        }
                        if (blockedHeight > 0f) {
                            drawRoundRect(
                                color = blockedColor,
                                topLeft = Offset(left, size.height - blockedHeight),
                                size = Size(barWidth, blockedHeight),
                                cornerRadius = cornerRadius
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    days.forEach { day ->
                        val dayLabel = day.date.dayOfWeek.getDisplayName(
                            TextStyle.SHORT,
                            Locale.getDefault()
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = dayLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                            Text(
                                text = numberFormat.format(day.blocked),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(
    color: androidx.compose.ui.graphics.Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatBlockRate(blocked: Long, total: Long): String {
    if (total <= 0L) return "0%"
    val percent = (blocked * 100.0) / total.toDouble()
    return String.format(Locale.getDefault(), "%.1f%%", percent)
}

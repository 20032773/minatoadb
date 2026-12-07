@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.adaway.ui.compose.check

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.db.AppDatabase
import org.adaway.db.entity.HostEntry
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostRuleMatch
import org.adaway.db.entity.HostsSource
import org.adaway.db.entity.ListType
import org.adaway.model.error.HostErrorException
import org.adaway.model.vpn.VpnModel
import org.adaway.ui.check.DomainNames
import org.adaway.ui.compose.theme.rememberMinatoHaptics

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DomainCheckScreen(
    initialDomain: String = "",
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as AdAwayApplication
    val db = remember(context) { AppDatabase.getInstance(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val keyboardController = LocalSoftwareKeyboardController.current

    var input by rememberSaveable { mutableStateOf(initialDomain) }
    var checkedHost by rememberSaveable { mutableStateOf("") }
    var isInvalid by remember { mutableStateOf(false) }
    var isChecking by remember { mutableStateOf(false) }
    var hasChecked by remember { mutableStateOf(false) }
    var verdictEntry by remember { mutableStateOf<HostEntry?>(null) }
    var matchingRules by remember { mutableStateOf<List<HostRuleMatch>>(emptyList()) }
    val haptics = rememberMinatoHaptics()

    suspend fun performCheck(rawInput: String) {
        val normalized = DomainNames.normalize(rawInput)
        if (normalized.isEmpty()) {
            haptics.reject()
            isInvalid = true
            hasChecked = false
            return
        }
        isInvalid = false
        isChecking = true
        checkedHost = normalized
        val (entry, rules) = withContext(Dispatchers.IO) {
            val candidates = DomainNames.candidates(normalized)
            val foundRules = db.hostsListItemDao().findRules(candidates)
            val adBlockModel = app.adBlockModel
            val foundEntry = (adBlockModel as? VpnModel)?.checkHost(normalized)
                ?: db.hostEntryDao().getEntry(normalized)
            Pair(foundEntry, foundRules)
        }
        verdictEntry = entry
        matchingRules = rules
        hasChecked = true
        isChecking = false
        haptics.tick()
    }

    LaunchedEffect(initialDomain) {
        if (initialDomain.isNotBlank()) {
            performCheck(initialDomain)
        }
    }

    fun updateUserRule(type: ListType?) {
        if (checkedHost.isBlank()) return
        haptics.confirm()
        scope.launch {
            withContext(Dispatchers.IO) {
                val dao = db.hostsListItemDao()
                if (type == null) {
                    dao.deleteUserFromHost(checkedHost)
                } else {
                    val existingId = dao.getHostId(checkedHost).orElse(0)
                    val item = HostListItem().apply {
                        id = existingId
                        host = checkedHost
                        this.type = type
                        isEnabled = true
                        redirection = null
                        sourceId = HostsSource.USER_SOURCE_ID
                    }
                    dao.insert(item)
                }
                db.hostEntryDao().sync()
                val adBlockModel = app.adBlockModel
                if (adBlockModel.isAppliedNow) {
                    try {
                        adBlockModel.apply()
                    } catch (_: HostErrorException) {
                        // DB is synced even if VPN cannot be re-applied immediately
                    }
                }
            }
            performCheck(checkedHost)
            val msg = when (type) {
                ListType.ALLOWED -> "${context.getString(R.string.domain_check_allowed)}: $checkedHost"
                ListType.BLOCKED -> "${context.getString(R.string.domain_check_blocked)}: $checkedHost"
                else -> "${context.getString(R.string.domain_check_remove_user_rule)}: $checkedHost"
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.domain_check_title)) },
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
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "intro") {
                Text(
                    text = stringResource(R.string.domain_check_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item(key = "input_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            if (isInvalid) isInvalid = false
                        },
                        label = { Text(stringResource(R.string.domain_check_hint)) },
                        singleLine = true,
                        isError = isInvalid,
                        supportingText = if (isInvalid) {
                            { Text(stringResource(R.string.domain_check_invalid)) }
                        } else null,
                        trailingIcon = if (input.isNotEmpty()) {
                            {
                                IconButton(onClick = {
                                    input = ""
                                    isInvalid = false
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.button_close)
                                    )
                                }
                            }
                        } else null,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                scope.launch { performCheck(input) }
                            }
                        ),
                        modifier = Modifier.weight(1f)
                    )

                    Button(
                        onClick = {
                            keyboardController?.hide()
                            scope.launch { performCheck(input) }
                        },
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        Text(stringResource(R.string.domain_check_button))
                    }
                }
            }

            if (isChecking) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ContainedLoadingIndicator()
                    }
                }
            } else if (hasChecked) {
                item(key = "verdict_card") {
                    VerdictCard(
                        host = checkedHost,
                        entry = verdictEntry,
                        rules = matchingRules
                    )
                }

                item(key = "quick_actions") {
                    val hasUserRule = matchingRules.any {
                        it.sourceId == HostsSource.USER_SOURCE_ID && it.host == checkedHost
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(onClick = { updateUserRule(ListType.ALLOWED) }) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.domain_check_allow))
                        }

                        FilledTonalButton(onClick = { updateUserRule(ListType.BLOCKED) }) {
                            Icon(
                                imageVector = Icons.Default.Block,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.domain_check_block))
                        }

                        if (hasUserRule) {
                            OutlinedButton(onClick = { updateUserRule(null) }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.domain_check_remove_user_rule))
                            }
                        }
                    }
                }

                item(key = "rules_header") {
                    Text(
                        text = stringResource(R.string.domain_check_rules_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (matchingRules.isEmpty()) {
                    item(key = "rules_empty") {
                        Text(
                            text = stringResource(R.string.domain_check_not_listed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    itemsIndexed(
                        items = matchingRules,
                        key = { index, it -> "${index}_${it.sourceId}_${it.host}_${it.type}" }
                    ) { _, rule ->
                        MatchingRuleCard(rule = rule)
                    }
                }
            }
        }
    }
}

@Composable
private fun VerdictCard(
    host: String,
    entry: HostEntry?,
    rules: List<HostRuleMatch>
) {
    val type = entry?.type ?: ListType.ALLOWED
    val (containerColor, contentColor, icon, title) = when (type) {
        ListType.BLOCKED -> Quadruple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Default.Block,
            stringResource(R.string.domain_check_blocked)
        )
        ListType.REDIRECTED -> Quadruple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.AutoMirrored.Filled.AltRoute,
            stringResource(R.string.domain_check_redirected)
        )
        ListType.ALLOWED -> Quadruple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Default.CheckCircle,
            stringResource(R.string.domain_check_allowed)
        )
    }

    val wildcardRule = remember(rules, host) {
        rules.firstOrNull {
            it.enabled && it.sourceEnabled && it.getType() == ListType.BLOCKED && it.host.startsWith("*.")
        }
    }

    val detail = when (type) {
        ListType.BLOCKED -> if (wildcardRule != null && rules.none { it.enabled && it.sourceEnabled && it.host == host }) {
            stringResource(R.string.domain_check_blocked_by_wildcard, wildcardRule.host)
        } else {
            stringResource(R.string.domain_check_blocked_detail)
        }
        ListType.REDIRECTED -> stringResource(
            R.string.domain_check_redirected_detail,
            entry?.redirection.orEmpty()
        )
        ListType.ALLOWED -> if (rules.isNotEmpty()) {
            stringResource(R.string.domain_check_allowed_detail)
        } else {
            stringResource(R.string.domain_check_not_listed)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
            }
            Text(
                text = host,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                color = contentColor
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor
            )
        }
    }
}

@Composable
private fun MatchingRuleCard(rule: HostRuleMatch) {
    val ruleType = rule.getType()
    val isActive = rule.enabled && rule.sourceEnabled
    val typeLabel = when (ruleType) {
        ListType.BLOCKED -> stringResource(R.string.domain_check_rule_blocked)
        ListType.ALLOWED -> stringResource(R.string.domain_check_rule_allowed)
        ListType.REDIRECTED -> {
            val base = stringResource(R.string.domain_check_rule_redirected)
            if (!rule.redirection.isNullOrBlank()) "$base → ${rule.redirection}" else base
        }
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
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = rule.host,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = when (ruleType) {
                        ListType.BLOCKED -> MaterialTheme.colorScheme.errorContainer
                        ListType.ALLOWED -> MaterialTheme.colorScheme.primaryContainer
                        ListType.REDIRECTED -> MaterialTheme.colorScheme.tertiaryContainer
                    }
                ) {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = when (ruleType) {
                            ListType.BLOCKED -> MaterialTheme.colorScheme.onErrorContainer
                            ListType.ALLOWED -> MaterialTheme.colorScheme.onPrimaryContainer
                            ListType.REDIRECTED -> MaterialTheme.colorScheme.onTertiaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = rule.sourceLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (isActive) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Text(
                        text = if (isActive) {
                            stringResource(R.string.status_enabled)
                        } else {
                            stringResource(R.string.domain_check_rule_disabled)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)

package org.adaway.ui.compose.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import org.adaway.AdAwayApplication
import org.adaway.db.AppDatabase
import org.adaway.helper.PreferenceHelper
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.util.PrivateDnsUtils

/**
 * Holds cached reactive state for [HomeScreen] so returning from secondary screens
 * renders frame 0 with accurate counts and layout (zero 0 -> N flicker or height jump).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AdAwayApplication
    private val db = AppDatabase.getInstance(application)

    val adBlockMethod: StateFlow<AdBlockMethod> = PreferenceHelper.observeAdBlockMethod(application)
        .stateIn(viewModelScope, SharingStarted.Eagerly, PreferenceHelper.getAdBlockMethod(application))

    val blockedCount: StateFlow<Int> = db.hostsListItemDao().observeBlockedHostCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val allowedCount: StateFlow<Int> = db.hostsListItemDao().observeAllowedHostCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val redirectCount: StateFlow<Int> = db.hostsListItemDao().observeRedirectHostCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val upToDateSources: StateFlow<Int> = db.hostsSourceDao().observeUpToDateCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val outdatedSources: StateFlow<Int> = db.hostsSourceDao().observeOutdatedCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val strictPrivateDns: StateFlow<String?> = adBlockMethod
        .flatMapLatest { method ->
            app.adBlockModel.isApplied.combine(adBlockMethod) { _, currentMethod -> currentMethod }
        }
        .mapLatest { method ->
            if (method == AdBlockMethod.VPN) {
                PrivateDnsUtils.getStrictModeServer(application)
            } else {
                null
            }
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val startedAt: StateFlow<Long> = adBlockMethod
        .flatMapLatest { method -> PreferenceHelper.observeStartedAt(application, method) }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            when (PreferenceHelper.getAdBlockMethod(application)) {
                AdBlockMethod.VPN -> PreferenceHelper.getVpnStartedAt(application)
                AdBlockMethod.ROOT -> PreferenceHelper.getRootStartedAt(application)
                AdBlockMethod.UNDEFINED -> 0L
            }
        )
}

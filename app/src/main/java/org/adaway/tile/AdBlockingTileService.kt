package org.adaway.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.model.adblocking.AdBlockModel
import org.adaway.model.error.HostErrorException
import org.adaway.ui.home.HomeActivity
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

class AdBlockingTileService : TileService() {
    private val toggling = AtomicBoolean(false)
    private var listeningScope: CoroutineScope? = null

    override fun onTileAdded() {
        updateTile()
    }

    override fun onStartListening() {
        listeningScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        listeningScope = scope
        val model = getModel()
        scope.launch {
            model.isApplied.collect { updateTile() }
        }
        scope.launch {
            model.pausedUntil.collect { updateTile() }
        }
    }

    override fun onStopListening() {
        listeningScope?.cancel()
        listeningScope = null
    }

    override fun onClick() {
        val model = getModel()
        if (model.method == AdBlockMethod.VPN &&
            !model.isApplied.value &&
            VpnService.prepare(this) != null
        ) {
            openApp()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            toggleAdBlocking()
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val model = getModel()
        val paused = model.isPaused
        val adBlocked = model.isApplied.value && !paused
        tile.state = if (adBlocked) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = if (paused) getString(R.string.tile_paused) else null
        tile.updateTile()
    }

    private suspend fun toggleAdBlocking() {
        if (!toggling.compareAndSet(false, true)) return
        val model = getModel()
        try {
            when {
                model.isPaused -> model.resume()
                model.isApplied.value -> model.revert()
                else -> model.apply()
            }
        } catch (e: HostErrorException) {
            Timber.w(e, "Failed to toggle ad-blocking.")
            withContext(Dispatchers.Main) { openApp() }
        } finally {
            toggling.set(false)
        }
    }

    private fun openApp() {
        val intent = Intent(this, HomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            startActivityAndCollapseLegacy(intent)
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun startActivityAndCollapseLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    private fun getModel(): AdBlockModel = (application as AdAwayApplication).adBlockModel
}

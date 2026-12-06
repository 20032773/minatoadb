package org.adaway.broadcast

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.adaway.AdAwayApplication
import org.adaway.helper.PreferenceHelper
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.model.update.ApkDownloads
import org.adaway.vpn.VpnServiceControls
import timber.log.Timber

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED == intent.action) {
            val vpnStarted = VpnServiceControls.isStarted(context)
            val application = context.applicationContext as AdAwayApplication
            val versionName = application.updateModel.versionName
            Timber.d("UpdateReceiver invoked")
            Timber.i("Application update to version %s", versionName)
            val result = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    ApkDownloads.removeAll(context)
                } finally {
                    result.finish()
                }
            }
            when (PreferenceHelper.getAdBlockMethod(context)) {
                AdBlockMethod.ROOT -> application.adBlockModel
                AdBlockMethod.VPN -> if (vpnStarted && VpnService.prepare(context) == null) {
                    Timber.i("Restarting VPN service stopped by the application update.")
                    VpnServiceControls.start(context)
                }
                else -> {}
            }
        }
    }
}

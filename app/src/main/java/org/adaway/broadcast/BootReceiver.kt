package org.adaway.broadcast

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import org.adaway.helper.PreferenceHelper
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.vpn.VpnServiceControls
import timber.log.Timber

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Intent.ACTION_BOOT_COMPLETED == intent.action) {
            Timber.d("BootReceiver invoked.")
            val adBlockMethod = PreferenceHelper.getAdBlockMethod(context)
            if (adBlockMethod == AdBlockMethod.VPN && PreferenceHelper.getVpnServiceOnBoot(context)) {
                val prepareIntent = VpnService.prepare(context)
                if (prepareIntent != null) {
                    context.startActivity(prepareIntent)
                }
                VpnServiceControls.start(context)
            }
        }
    }
}

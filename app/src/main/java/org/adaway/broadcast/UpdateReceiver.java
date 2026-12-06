package org.adaway.broadcast;

import static android.content.Intent.ACTION_MY_PACKAGE_REPLACED;
import static org.adaway.model.adblocking.AdBlockMethod.ROOT;
import static org.adaway.model.adblocking.AdBlockMethod.VPN;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.adaway.AdAwayApplication;
import org.adaway.helper.PreferenceHelper;
import org.adaway.model.adblocking.AdBlockMethod;
import org.adaway.vpn.VpnServiceControls;

import timber.log.Timber;

/**
 * This broadcast receiver is executed at application update.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class UpdateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            // Read the VPN status before anything resets it: the update killed the VPN service
            boolean vpnStarted = VpnServiceControls.isStarted(context);
            AdAwayApplication application = (AdAwayApplication) context.getApplicationContext();
            String versionName = application.getUpdateModel().getVersionName();
            Timber.d("UpdateReceiver invoked");
            Timber.i("Application update to version %s", versionName);
            // The installer of this update (and any older one) is not needed any more
            PendingResult result = goAsync();
            org.adaway.util.AppExecutors.getInstance().diskIO().execute(() -> {
                try {
                    org.adaway.model.update.ApkDownloads.removeAll(context);
                } finally {
                    result.finish();
                }
            });
            AdBlockMethod adBlockMethod = PreferenceHelper.getAdBlockMethod(context);
            if (adBlockMethod == ROOT) {
                // Building the root model replaces the web server and tcpdump of the previous version
                application.getAdBlockModel();
            } else if (adBlockMethod == VPN && vpnStarted
                    && android.net.VpnService.prepare(context) == null) {
                Timber.i("Restarting VPN service stopped by the application update.");
                VpnServiceControls.start(context);
            }
        }
    }
}

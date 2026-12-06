package org.adaway

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import com.topjohnwu.superuser.Shell
import org.adaway.helper.NotificationHelper
import org.adaway.helper.PreferenceHelper
import org.adaway.model.adblocking.AdBlockModel
import org.adaway.model.source.SourceModel
import org.adaway.model.update.UpdateModel
import org.adaway.model.vpn.VpnModel
import org.adaway.util.log.ApplicationLog

class AdAwayApplication : Application() {
    lateinit var sourceModel: SourceModel
        private set

    lateinit var updateModel: UpdateModel
        private set

    private var _adBlockModel: AdBlockModel? = null

    val adBlockModel: AdBlockModel
        @Synchronized
        get() {
            val method = PreferenceHelper.getAdBlockMethod(this)
            val current = _adBlockModel
            if (current == null || current.method != method) {
                if (current is VpnModel) {
                    current.release()
                }
                _adBlockModel = AdBlockModel.build(this, method)
            }
            return _adBlockModel!!
        }

    override fun onCreate() {
        super.onCreate()
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectLeakedRegistrationObjects()
                    .detectFileUriExposure()
                    .penaltyLog()
                    .build()
            )
        }
        ApplicationLog.init(this)
        NotificationHelper.createNotificationChannels(this)
        DynamicColors.applyToActivitiesIfAvailable(
            this,
            DynamicColorsOptions.Builder()
                .setPrecondition { activity, _ -> PreferenceHelper.getDynamicColors(activity) }
                .build()
        )
        DynamicColors.applyToActivitiesIfAvailable(
            this,
            DynamicColorsOptions.Builder()
                .setContentBasedSource(ADAWAY_SEED_COLOR)
                .setPrecondition { activity, _ -> !PreferenceHelper.getDynamicColors(activity) }
                .build()
        )
        sourceModel = SourceModel(this)
        updateModel = UpdateModel(this)
    }

    companion object {
        const val ADAWAY_SEED_COLOR = 0xFFB71C1C.toInt()

        init {
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_MOUNT_MASTER)
                    .setTimeout(30)
            )
        }
    }
}

package org.adaway.vpn.worker

import android.app.PendingIntent
import android.app.PendingIntent.FLAG_CANCEL_CURRENT
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo.FLAG_SYSTEM
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.OsConstants.AF_INET
import android.system.OsConstants.AF_INET6
import org.adaway.helper.PreferenceHelper
import org.adaway.ui.home.HomeActivity
import org.adaway.vpn.dns.DnsServerMapper
import timber.log.Timber

/**
 * This utility class is in charge of establishing a new VPN interface.
 *
 * @author Bruce BUJON
 */
object VpnBuilder {
    /**
     * Establish the VPN interface.
     *
     * @param service         The VPN service to create interface.
     * @param dnsServerMapper The DNS server mapper used to configure VPN address and routes.
     * @return The VPN interface.
     */
    @JvmStatic
    @Throws(VpnNetworkException::class)
    fun establish(service: VpnService, dnsServerMapper: DnsServerMapper): ParcelFileDescriptor {
        Timber.d("Establishing VPN…")
        val builder = service.Builder()
        // Configure VPN address and DNS servers
        dnsServerMapper.configureVpn(service, builder)
        // Exclude applications from VPN according user preferences (all applications goes through VPN by default)
        excludeApplicationsFromVpn(service, builder)
        // Allow applications to bypass the VPN by programmatically binding to a network for compatibility
        builder.allowBypass()
        // Set file descriptor in blocking mode as worker has a dedicated thread
        builder.setBlocking(true)
        // Set the VPN to unmetered
        builder.setMetered(false)
        // Explicitly allow both families to prevent a family being blocked if no DNS server is found with it
        builder.allowFamily(AF_INET)
        builder.allowFamily(AF_INET6)
        // Create a new interface.
        val pfd = builder
            .setSession("MinatoADB")
            .setConfigureIntent(
                PendingIntent.getActivity(
                    service,
                    1,
                    Intent(service, HomeActivity::class.java),
                    FLAG_CANCEL_CURRENT or FLAG_IMMUTABLE
                )
            )
            .establish()
            ?: // The VPN permission was revoked or another always-on VPN is active
            throw VpnNetworkException("Failed to establish VPN interface: application not prepared.")
        Timber.i("VPN established.")
        return pfd
    }

    private fun excludeApplicationsFromVpn(context: Context, builder: VpnService.Builder) {
        val packageManager = context.packageManager

        val self = context.applicationInfo
        val excludedApps = PreferenceHelper.getVpnExcludedApps(context)
        val vpnExcludedSystemApps = PreferenceHelper.getVpnExcludedSystemApps(context)
        val webBrowserPackageName = if (vpnExcludedSystemApps == "allExceptBrowsers") {
            getWebBrowserPackageName(packageManager)
        } else {
            emptySet()
        }

        val installedApplications = packageManager.getInstalledApplications(0)
        for (applicationInfo in installedApplications) {
            // Skip itself
            if (applicationInfo.packageName == self.packageName) {
                continue
            }
            val excluded = when {
                // Check system app
                (applicationInfo.flags and FLAG_SYSTEM) != 0 ->
                    vpnExcludedSystemApps == "all" ||
                        (vpnExcludedSystemApps == "allExceptBrowsers" && applicationInfo.packageName !in webBrowserPackageName)
                // Check user excluded applications
                applicationInfo.packageName in excludedApps -> true
                else -> false
            }
            if (excluded) {
                try {
                    builder.addDisallowedApplication(applicationInfo.packageName)
                } catch (e: PackageManager.NameNotFoundException) {
                    Timber.w(e, "Failed to exclude application %s from VPN.", applicationInfo.packageName)
                }
            }
        }
    }

    private fun getWebBrowserPackageName(packageManager: PackageManager): Set<String> {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse("https://isabrowser.adaway.org/")
        }
        val resolveInfoList = packageManager.queryIntentActivities(intent, 0)
        val packageNames = HashSet<String>()
        for (resolveInfo in resolveInfoList) {
            packageNames.add(resolveInfo.activityInfo.packageName)
        }

        packageNames.add("com.google.android.webview")
        packageNames.add("com.android.htmlviewer")
        packageNames.add("com.google.android.backuptransport")
        packageNames.add("com.google.android.gms")
        packageNames.add("com.google.android.gsf")

        return packageNames
    }
}

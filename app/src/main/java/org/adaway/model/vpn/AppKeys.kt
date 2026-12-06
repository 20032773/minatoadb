package org.adaway.model.vpn

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Process
import org.adaway.R
import java.util.concurrent.ConcurrentHashMap

/**
 * This object identifies the applications making DNS requests.
 *
 * An application is identified by a key: its package name, [SYSTEM_KEY] for the system
 * (the user IDs below the first application user ID are shared by the system components), or
 * [UNKNOWN_KEY] if the request owner could not be found.
 */
object AppKeys {
    /**
     * The key of the system components.
     */
    const val SYSTEM_KEY = "android"

    /**
     * The key of the unknown request owners.
     */
    const val UNKNOWN_KEY = ""

    /**
     * The application keys by user ID.
     */
    private val KEYS = ConcurrentHashMap<Int, String>()

    /**
     * The application labels by key.
     */
    private val LABELS = ConcurrentHashMap<String, String>()

    /**
     * Get the key of the application of a user ID.
     *
     * @param context The application context.
     * @param uid     The user ID, `-1` if unknown.
     * @return The application key.
     */
    @JvmStatic
    fun forUid(context: Context, uid: Int): String {
        if (uid < 0) {
            return UNKNOWN_KEY
        }
        if (uid % 100_000 < Process.FIRST_APPLICATION_UID) {
            return SYSTEM_KEY
        }
        return KEYS.computeIfAbsent(uid) { key ->
            val packages = context.packageManager.getPackagesForUid(key)
            if (packages.isNullOrEmpty()) {
                UNKNOWN_KEY
            } else if (packages.size == 1) {
                packages[0]
            } else {
                // Applications sharing a user ID are usually system components
                SYSTEM_KEY
            }
        }
    }

    /**
     * Forget the user IDs (applications were installed or removed).
     */
    @JvmStatic
    fun clearCache() {
        KEYS.clear()
        LABELS.clear()
    }

    /**
     * Get the label of an application.
     *
     * @param context The context.
     * @param key     The application key.
     * @return The application label.
     */
    @JvmStatic
    fun getLabel(context: Context, key: String): String {
        if (UNKNOWN_KEY == key) {
            return context.getString(R.string.app_unknown)
        }
        if (SYSTEM_KEY == key) {
            return context.getString(R.string.app_system)
        }
        return LABELS.computeIfAbsent(key) { packageName ->
            val packageManager = context.packageManager
            try {
                val info = packageManager.getApplicationInfo(packageName, 0)
                packageManager.getApplicationLabel(info).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                packageName
            }
        }
    }

    /**
     * Get the icon of an application.
     *
     * @param context The context.
     * @param key     The application key.
     * @return The application icon, `null` if unknown.
     */
    @JvmStatic
    fun getIcon(context: Context, key: String): Drawable? {
        if (UNKNOWN_KEY == key) {
            return null
        }
        return try {
            context.packageManager.getApplicationIcon(key)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }
}

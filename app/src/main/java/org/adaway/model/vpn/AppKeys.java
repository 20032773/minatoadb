package org.adaway.model.vpn;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Process;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.adaway.R;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * This class identifies the applications making DNS requests.
 * <p>
 * An application is identified by a key: its package name, {@link #SYSTEM_KEY} for the system
 * (the user IDs below the first application user ID are shared by the system components), or
 * {@link #UNKNOWN_KEY} if the request owner could not be found.
 */
public final class AppKeys {
    /**
     * The key of the system components.
     */
    public static final String SYSTEM_KEY = "android";
    /**
     * The key of the unknown request owners.
     */
    public static final String UNKNOWN_KEY = "";
    /**
     * The application keys by user ID.
     */
    private static final Map<Integer, String> KEYS = new ConcurrentHashMap<>();
    /**
     * The application labels by key.
     */
    private static final Map<String, String> LABELS = new ConcurrentHashMap<>();

    private AppKeys() {
    }

    /**
     * Get the key of the application of a user ID.
     *
     * @param context The application context.
     * @param uid     The user ID, {@code -1} if unknown.
     * @return The application key.
     */
    @NonNull
    public static String forUid(Context context, int uid) {
        if (uid < 0) {
            return UNKNOWN_KEY;
        }
        if (uid % 100_000 < Process.FIRST_APPLICATION_UID) {
            return SYSTEM_KEY;
        }
        return KEYS.computeIfAbsent(uid, key -> {
            String[] packages = context.getPackageManager().getPackagesForUid(key);
            if (packages == null || packages.length == 0) {
                return UNKNOWN_KEY;
            }
            // Applications sharing a user ID are usually system components
            return packages.length == 1 ? packages[0] : SYSTEM_KEY;
        });
    }

    /**
     * Forget the user IDs (applications were installed or removed).
     */
    public static void clearCache() {
        KEYS.clear();
        LABELS.clear();
    }

    /**
     * Get the label of an application.
     *
     * @param context The context.
     * @param key     The application key.
     * @return The application label.
     */
    @NonNull
    public static String getLabel(Context context, @NonNull String key) {
        if (UNKNOWN_KEY.equals(key)) {
            return context.getString(R.string.app_unknown);
        }
        if (SYSTEM_KEY.equals(key)) {
            return context.getString(R.string.app_system);
        }
        return LABELS.computeIfAbsent(key, packageName -> {
            PackageManager packageManager = context.getPackageManager();
            try {
                ApplicationInfo info = packageManager.getApplicationInfo(packageName, 0);
                return packageManager.getApplicationLabel(info).toString();
            } catch (PackageManager.NameNotFoundException e) {
                return packageName;
            }
        });
    }

    /**
     * Get the icon of an application.
     *
     * @param context The context.
     * @param key     The application key.
     * @return The application icon, {@code null} if unknown.
     */
    @Nullable
    public static Drawable getIcon(Context context, @NonNull String key) {
        if (UNKNOWN_KEY.equals(key)) {
            return null;
        }
        try {
            return context.getPackageManager().getApplicationIcon(key);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }
}

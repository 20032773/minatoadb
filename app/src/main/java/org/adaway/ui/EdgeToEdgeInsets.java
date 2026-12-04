package org.adaway.ui;

import android.app.Activity;
import android.app.Application;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * Edge-to-edge is enforced for apps targeting Android 15 (API 35) and higher: the system no longer
 * pads the content away from the system bars nor paints the status / navigation bar colors.
 * <p>
 * This callback restores the previous look on every activity without touching each layout:
 * it pads the activity root by the system bar, display cutout and IME insets and draws the theme
 * {@code android:statusBarColor} / {@code android:navigationBarColor} behind the system bars.
 */
public class EdgeToEdgeInsets implements Application.ActivityLifecycleCallbacks {
    private static final int API_EDGE_TO_EDGE_ENFORCED = 35;

    public static void register(Application application) {
        if (Build.VERSION.SDK_INT >= API_EDGE_TO_EDGE_ENFORCED) {
            application.registerActivityLifecycleCallbacks(new EdgeToEdgeInsets());
        }
    }

    @Override
    public void onActivityPostCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
        apply(activity);
    }

    private static void apply(Activity activity) {
        ViewGroup decorView = (ViewGroup) activity.getWindow().getDecorView();
        View content = activity.findViewById(android.R.id.content);
        if (content == null) {
            return;
        }
        // AppCompat (1.8+) action bar already extends itself behind the status bar
        boolean hasAppCompatActionBar =
                activity.findViewById(androidx.appcompat.R.id.action_bar_container) != null;

        int statusBarColor = resolveColor(activity, android.R.attr.statusBarColor);
        int navigationBarColor = resolveColor(activity, android.R.attr.navigationBarColor);

        View statusBarScrim = hasAppCompatActionBar ? null : addScrim(decorView, statusBarColor, Gravity.TOP);
        View navigationBarScrim = addScrim(decorView, navigationBarColor, Gravity.BOTTOM);

        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(activity.getWindow(), decorView);
        controller.setAppearanceLightStatusBars(isLight(statusBarColor));
        controller.setAppearanceLightNavigationBars(isLight(navigationBarColor));

        int left = content.getPaddingLeft();
        int top = content.getPaddingTop();
        int right = content.getPaddingRight();
        int bottom = content.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(content, (view, windowInsets) -> {
            // Insets received here already include the action bar height when there is one
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(
                    left + bars.left,
                    top + bars.top,
                    right + bars.right,
                    bottom + Math.max(bars.bottom, ime.bottom)
            );
            // Scrims cover the system bars only, measured on the whole window
            WindowInsetsCompat rootInsets = ViewCompat.getRootWindowInsets(decorView);
            if (rootInsets == null) {
                rootInsets = windowInsets;
            }
            if (statusBarScrim != null) {
                setHeight(statusBarScrim, rootInsets.getInsets(WindowInsetsCompat.Type.statusBars()).top);
            }
            setHeight(navigationBarScrim, rootInsets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(content);
    }

    private static int resolveColor(Activity activity, int attr) {
        TypedValue value = new TypedValue();
        if (!activity.getTheme().resolveAttribute(attr, value, true)) {
            return Color.BLACK;
        }
        if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return value.data;
        }
        return value.resourceId != 0 ? activity.getColor(value.resourceId) : Color.BLACK;
    }

    private static View addScrim(ViewGroup decorView, int color, int gravity) {
        View scrim = new View(decorView.getContext());
        scrim.setBackgroundColor(color);
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        decorView.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, gravity));
        return scrim;
    }

    private static void setHeight(View view, int height) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params.height != height) {
            params.height = height;
            view.setLayoutParams(params);
        }
    }

    private static boolean isLight(int color) {
        return Color.alpha(color) > 0 && ColorUtils.calculateLuminance(color) > 0.5;
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
    }
}

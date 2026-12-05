package org.adaway.tile;

import static android.app.PendingIntent.FLAG_IMMUTABLE;
import static android.app.PendingIntent.FLAG_UPDATE_CURRENT;
import static android.os.Build.VERSION.SDK_INT;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.service.quicksettings.Tile.STATE_ACTIVE;
import static android.service.quicksettings.Tile.STATE_INACTIVE;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import org.adaway.AdAwayApplication;
import org.adaway.R;
import org.adaway.model.adblocking.AdBlockMethod;
import org.adaway.model.adblocking.AdBlockModel;
import org.adaway.model.error.HostErrorException;
import org.adaway.ui.home.HomeActivity;
import org.adaway.util.AppExecutors;

import java.util.concurrent.atomic.AtomicBoolean;

import timber.log.Timber;

/**
 * This class is a quick settings tile to toggle the ad blocking.
 */
public class AdBlockingTileService extends TileService {
    private final AtomicBoolean toggling = new AtomicBoolean(false);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    /**
     * The observers of the model, kept to be removed (method references create new instances).
     */
    private final Observer<Boolean> appliedObserver = applied -> updateTile();
    private final Observer<Long> pausedObserver = pausedUntil -> updateTile();

    @Override
    public void onTileAdded() {
        updateTile();
    }

    @Override
    public void onStartListening() {
        AdBlockModel model = getModel();
        model.isApplied().observeForever(this.appliedObserver);
        model.getPausedUntil().observeForever(this.pausedObserver);
    }

    @Override
    public void onStopListening() {
        AdBlockModel model = getModel();
        model.isApplied().removeObserver(this.appliedObserver);
        model.getPausedUntil().removeObserver(this.pausedObserver);
    }

    @Override
    public void onClick() {
        AdBlockModel model = getModel();
        // The VPN permission can only be granted from the application
        if (model.getMethod() == AdBlockMethod.VPN && !Boolean.TRUE.equals(model.isApplied().getValue())
                && android.net.VpnService.prepare(this) != null) {
            openApp();
            return;
        }
        AppExecutors.getInstance()
                .diskIO()
                .execute(this::toggleAdBlocking);
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        AdBlockModel model = getModel();
        boolean paused = model.isPaused();
        boolean adBlocked = Boolean.TRUE.equals(model.isApplied().getValue()) && !paused;
        tile.setState(adBlocked ? STATE_ACTIVE : STATE_INACTIVE);
        if (SDK_INT >= Q) {
            tile.setSubtitle(paused ? getString(R.string.tile_paused) : null);
        }
        tile.updateTile();
    }

    private void toggleAdBlocking() {
        if (!this.toggling.compareAndSet(false, true)) {
            return;
        }
        AdBlockModel model = getModel();
        try {
            if (model.isPaused()) {
                model.resume();
            } else if (Boolean.TRUE.equals(model.isApplied().getValue())) {
                model.revert();
            } else {
                model.apply();
            }
        } catch (HostErrorException e) {
            // Show the application to report the error (e.g. VPN start not allowed from background)
            Timber.w(e, "Failed to toggle ad-blocking.");
            this.mainHandler.post(this::openApp);
        } finally {
            this.toggling.set(false);
        }
    }

    private void openApp() {
        Intent intent = new Intent(this, HomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (SDK_INT >= UPSIDE_DOWN_CAKE) {
            // Android 14+ only accepts a pending intent
            PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent,
                    FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE);
            startActivityAndCollapse(pendingIntent);
        } else {
            startActivityAndCollapseLegacy(intent);
        }
    }

    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private void startActivityAndCollapseLegacy(Intent intent) {
        startActivityAndCollapse(intent);
    }

    private AdBlockModel getModel() {
        return ((AdAwayApplication) getApplication()).getAdBlockModel();
    }
}

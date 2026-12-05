package org.adaway.model.vpn;

import androidx.annotation.Nullable;
import static org.adaway.db.entity.ListType.ALLOWED;
import static org.adaway.db.entity.ListType.BLOCKED;
import static org.adaway.model.adblocking.AdBlockMethod.VPN;
import static org.adaway.model.error.HostError.ENABLE_VPN_FAIL;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.LruCache;

import androidx.core.content.IntentCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.adaway.R;
import org.adaway.db.AppDatabase;
import org.adaway.db.dao.HostEntryDao;
import org.adaway.db.entity.HostEntry;
import org.adaway.model.adblocking.AdBlockMethod;
import org.adaway.model.adblocking.AdBlockModel;
import org.adaway.model.error.HostErrorException;
import org.adaway.vpn.VpnService;
import org.adaway.vpn.VpnServiceControls;
import org.adaway.vpn.VpnStatus;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;

import timber.log.Timber;

/**
 * This class is the model to represent VPN service configuration.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class VpnModel extends AdBlockModel {
    /**
     * The maximum number of distinct hosts kept in the DNS request logs.
     */
    private static final int MAX_LOG_SIZE = 5000;
    private final HostEntryDao hostEntryDao;
    private final LruCache<String, HostEntry> blockCache;
    /**
     * Whether subdomain wildcard entries exist, {@code null} if not checked since the last apply.
     */
    private volatile Boolean hasWildcardEntries;
    /**
     * The DNS request logs, written by the VPN worker and read by the UI (guarded by itself).
     */
    private final LinkedHashSet<String> logs;
    private volatile boolean recordingLogs;
    private int requestCount;

    /**
     * Constructor.
     *
     * @param context The application context.
     */
    public VpnModel(Context context) {
        super(context);
        AppDatabase database = AppDatabase.getInstance(context);
        this.hostEntryDao = database.hostEntryDao();
        this.blockCache = new LruCache<String, HostEntry>(4 * 1024) {
            @Override
            protected HostEntry create(String key) {
                HostEntry entry = VpnModel.this.hostEntryDao.getEntry(key);
                if (entry == null) {
                    entry = findWildcardEntry(key);
                }
                if (entry == null) {
                    // Cache allowed hosts too: LruCache does not cache null values and
                    // most queried hosts are not blocked
                    entry = new HostEntry();
                    entry.setHost(key);
                    entry.setType(ALLOWED);
                }
                return entry;
            }
        };
        this.logs = new LinkedHashSet<>();
        this.recordingLogs = false;
        this.requestCount = 0;
        this.applied.postValue(VpnServiceControls.isRunning(context));
        // Follow the VPN service status, as it can also stop on its own (revoked by another VPN app)
        LocalBroadcastManager.getInstance(context).registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                VpnStatus status = IntentCompat.getSerializableExtra(intent,
                        VpnService.VPN_UPDATE_STATUS_EXTRA, VpnStatus.class);
                if (status != null) {
                    VpnModel.this.applied.postValue(status.isStarted());
                }
            }
        }, new IntentFilter(VpnService.VPN_UPDATE_STATUS_INTENT));
    }

    @Override
    public AdBlockMethod getMethod() {
        return VPN;
    }

    @Override
    public boolean isAppliedNow() {
        return VpnServiceControls.isRunning(this.context);
    }

    @Override
    public void apply() throws HostErrorException {
        // Clear cache
        this.blockCache.evictAll();
        this.hasWildcardEntries = null;
        // Start VPN
        boolean started = VpnServiceControls.start(this.context);
        this.applied.postValue(started);
        if (!started) {
            throw new HostErrorException(ENABLE_VPN_FAIL);
        }
        setState(R.string.status_vpn_configuration_updated);
    }

    @Override
    public void revert() {
        VpnServiceControls.stop(this.context);
        this.applied.postValue(false);
    }

    @Override
    protected void onPause() {
        // Show the countdown in the VPN notification
        VpnServiceControls.refreshNotification(this.context);
    }

    @Override
    protected void onResume() {
        VpnServiceControls.refreshNotification(this.context);
    }

    @Override
    public boolean isRecordingLogs() {
        return this.recordingLogs;
    }

    @Override
    public void setRecordingLogs(boolean recording) {
        this.recordingLogs = recording;
    }

    @Override
    public List<String> getLogs() {
        synchronized (this.logs) {
            return new ArrayList<>(this.logs);
        }
    }

    @Override
    public void clearLogs() {
        synchronized (this.logs) {
            this.logs.clear();
        }
    }

    /**
     * Find a subdomain wildcard entry ({@code *.example.com}, from AdBlock {@code ||example.com^}
     * rules) blocking a host, unless the host is explicitly allowed.
     *
     * @param host The host to check.
     * @return A blocked entry for the host, {@code null} if no wildcard entry blocks it.
     */
    @Nullable
    private HostEntry findWildcardEntry(String host) {
        Boolean hasWildcards = this.hasWildcardEntries;
        if (hasWildcards == null) {
            hasWildcards = this.hostEntryDao.hasWildcardEntries();
            this.hasWildcardEntries = hasWildcards;
        }
        if (!hasWildcards) {
            return null;
        }
        int dot = host.indexOf('.');
        while (dot != -1) {
            String parent = host.substring(dot + 1);
            if (parent.indexOf('.') == -1) {
                break; // Never match a whole top level domain
            }
            HostEntry wildcard = this.hostEntryDao.getEntry("*." + parent);
            if (wildcard != null && wildcard.getType() == BLOCKED) {
                if (this.hostEntryDao.isAllowedHost(host)) {
                    return null;
                }
                HostEntry entry = new HostEntry();
                entry.setHost(host);
                entry.setType(BLOCKED);
                return entry;
            }
            dot = host.indexOf('.', dot + 1);
        }
        return null;
    }

    /**
     * Checks host entry related to an host name.
     *
     * @param host A hostname to check.
     * @return The related host entry.
     */
    public HostEntry getEntry(String host) {
        // Compute miss rate periodically
        this.requestCount++;
        if (this.requestCount >= 1000) {
            int hits = this.blockCache.hitCount();
            int misses = this.blockCache.missCount();
            double missRate = 100D * misses / Math.max(1, hits + misses);
            Timber.d("Host cache miss rate: %.1f%%.", missRate);
            this.requestCount = 0;
        }
        // Add host to logs
        if (this.recordingLogs) {
            synchronized (this.logs) {
                if (this.logs.add(host) && this.logs.size() > MAX_LOG_SIZE) {
                    Iterator<String> iterator = this.logs.iterator();
                    iterator.next();
                    iterator.remove();
                }
            }
        }
        // Do not block anything while paused
        if (isPaused()) {
            return null;
        }
        // Check cache
        return this.blockCache.get(host);
    }
}

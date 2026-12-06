package org.adaway.model.vpn;

import androidx.annotation.Nullable;
import static org.adaway.db.entity.ListType.ALLOWED;
import static org.adaway.db.entity.ListType.BLOCKED;
import static org.adaway.model.adblocking.AdBlockMethod.VPN;
import static org.adaway.model.error.HostError.ENABLE_VPN_FAIL;

import android.content.Context;
import android.util.LruCache;


import org.adaway.R;
import org.adaway.db.AppDatabase;
import org.adaway.db.dao.HostEntryDao;
import org.adaway.db.entity.HostEntry;
import org.adaway.model.adblocking.AdBlockMethod;
import org.adaway.model.adblocking.AdBlockModel;
import org.adaway.model.error.HostErrorException;
import org.adaway.vpn.VpnService;
import org.adaway.vpn.VpnServiceControls;
import org.adaway.util.AppExecutors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    /**
     * The maximum number of applications kept per host in the DNS request logs.
     */
    private static final int MAX_LOG_APPS = 5;
    private final HostEntryDao hostEntryDao;
    private final LruCache<String, HostEntry> blockCache;
    /**
     * Whether subdomain wildcard entries exist, {@code null} if not checked since the last apply.
     */
    private volatile Boolean hasWildcardEntries;
    /**
     * The DNS request logs with the requesting applications, written by the VPN worker and read by
     * the UI (guarded by itself).
     */
    private final LinkedHashMap<String, Set<String>> logs;
    /**
     * The DNS request statistics.
     */
    private final DnsStats stats;
    /**
     * Whether the blocking is paused by the network (a Wi-Fi network chosen by the user).
     */
    private volatile boolean networkPaused;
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
        this.logs = new LinkedHashMap<>();
        this.stats = DnsStats.create(context);
        this.networkPaused = false;
        this.recordingLogs = false;
        this.requestCount = 0;
        this.applied.postValue(VpnServiceControls.isRunning(context));
        // Follow the VPN service status, as it can also stop on its own (revoked by another VPN app)
        AppExecutors.getInstance().mainThread().execute(() -> VpnService.getStatus().observeForever(
                status -> this.applied.postValue(status.isStarted())));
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
            return new ArrayList<>(this.logs.keySet());
        }
    }

    @Override
    public List<String> getLogApps(String host) {
        synchronized (this.logs) {
            Set<String> apps = this.logs.get(host);
            return apps == null ? Collections.emptyList() : new ArrayList<>(apps);
        }
    }

    @Override
    public DnsStats getStats() {
        return this.stats;
    }

    /**
     * Check whether the blocking is paused by the network.
     *
     * @return {@code true} if connected to a Wi-Fi network where the blocking is paused.
     */
    public boolean isNetworkPaused() {
        return this.networkPaused;
    }

    /**
     * Pause or resume the blocking for the current network.
     *
     * @param paused {@code true} to pause the blocking (on a Wi-Fi network chosen by the user).
     */
    public void setNetworkPaused(boolean paused) {
        this.networkPaused = paused;
    }

    /**
     * Record a handled DNS request, in the logs and statistics.
     *
     * @param host    The requested host.
     * @param uid     The user ID of the requesting application, {@code -1} if unknown.
     * @param blocked Whether the request was blocked.
     */
    public void recordRequest(String host, int uid, boolean blocked) {
        String app = AppKeys.forUid(this.context, uid);
        this.stats.record(host, app, blocked);
        if (this.recordingLogs) {
            synchronized (this.logs) {
                Set<String> apps = this.logs.get(host);
                if (apps == null) {
                    apps = new LinkedHashSet<>();
                    this.logs.put(host, apps);
                    if (this.logs.size() > MAX_LOG_SIZE) {
                        Iterator<String> iterator = this.logs.keySet().iterator();
                        iterator.next();
                        iterator.remove();
                    }
                }
                if (apps.size() < MAX_LOG_APPS) {
                    apps.add(app);
                }
            }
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
     * Check how a host is handled, regardless of a pause (see the domain check).
     *
     * @param host The host to check.
     * @return The blocking or redirecting entry, {@code null} if the host is allowed.
     */
    @Nullable
    public HostEntry checkHost(String host) {
        HostEntry entry = this.hostEntryDao.getEntry(host);
        return entry != null ? entry : findWildcardEntry(host);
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
        // Do not block anything while paused
        if (isPaused() || this.networkPaused) {
            return null;
        }
        // Check cache
        return this.blockCache.get(host);
    }
}

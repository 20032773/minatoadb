package org.adaway.model.vpn;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import org.adaway.util.AppExecutors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import timber.log.Timber;

/**
 * This class counts the DNS requests handled by the VPN: per day, per application and the most
 * blocked hosts. Only counters are kept (no request history) and they are saved in the application
 * files from time to time.
 */
public class DnsStats {
    /**
     * The number of days to keep.
     */
    static final int DAYS_KEPT = 30;
    /**
     * The maximum number of blocked hosts to count (the least blocked ones are dropped above).
     */
    static final int MAX_BLOCKED_HOSTS = 1000;
    /**
     * The minimum delay between two saves (in milliseconds).
     */
    private static final long SAVE_DELAY_MS = 60_000;
    private static final String FILE_NAME = "dns_stats.json";

    private final File file;
    /**
     * The request counts per day: total and blocked.
     */
    private final TreeMap<LocalDate, long[]> days;
    /**
     * The request counts per application key: total and blocked.
     */
    private final Map<String, long[]> apps;
    /**
     * The block counts per host.
     */
    private final Map<String, Long> blockedHosts;
    private long since;
    private boolean dirty;
    private long lastSave;

    @VisibleForTesting
    DnsStats(File file) {
        this.file = file;
        this.days = new TreeMap<>();
        this.apps = new HashMap<>();
        this.blockedHosts = new HashMap<>();
        this.since = System.currentTimeMillis();
        this.dirty = false;
        this.lastSave = System.currentTimeMillis();
    }

    /**
     * Create the statistics and load the saved ones in background.
     *
     * @param context The application context.
     * @return The statistics.
     */
    static DnsStats create(Context context) {
        DnsStats stats = new DnsStats(new File(context.getFilesDir(), FILE_NAME));
        AppExecutors.getInstance().diskIO().execute(stats::load);
        return stats;
    }

    /**
     * Count a DNS request.
     *
     * @param host    The requested host.
     * @param app     The key of the requesting application (see {@link AppKeys}).
     * @param blocked Whether the request was blocked.
     */
    public void record(@NonNull String host, @NonNull String app, boolean blocked) {
        record(LocalDate.now(), host, app, blocked);
    }

    @VisibleForTesting
    synchronized void record(LocalDate today, String host, String app, boolean blocked) {
        long[] day = this.days.get(today);
        if (day == null) {
            day = new long[2];
            this.days.put(today, day);
            while (this.days.size() > DAYS_KEPT) {
                this.days.pollFirstEntry();
            }
        }
        long[] appCounts = this.apps.get(app);
        if (appCounts == null) {
            appCounts = new long[2];
            this.apps.put(app, appCounts);
        }
        day[0]++;
        appCounts[0]++;
        if (blocked) {
            day[1]++;
            appCounts[1]++;
            Long count = this.blockedHosts.get(host);
            this.blockedHosts.put(host, count == null ? 1 : count + 1);
            if (this.blockedHosts.size() > MAX_BLOCKED_HOSTS) {
                pruneBlockedHosts();
            }
        }
        this.dirty = true;
        long now = System.currentTimeMillis();
        if (now - this.lastSave > SAVE_DELAY_MS) {
            this.lastSave = now;
            AppExecutors.getInstance().diskIO().execute(this::save);
        }
    }

    /**
     * Drop the least blocked hosts, keeping 80% of the maximum.
     */
    private void pruneBlockedHosts() {
        List<Map.Entry<String, Long>> entries = new ArrayList<>(this.blockedHosts.entrySet());
        entries.sort(Map.Entry.comparingByValue());
        int toRemove = entries.size() - MAX_BLOCKED_HOSTS * 4 / 5;
        for (int i = 0; i < toRemove; i++) {
            this.blockedHosts.remove(entries.get(i).getKey());
        }
    }

    /**
     * Get the statistics.
     *
     * @param dayCount The number of days to get, the last one being today.
     * @param topCount The maximum number of hosts and applications to get.
     * @return A copy of the statistics.
     */
    public Snapshot snapshot(int dayCount, int topCount) {
        return snapshot(LocalDate.now(), dayCount, topCount);
    }

    @VisibleForTesting
    synchronized Snapshot snapshot(LocalDate today, int dayCount, int topCount) {
        List<Day> dayList = new ArrayList<>();
        for (int i = dayCount - 1; i >= 0; i--) {
            LocalDate date = today.minusDays(i);
            long[] counts = this.days.get(date);
            dayList.add(new Day(date, counts == null ? 0 : counts[0], counts == null ? 0 : counts[1]));
        }
        long total = 0;
        long blocked = 0;
        for (long[] counts : this.days.values()) {
            total += counts[0];
            blocked += counts[1];
        }
        List<Count> hosts = new ArrayList<>();
        for (Map.Entry<String, Long> entry : this.blockedHosts.entrySet()) {
            hosts.add(new Count(entry.getKey(), entry.getValue(), entry.getValue()));
        }
        hosts.sort((first, second) -> Long.compare(second.blocked, first.blocked));
        List<Count> appList = new ArrayList<>();
        for (Map.Entry<String, long[]> entry : this.apps.entrySet()) {
            appList.add(new Count(entry.getKey(), entry.getValue()[0], entry.getValue()[1]));
        }
        appList.sort((first, second) -> first.blocked != second.blocked ?
                Long.compare(second.blocked, first.blocked) :
                Long.compare(second.total, first.total));
        return new Snapshot(this.since, dayList, total, blocked,
                hosts.subList(0, Math.min(topCount, hosts.size())),
                appList.subList(0, Math.min(topCount, appList.size())));
    }

    /**
     * Get empty statistics (for the ad block methods which do not count requests).
     *
     * @param dayCount The number of days to get, the last one being today.
     * @return Empty statistics.
     */
    public static Snapshot emptySnapshot(int dayCount) {
        return new DnsStats(null).snapshot(LocalDate.now(), dayCount, 0);
    }

    /**
     * Reset all the statistics.
     */
    public void reset() {
        synchronized (this) {
            this.days.clear();
            this.apps.clear();
            this.blockedHosts.clear();
            this.since = System.currentTimeMillis();
            this.dirty = true;
        }
        AppExecutors.getInstance().diskIO().execute(this::save);
    }

    /**
     * Save the statistics in background, if changed.
     */
    public void saveLater() {
        AppExecutors.getInstance().diskIO().execute(this::save);
    }

    @VisibleForTesting
    void save() {
        String json;
        synchronized (this) {
            if (!this.dirty) {
                return;
            }
            try {
                json = toJson().toString();
            } catch (JSONException e) {
                Timber.w(e, "Failed to serialize DNS statistics.");
                return;
            }
            this.dirty = false;
        }
        File temporary = new File(this.file.getPath() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Timber.w(e, "Failed to save DNS statistics.");
            return;
        }
        if (!temporary.renameTo(this.file)) {
            Timber.w("Failed to replace DNS statistics file.");
        }
    }

    @VisibleForTesting
    void load() {
        if (!this.file.isFile()) {
            return;
        }
        try {
            String json = new String(Files.readAllBytes(this.file.toPath()), StandardCharsets.UTF_8);
            synchronized (this) {
                fromJson(new JSONObject(json));
            }
        } catch (IOException | JSONException | RuntimeException e) {
            Timber.w(e, "Failed to load DNS statistics.");
        }
    }

    private JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("since", this.since);
        JSONObject daysJson = new JSONObject();
        for (Map.Entry<LocalDate, long[]> entry : this.days.entrySet()) {
            daysJson.put(entry.getKey().toString(), new JSONArray().put(entry.getValue()[0]).put(entry.getValue()[1]));
        }
        json.put("days", daysJson);
        JSONObject appsJson = new JSONObject();
        for (Map.Entry<String, long[]> entry : this.apps.entrySet()) {
            appsJson.put(entry.getKey(), new JSONArray().put(entry.getValue()[0]).put(entry.getValue()[1]));
        }
        json.put("apps", appsJson);
        JSONObject hostsJson = new JSONObject();
        for (Map.Entry<String, Long> entry : this.blockedHosts.entrySet()) {
            hostsJson.put(entry.getKey(), entry.getValue());
        }
        json.put("blockedHosts", hostsJson);
        return json;
    }

    /**
     * Merge saved statistics (requests may have been counted while loading).
     */
    private void fromJson(JSONObject json) throws JSONException {
        this.since = Math.min(this.since, json.optLong("since", this.since));
        JSONObject daysJson = json.optJSONObject("days");
        if (daysJson != null) {
            for (Iterator<String> keys = daysJson.keys(); keys.hasNext(); ) {
                String key = keys.next();
                JSONArray counts = daysJson.getJSONArray(key);
                long[] day = this.days.computeIfAbsent(LocalDate.parse(key), date -> new long[2]);
                day[0] += counts.getLong(0);
                day[1] += counts.getLong(1);
            }
            while (this.days.size() > DAYS_KEPT) {
                this.days.pollFirstEntry();
            }
        }
        JSONObject appsJson = json.optJSONObject("apps");
        if (appsJson != null) {
            for (Iterator<String> keys = appsJson.keys(); keys.hasNext(); ) {
                String key = keys.next();
                JSONArray counts = appsJson.getJSONArray(key);
                long[] app = this.apps.computeIfAbsent(key, name -> new long[2]);
                app[0] += counts.getLong(0);
                app[1] += counts.getLong(1);
            }
        }
        JSONObject hostsJson = json.optJSONObject("blockedHosts");
        if (hostsJson != null) {
            for (Iterator<String> keys = hostsJson.keys(); keys.hasNext(); ) {
                String key = keys.next();
                this.blockedHosts.merge(key, hostsJson.getLong(key), Long::sum);
            }
        }
    }

    /**
     * The requests of a day.
     */
    public static class Day {
        public final LocalDate date;
        public final long total;
        public final long blocked;

        Day(LocalDate date, long total, long blocked) {
            this.date = date;
            this.total = total;
            this.blocked = blocked;
        }
    }

    /**
     * The requests of a host or an application.
     */
    public static class Count {
        /**
         * The host name or the application key.
         */
        public final String name;
        public final long total;
        public final long blocked;

        Count(String name, long total, long blocked) {
            this.name = name;
            this.total = total;
            this.blocked = blocked;
        }
    }

    /**
     * A copy of the statistics.
     */
    public static class Snapshot {
        /**
         * When the statistics started (milliseconds since the epoch).
         */
        public final long since;
        /**
         * The requests per day, the last one being today.
         */
        public final List<Day> days;
        /**
         * The requests of all the kept days.
         */
        public final long total;
        public final long blocked;
        /**
         * The most blocked hosts.
         */
        public final List<Count> topBlockedHosts;
        /**
         * The applications with the most blocked requests.
         */
        public final List<Count> topApps;

        Snapshot(long since, List<Day> days, long total, long blocked, List<Count> topBlockedHosts, List<Count> topApps) {
            this.since = since;
            this.days = Collections.unmodifiableList(days);
            this.total = total;
            this.blocked = blocked;
            this.topBlockedHosts = Collections.unmodifiableList(new ArrayList<>(topBlockedHosts));
            this.topApps = Collections.unmodifiableList(new ArrayList<>(topApps));
        }

        /**
         * Get today's requests.
         *
         * @return Today's requests.
         */
        public Day getToday() {
            return this.days.get(this.days.size() - 1);
        }
    }
}

package org.adaway.model.vpn

import android.content.Context
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.LocalDate
import java.util.Collections
import java.util.TreeMap

/**
 * This class counts the DNS requests handled by the VPN: per day, per application and the most
 * blocked hosts. Only counters are kept (no request history) and they are saved in the application
 * files from time to time.
 */
class DnsStats @VisibleForTesting constructor(private val file: File?) {
    /**
     * The request counts per day: total and blocked.
     */
    private val days = TreeMap<LocalDate, LongArray>()

    /**
     * The request counts per application key: total and blocked.
     */
    private val apps = HashMap<String, LongArray>()

    /**
     * The block counts per host.
     */
    private val blockedHosts = HashMap<String, Long>()

    private var since: Long = System.currentTimeMillis()
    private var dirty: Boolean = false
    private var lastSave: Long = System.currentTimeMillis()

    /**
     * Count a DNS request.
     *
     * @param host    The requested host.
     * @param app     The key of the requesting application (see [AppKeys]).
     * @param blocked Whether the request was blocked.
     */
    fun record(host: String, app: String, blocked: Boolean) {
        record(LocalDate.now(), host, app, blocked)
    }

    @VisibleForTesting
    @Synchronized
    fun record(today: LocalDate, host: String, app: String, blocked: Boolean) {
        var day = days[today]
        if (day == null) {
            day = LongArray(2)
            days[today] = day
            while (days.size > DAYS_KEPT) {
                days.pollFirstEntry()
            }
        }
        var appCounts = apps[app]
        if (appCounts == null) {
            appCounts = LongArray(2)
            apps[app] = appCounts
        }
        day[0]++
        appCounts[0]++
        if (blocked) {
            day[1]++
            appCounts[1]++
            val count = blockedHosts[host]
            blockedHosts[host] = if (count == null) 1L else count + 1L
            if (blockedHosts.size > MAX_BLOCKED_HOSTS) {
                pruneBlockedHosts()
            }
        }
        dirty = true
        val now = System.currentTimeMillis()
        if (now - lastSave > SAVE_DELAY_MS) {
            lastSave = now
            diskScope.launch { save() }
        }
    }

    /**
     * Drop the least blocked hosts, keeping 80% of the maximum.
     */
    private fun pruneBlockedHosts() {
        val entries = ArrayList(blockedHosts.entries)
        entries.sortBy { it.value }
        val toRemove = entries.size - MAX_BLOCKED_HOSTS * 4 / 5
        for (i in 0 until toRemove) {
            blockedHosts.remove(entries[i].key)
        }
    }

    /**
     * Get the statistics.
     *
     * @param dayCount The number of days to get, the last one being today.
     * @param topCount The maximum number of hosts and applications to get.
     * @return A copy of the statistics.
     */
    fun snapshot(dayCount: Int, topCount: Int): Snapshot =
        snapshot(LocalDate.now(), dayCount, topCount)

    @VisibleForTesting
    @Synchronized
    fun snapshot(today: LocalDate, dayCount: Int, topCount: Int): Snapshot {
        val dayList = ArrayList<Day>(dayCount)
        for (i in dayCount - 1 downTo 0) {
            val date = today.minusDays(i.toLong())
            val counts = days[date]
            dayList.add(Day(date, counts?.get(0) ?: 0L, counts?.get(1) ?: 0L))
        }
        var total = 0L
        var blocked = 0L
        for (counts in days.values) {
            total += counts[0]
            blocked += counts[1]
        }
        val hosts = ArrayList<Count>(blockedHosts.size)
        for ((name, count) in blockedHosts) {
            hosts.add(Count(name, count, count))
        }
        hosts.sortByDescending { it.blocked }
        val appList = ArrayList<Count>(apps.size)
        for ((name, counts) in apps) {
            appList.add(Count(name, counts[0], counts[1]))
        }
        appList.sortWith(compareByDescending<Count> { it.blocked }.thenByDescending { it.total })
        return Snapshot(
            since,
            dayList,
            total,
            blocked,
            hosts.subList(0, minOf(topCount, hosts.size)),
            appList.subList(0, minOf(topCount, appList.size))
        )
    }

    /**
     * Reset all the statistics.
     */
    fun reset() {
        synchronized(this) {
            days.clear()
            apps.clear()
            blockedHosts.clear()
            since = System.currentTimeMillis()
            dirty = true
        }
        diskScope.launch { save() }
    }

    /**
     * Save the statistics in background, if changed.
     */
    fun saveLater() {
        diskScope.launch { save() }
    }

    @VisibleForTesting
    fun save() {
        val targetFile = file ?: return
        val json: String
        synchronized(this) {
            if (!dirty) {
                return
            }
            json = try {
                toJson().toString()
            } catch (e: JSONException) {
                Timber.w(e, "Failed to serialize DNS statistics.")
                return
            }
            dirty = false
        }
        val temporary = File("${targetFile.path}.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(json.toByteArray(StandardCharsets.UTF_8))
            }
        } catch (e: IOException) {
            Timber.w(e, "Failed to save DNS statistics.")
            return
        }
        if (!temporary.renameTo(targetFile)) {
            Timber.w("Failed to replace DNS statistics file.")
        }
    }

    @VisibleForTesting
    fun load() {
        val targetFile = file ?: return
        if (!targetFile.isFile) {
            return
        }
        try {
            val json = String(Files.readAllBytes(targetFile.toPath()), StandardCharsets.UTF_8)
            synchronized(this) {
                fromJson(JSONObject(json))
            }
        } catch (e: IOException) {
            Timber.w(e, "Failed to load DNS statistics.")
        } catch (e: JSONException) {
            Timber.w(e, "Failed to load DNS statistics.")
        } catch (e: RuntimeException) {
            Timber.w(e, "Failed to load DNS statistics.")
        }
    }

    @Throws(JSONException::class)
    private fun toJson(): JSONObject {
        val json = JSONObject()
        json.put("since", since)
        val daysJson = JSONObject()
        for ((date, counts) in days) {
            daysJson.put(date.toString(), JSONArray().put(counts[0]).put(counts[1]))
        }
        json.put("days", daysJson)
        val appsJson = JSONObject()
        for ((name, counts) in apps) {
            appsJson.put(name, JSONArray().put(counts[0]).put(counts[1]))
        }
        json.put("apps", appsJson)
        val hostsJson = JSONObject()
        for ((host, count) in blockedHosts) {
            hostsJson.put(host, count)
        }
        json.put("blockedHosts", hostsJson)
        return json
    }

    /**
     * Merge saved statistics (requests may have been counted while loading).
     */
    @Throws(JSONException::class)
    private fun fromJson(json: JSONObject) {
        since = minOf(since, json.optLong("since", since))
        val daysJson = json.optJSONObject("days")
        if (daysJson != null) {
            val keys = daysJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val counts = daysJson.getJSONArray(key)
                val day = days.computeIfAbsent(LocalDate.parse(key)) { LongArray(2) }
                day[0] += counts.getLong(0)
                day[1] += counts.getLong(1)
            }
            while (days.size > DAYS_KEPT) {
                days.pollFirstEntry()
            }
        }
        val appsJson = json.optJSONObject("apps")
        if (appsJson != null) {
            val keys = appsJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val counts = appsJson.getJSONArray(key)
                val app = apps.computeIfAbsent(key) { LongArray(2) }
                app[0] += counts.getLong(0)
                app[1] += counts.getLong(1)
            }
        }
        val hostsJson = json.optJSONObject("blockedHosts")
        if (hostsJson != null) {
            val keys = hostsJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                blockedHosts.merge(key, hostsJson.getLong(key), Long::plus)
            }
        }
    }

    /**
     * The requests of a day.
     */
    class Day internal constructor(
        @JvmField val date: LocalDate,
        @JvmField val total: Long,
        @JvmField val blocked: Long
    )

    /**
     * The requests of a host or an application.
     */
    class Count internal constructor(
        /**
         * The host name or the application key.
         */
        @JvmField val name: String,
        @JvmField val total: Long,
        @JvmField val blocked: Long
    )

    /**
     * A copy of the statistics.
     */
    class Snapshot internal constructor(
        /**
         * When the statistics started (milliseconds since the epoch).
         */
        @JvmField val since: Long,
        days: List<Day>,
        /**
         * The requests of all the kept days.
         */
        @JvmField val total: Long,
        @JvmField val blocked: Long,
        topBlockedHosts: List<Count>,
        topApps: List<Count>
    ) {
        /**
         * The requests per day, the last one being today.
         */
        @JvmField
        val days: List<Day> = Collections.unmodifiableList(days)

        /**
         * The most blocked hosts.
         */
        @JvmField
        val topBlockedHosts: List<Count> = Collections.unmodifiableList(ArrayList(topBlockedHosts))

        /**
         * The applications with the most blocked requests.
         */
        @JvmField
        val topApps: List<Count> = Collections.unmodifiableList(ArrayList(topApps))

        /**
         * Today's requests.
         */
        val today: Day
            get() = days[days.size - 1]
    }

    companion object {
        /**
         * The number of days to keep.
         */
        const val DAYS_KEPT = 30

        /**
         * The maximum number of blocked hosts to count (the least blocked ones are dropped above).
         */
        const val MAX_BLOCKED_HOSTS = 1000

        /**
         * The minimum delay between two saves (in milliseconds).
         */
        private const val SAVE_DELAY_MS = 60_000L
        private const val FILE_NAME = "dns_stats.json"

        @OptIn(ExperimentalCoroutinesApi::class)
        private val diskScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

        /**
         * Create the statistics and load the saved ones in background.
         *
         * @param context The application context.
         * @return The statistics.
         */
        internal fun create(context: Context): DnsStats {
            val stats = DnsStats(File(context.filesDir, FILE_NAME))
            diskScope.launch { stats.load() }
            return stats
        }

        /**
         * Get empty statistics (for the ad block methods which do not count requests).
         *
         * @param dayCount The number of days to get, the last one being today.
         * @return Empty statistics.
         */
        @JvmStatic
        fun emptySnapshot(dayCount: Int): Snapshot =
            DnsStats(null).snapshot(LocalDate.now(), dayCount, 0)
    }
}

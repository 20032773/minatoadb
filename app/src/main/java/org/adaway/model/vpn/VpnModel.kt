package org.adaway.model.vpn

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.adaway.R
import org.adaway.db.AppDatabase
import org.adaway.db.dao.HostEntryDao
import org.adaway.db.entity.HostEntry
import org.adaway.db.entity.ListType.ALLOWED
import org.adaway.db.entity.ListType.BLOCKED
import org.adaway.db.entity.ListType.REDIRECTED
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.model.adblocking.AdBlockMethod.VPN
import org.adaway.model.adblocking.AdBlockModel
import org.adaway.model.error.HostError.ENABLE_VPN_FAIL
import org.adaway.model.error.HostErrorException
import org.adaway.vpn.VpnService
import org.adaway.vpn.VpnServiceControls
import org.adaway.vpn.dns.NativeDns
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger

/**
 * This class is the model to represent VPN service configuration.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class VpnModel(context: Context) : AdBlockModel(context) {
    private val hostEntryDao: HostEntryDao
    private val blockCache: LruCache<String, HostEntry>

    /**
     * Whether subdomain wildcard entries exist, `null` if not checked since the last apply.
     */
    @Volatile
    private var hasWildcardEntries: Boolean? = null

    @Volatile
    private var rustRulesLoaded: Boolean = false

    /**
     * The DNS request logs with the requesting applications, written by the VPN worker and read by
     * the UI (guarded by itself).
     */
    private val requestLogs = LinkedHashMap<String, MutableSet<String>>()

    /**
     * The DNS request statistics.
     */
    override val stats: DnsStats = DnsStats.create(context)

    /**
     * Whether the blocking is paused by the network (a Wi-Fi network chosen by the user).
     */
    @Volatile
    var isNetworkPaused: Boolean = false

    @Volatile
    override var isRecordingLogs: Boolean = false

    private val requestCount = AtomicInteger(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        val database = AppDatabase.getInstance(context)
        hostEntryDao = database.hostEntryDao()
        blockCache = object : LruCache<String, HostEntry>(4 * 1024) {
            override fun create(key: String): HostEntry {
                var entry = hostEntryDao.getEntry(key)
                if (entry == null) {
                    entry = findWildcardEntry(key)
                }
                if (entry == null) {
                    // Cache allowed hosts too: LruCache does not cache null values and
                    // most queried hosts are not blocked
                    entry = HostEntry().apply {
                        host = key
                        type = ALLOWED
                    }
                }
                return entry
            }
        }
        applied.value = VpnServiceControls.isRunning(context)
        // Follow the VPN service status, as it can also stop on its own (revoked by another VPN app)
        scope.launch {
            VpnService.status.collect { status ->
                applied.value = status.isStarted()
            }
        }
    }

    /**
     * Release observers and native rules when switching ad-block methods.
     */
    override fun release() {
        super.release()
        rustRulesLoaded = false
        NativeDns.clearRules()
        scope.cancel()
    }

    override val method: AdBlockMethod
        get() = VPN

    override val isAppliedNow: Boolean
        get() = VpnServiceControls.isRunning(context)

    @Throws(HostErrorException::class)
    override fun apply() {
        // Clear cache and reload Rust in-memory rule engine
        blockCache.evictAll()
        hasWildcardEntries = null
        reloadRustRules()
        // Start VPN
        val started = VpnServiceControls.start(context)
        applied.value = started
        if (!started) {
            throw HostErrorException(ENABLE_VPN_FAIL)
        }
        setState(R.string.status_vpn_configuration_updated)
    }

    override fun revert() {
        VpnServiceControls.stop(context)
        applied.value = false
    }

    override fun onPause() {
        // Show the countdown in the VPN notification
        VpnServiceControls.refreshNotification(context)
    }

    override fun onResume() {
        VpnServiceControls.refreshNotification(context)
    }

    override val logs: List<String>
        get() = synchronized(requestLogs) { ArrayList(requestLogs.keys) }

    override fun getLogApps(host: String): List<String> = synchronized(requestLogs) {
        val apps = requestLogs[host]
        if (apps == null) emptyList() else ArrayList(apps)
    }

    /**
     * Record a handled DNS request, in the logs and statistics.
     *
     * @param host    The requested host.
     * @param uid     The user ID of the requesting application, `-1` if unknown.
     * @param blocked Whether the request was blocked.
     */
    fun recordRequest(host: String, uid: Int, blocked: Boolean) {
        val app = AppKeys.forUid(context, uid)
        stats.record(host, app, blocked)
        if (isRecordingLogs) {
            synchronized(requestLogs) {
                var apps = requestLogs[host]
                if (apps == null) {
                    apps = LinkedHashSet()
                    requestLogs[host] = apps
                    if (requestLogs.size > MAX_LOG_SIZE) {
                        val oldest = requestLogs.keys.firstOrNull()
                        if (oldest != null) {
                            requestLogs.remove(oldest)
                        }
                    }
                }
                if (apps.size < MAX_LOG_APPS) {
                    apps.add(app)
                }
            }
        }
    }

    override fun clearLogs() {
        synchronized(requestLogs) {
            requestLogs.clear()
        }
    }

    /**
     * Find a subdomain wildcard entry (`*.example.com`, from AdBlock `||example.com^`
     * rules) blocking a host, unless the host is explicitly allowed.
     *
     * @param host The host to check.
     * @return A blocked entry for the host, `null` if no wildcard entry blocks it.
     */
    private fun findWildcardEntry(host: String): HostEntry? {
        var hasWildcards = hasWildcardEntries
        if (hasWildcards == null) {
            hasWildcards = hostEntryDao.hasWildcardEntries()
            hasWildcardEntries = hasWildcards
        }
        if (!hasWildcards) {
            return null
        }
        var dot = host.indexOf('.')
        while (dot != -1) {
            val parent = host.substring(dot + 1)
            if ('.' !in parent) {
                break // Never match a whole top level domain
            }
            val wildcard = hostEntryDao.getEntry("*.$parent")
            if (wildcard != null && wildcard.type == BLOCKED) {
                if (hostEntryDao.isAllowedHost(host)) {
                    return null
                }
                return HostEntry().apply {
                    this.host = host
                    this.type = BLOCKED
                }
            }
            dot = host.indexOf('.', dot + 1)
        }
        return null
    }

    /**
     * Check how a host is handled, regardless of a pause (see the domain check).
     *
     * @param host The host to check.
     * @return The blocking or redirecting entry, `null` if the host is allowed.
     */
    fun checkHost(host: String): HostEntry? =
        hostEntryDao.getEntry(host) ?: findWildcardEntry(host)

    /**
     * Ensure the Rust in-memory rule matcher is populated before VPN packets arrive.
     */
    fun ensureRulesLoaded() {
        if (!rustRulesLoaded) {
            reloadRustRules()
        }
    }

    /**
     * Load all active rules from Room into the Rust in-memory rule matcher.
     */
    @Synchronized
    private fun reloadRustRules() {
        try {
            val out = ByteArrayOutputStream(64 * 1024)
            for (entry in hostEntryDao.getAll()) {
                val hostBytes = entry.host.toByteArray(StandardCharsets.UTF_8)
                if (hostBytes.size > 0xFFFF) {
                    continue
                }
                val typeCode = entry.type.value
                var ipBytes = ByteArray(0)
                val redirection = entry.redirection
                if (entry.type == REDIRECTED && redirection != null) {
                    val parsed = NativeDns.parseIpAddress(redirection) ?: continue
                    ipBytes = parsed
                }
                out.write(typeCode)
                out.write((hostBytes.size shr 8) and 0xFF)
                out.write(hostBytes.size and 0xFF)
                out.write(hostBytes)
                out.write(ipBytes.size and 0xFF)
                out.write(ipBytes)
            }
            for (allowed in hostEntryDao.getEnabledAllowedHosts()) {
                val hostBytes = allowed.toByteArray(StandardCharsets.UTF_8)
                if (hostBytes.size > 0xFFFF) {
                    continue
                }
                out.write(ALLOWED.value)
                out.write((hostBytes.size shr 8) and 0xFF)
                out.write(hostBytes.size and 0xFF)
                out.write(hostBytes)
                out.write(0)
            }
            val loaded = NativeDns.loadRules(out.toByteArray())
            rustRulesLoaded = loaded >= 0
            Timber.i("Loaded %d rules into Rust in-memory matcher.", loaded)
        } catch (e: IOException) {
            Timber.w(e, "Failed to load rules into Rust matcher, falling back to SQLite.")
            rustRulesLoaded = false
        } catch (e: RuntimeException) {
            Timber.w(e, "Failed to load rules into Rust matcher, falling back to SQLite.")
            rustRulesLoaded = false
        }
    }

    /**
     * Checks host entry related to a host name.
     *
     * @param host A hostname to check.
     * @return The related host entry, or `null` if paused.
     */
    fun getEntry(host: String): HostEntry? {
        // Do not block anything while paused
        if (isPaused || isNetworkPaused) {
            return null
        }
        if (!rustRulesLoaded) {
            reloadRustRules()
        }
        if (rustRulesLoaded) {
            val decision = NativeDns.matchHost(host)
            return HostEntry().apply {
                this.host = host
                when {
                    decision == null -> this.type = ALLOWED
                    decision.isEmpty() -> this.type = BLOCKED
                    else -> try {
                        this.type = REDIRECTED
                        this.redirection = InetAddress.getByAddress(decision).hostAddress
                    } catch (_: UnknownHostException) {
                        this.type = BLOCKED
                    }
                }
            }
        }
        // Fallback to SQLite LRU cache
        return blockCache.get(host)
    }

    companion object {
        /**
         * The maximum number of distinct hosts kept in the DNS request logs.
         */
        private const val MAX_LOG_SIZE = 5000

        /**
         * The maximum number of applications kept per host in the DNS request logs.
         */
        private const val MAX_LOG_APPS = 5
    }
}

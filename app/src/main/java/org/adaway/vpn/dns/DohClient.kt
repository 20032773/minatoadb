package org.adaway.vpn.dns

import android.net.VpnService
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import timber.log.Timber
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger

/**
 * Forwards DNS queries to a DNS over HTTPS server (RFC 8484).
 *
 * Uses the Rust `minato_dns` library for SERVFAIL construction and bootstrap DNS A/AAAA queries
 * (no `dnsjava` or `guava` dependency).
 */
class DohClient(
    private val vpnService: VpnService?,
    private val dnsServerMapper: DnsServerMapper,
    val url: HttpUrl
) {
    private data class BootstrapCacheEntry(
        val addresses: List<InetAddress>,
        val timestampMs: Long
    )

    private val client: OkHttpClient
    private val bootstrapQueryId = AtomicInteger(1)
    private val bootstrapCache = ConcurrentHashMap<String, BootstrapCacheEntry>()

    init {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 64
        }
        client = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .dns(::lookup)
            .connectTimeout(5, SECONDS)
            .readTimeout(5, SECONDS)
            .callTimeout(8, SECONDS)
            .build()
    }

    /**
     * Send a DNS query to the DNS over HTTPS server and deliver the response to [onResponse].
     */
    fun query(query: ByteArray, onResponse: (ByteArray) -> Unit) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", DNS_MESSAGE.toString())
            .post(query.toRequestBody(DNS_MESSAGE))
            .build()
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Timber.i(e, "DNS over HTTPS query failed.")
                serverFailure(query)?.let(onResponse)
            }

            override fun onResponse(call: Call, response: Response) {
                var answer: ByteArray? = null
                response.use { res ->
                    try {
                        if (res.isSuccessful) {
                            answer = res.body.bytes()
                        } else {
                            Timber.i("DNS over HTTPS server replied with HTTP %d.", res.code)
                        }
                    } catch (e: IOException) {
                        Timber.i(e, "Failed to read DNS over HTTPS response.")
                    }
                }
                val validAnswer = answer?.takeIf { it.size in 12..MAX_DATAGRAM_PAYLOAD }
                    ?: serverFailure(query)
                if (validAnswer != null) {
                    onResponse(validAnswer)
                }
            }
        })
    }

    /**
     * Forget the pooled connections and resolved server addresses after a network change.
     */
    fun resetConnections() {
        bootstrapCache.clear()
        client.connectionPool.evictAll()
    }

    /**
     * Release the client resources.
     */
    fun shutdown() {
        client.dispatcher.cancelAll()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    @Throws(UnknownHostException::class)
    private fun lookup(hostname: String): List<InetAddress> {
        NativeDns.parseInetAddress(hostname)?.let { return listOf(it) }
        val key = hostname.lowercase(Locale.ROOT)
        val cached = bootstrapCache[key]
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.timestampMs < BOOTSTRAP_CACHE_DURATION_MS) {
            return cached.addresses
        }
        for (dnsServer in dnsServerMapper.upstreamDnsServers) {
            val addresses = ArrayList<InetAddress>()
            addresses.addAll(resolve(dnsServer, hostname, NativeDns.TYPE_A))
            addresses.addAll(resolve(dnsServer, hostname, NativeDns.TYPE_AAAA))
            if (addresses.isNotEmpty()) {
                Timber.d("Resolved DNS over HTTPS server %s as %s.", hostname, addresses)
                bootstrapCache[key] = BootstrapCacheEntry(addresses, System.currentTimeMillis())
                return addresses
            }
        }
        if (cached != null) {
            Timber.w("Failed to resolve DNS over HTTPS server %s, use previous addresses.", hostname)
            return cached.addresses
        }
        throw UnknownHostException("Failed to resolve DNS over HTTPS server $hostname")
    }

    private fun resolve(dnsServer: InetAddress, hostname: String, type: Int): List<InetAddress> {
        val queryId = bootstrapQueryId.getAndIncrement() and 0xFFFF
        val queryData = NativeDns.buildDnsQuery(queryId, hostname, type) ?: return emptyList()
        val deadlineNanos = System.nanoTime() + MILLISECONDS.toNanos(BOOTSTRAP_TIMEOUT_MS.toLong())
        try {
            DatagramSocket().use { socket ->
                vpnService?.protect(socket)
                socket.send(DatagramPacket(queryData, queryData.size, dnsServer, 53))
                val buffer = ByteArray(4096)
                while (true) {
                    val remainingMs = MILLISECONDS.convert(
                        deadlineNanos - System.nanoTime(),
                        java.util.concurrent.TimeUnit.NANOSECONDS
                    ).toInt()
                    if (remainingMs <= 0) {
                        break
                    }
                    socket.soTimeout = remainingMs
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val response = buffer.copyOf(packet.length)
                    val answers = NativeDns.readIpAnswers(response, queryId)
                    if (answers != null) {
                        return answers
                    }
                }
            }
        } catch (_: SocketTimeoutException) {
            Timber.d("Bootstrap DNS query to %s timed out.", dnsServer)
        } catch (e: IOException) {
            Timber.d(e, "Bootstrap DNS query to %s failed.", dnsServer)
        }
        return emptyList()
    }

    companion object {
        private val DNS_MESSAGE = "application/dns-message".toMediaType()
        private const val MAX_DATAGRAM_PAYLOAD = 65507
        private const val BOOTSTRAP_CACHE_DURATION_MS = 10L * 60L * 1000L
        private const val BOOTSTRAP_TIMEOUT_MS = 3000

        @JvmStatic
        fun parseUrl(url: String?): HttpUrl? {
            if (url == null) return null
            val httpUrl = url.trim().toHttpUrlOrNull()
            return if (httpUrl != null && httpUrl.isHttps) httpUrl else null
        }

        @JvmStatic
        fun serverFailure(query: ByteArray): ByteArray? = NativeDns.servfailAnswer(query)
    }
}

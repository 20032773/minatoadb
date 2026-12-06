package org.adaway.vpn.dns

import android.system.StructPollfd
import timber.log.Timber
import java.net.DatagramSocket
import java.util.LinkedList
import java.util.Queue
import java.util.function.Consumer

/**
 * This class represents the running DNS queries queue.
 * This queue is time and space bound.
 *
 * @author Bruce BUJON
 */
class DnsQueryQueue {
    /**
     * The packet queue (older packets first, in the queue head).
     */
    private val queries: Queue<DnsQuery> = LinkedList()

    /**
     * Add DNS query to the queue.
     *
     * @param socket   The socket used to query DNS server.
     * @param callback The callback to call with the query response data.
     */
    @Synchronized
    fun addQuery(socket: DatagramSocket, callback: Consumer<ByteArray>) {
        // Apply time constraint by removing timed out queries
        clearTimedOutQueries()
        // Apply space constraint by removing older packet if queue is full
        ensureFreeSpace()
        // Add query to the queue
        queries.add(DnsQuery(socket, callback))
    }

    private fun ensureFreeSpace() {
        if (queries.size > DNS_MAXIMUM_WAITING) {
            val oldestQuery = queries.remove()
            Timber.d("Dropping query due to space constraints: %s.", oldestQuery)
            oldestQuery.close()
        }
    }

    private fun clearTimedOutQueries() {
        val now = System.currentTimeMillis() / 1000
        while (queries.isNotEmpty() && queries.element().isOlderThan(now - DNS_TIMEOUT_SEC)) {
            val timedOutQuery = queries.remove()
            Timber.d("Query %s timed out.", timedOutQuery)
            timedOutQuery.close()
        }
    }

    /**
     * Get the number of pending DNS queries.
     *
     * @return The number of pending DNS queries.
     */
    @Synchronized
    fun size(): Int = queries.size

    /**
     * Get the query pollfds.
     *
     * @return The query pollfds.
     */
    @Synchronized
    fun getQueryFds(): Array<StructPollfd> {
        // Drop the queries nobody answered, so they do not keep the watchdog waiting while idle
        clearTimedOutQueries()
        return queries.map { it.pollfd }.toTypedArray()
    }

    /**
     * Drop all the queries (when the tunnel is established again on another network).
     */
    @Synchronized
    fun clear() {
        while (queries.isNotEmpty()) {
            queries.remove().close()
        }
    }

    /**
     * Handle any responded query.
     */
    fun handleResponses() {
        val answered = ArrayList<DnsQuery>()
        synchronized(this) {
            val iterator = queries.iterator()
            while (iterator.hasNext()) {
                val query = iterator.next()
                if (query.isAnswered()) {
                    iterator.remove()
                    answered.add(query)
                }
            }
        }
        // Read the responses outside the lock: it is the only I/O of the queue
        for (query in answered) {
            query.handleResponse()
        }
    }

    companion object {
        /**
         * The maximum number of responses to wait for.
         */
        private const val DNS_MAXIMUM_WAITING = 1024

        /**
         * The maximum time to wait for the response (in seconds).
         */
        private const val DNS_TIMEOUT_SEC = 10L
    }
}

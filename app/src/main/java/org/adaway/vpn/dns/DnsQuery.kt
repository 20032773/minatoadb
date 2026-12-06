package org.adaway.vpn.dns

import android.os.ParcelFileDescriptor
import android.system.OsConstants.POLLIN
import android.system.StructPollfd
import timber.log.Timber
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.util.function.Consumer

/**
 * This class represents a DNS query.
 *
 * @author Bruce BUJON
 */
class DnsQuery internal constructor(
    /**
     * The socket used to query DNS server.
     */
    private val socket: DatagramSocket,
    /**
     * The callback to call with the query response data.
     */
    private val callback: Consumer<ByteArray>
) : AutoCloseable {
    /**
     * The socket file descriptor duplicate used for polling, closed with the query.
     */
    // fromDatagramSocket() duplicates the file descriptor: keep it to close it with the query
    private val socketPfd: ParcelFileDescriptor = ParcelFileDescriptor.fromDatagramSocket(socket)

    /**
     * The pollfd related to the query to poll the OS with.
     */
    internal val pollfd: StructPollfd = StructPollfd().apply {
        fd = socketPfd.fileDescriptor
        events = POLLIN.toShort()
    }

    /**
     * The query creation time, UNIX timestamp in seconds.
     */
    private val time: Long = System.currentTimeMillis() / 1000

    /**
     * Check whether a query is older than a timestamp.
     *
     * @param timestamp The UNIX timestamp (in seconds) to compare query time with.
     * @return `true` if the query is older than the given timestamp, `false` otherwise.
     */
    internal fun isOlderThan(timestamp: Long): Boolean = time < timestamp

    /**
     * Check whether the query is answered, meaning its socket has received data to read.
     *
     * @return `true` if there is data to read from [socket], `false` otherwise.
     */
    internal fun isAnswered(): Boolean = (pollfd.revents.toInt() and POLLIN) != 0

    /**
     * Read DNS query response and notify callback.
     */
    internal fun handleResponse() {
        try {
            callback.accept(receiveResponse(socket))
        } catch (e: IOException) {
            Timber.w(e, "Could not handle DNS response.")
        } finally {
            close()
        }
    }

    override fun close() {
        try {
            socketPfd.close()
        } catch (e: IOException) {
            Timber.d(e, "Failed to close DNS query socket descriptor.")
        }
        socket.close()
    }

    companion object {
        // DNS over UDP can exceed 1024 bytes when the client advertises EDNS support.
        private const val MAX_UDP_PACKET_SIZE = 65535

        /**
         * Receive the complete DNS datagram without adding unused buffer bytes to the response.
         */
        @JvmStatic
        @Throws(IOException::class)
        fun receiveResponse(socket: DatagramSocket): ByteArray {
            val responseData = ByteArray(MAX_UDP_PACKET_SIZE)
            val responsePacket = DatagramPacket(responseData, responseData.size)
            socket.receive(responsePacket)
            return responseData.copyOf(responsePacket.length)
        }
    }
}

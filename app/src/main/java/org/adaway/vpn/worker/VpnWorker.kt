/*
 * Derived from dns66:
 * Copyright (C) 2016-2019 Julian Andres Klode <jak@jak-linux.org>
 *
 * Derived from AdBuster:
 * Copyright (C) 2016 Daniel Brodie <dbrodie@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3.
 *
 * Contributions shall also be provided under any later versions of the
 * GPL.
 */
package org.adaway.vpn.worker

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants.ENETUNREACH
import android.system.OsConstants.EPERM
import android.system.OsConstants.F_SETFL
import android.system.OsConstants.O_NONBLOCK
import android.system.OsConstants.POLLIN
import android.system.OsConstants.POLLOUT
import android.system.StructPollfd
import org.adaway.helper.PreferenceHelper
import org.adaway.vpn.VpnService
import org.adaway.vpn.VpnStatus.RECONNECTING_NETWORK_ERROR
import org.adaway.vpn.VpnStatus.RUNNING
import org.adaway.vpn.VpnStatus.STARTING
import org.adaway.vpn.VpnStatus.STOPPED
import org.adaway.vpn.VpnStatus.STOPPING
import org.adaway.vpn.dns.DnsPacketProxy
import org.adaway.vpn.dns.DnsQueryQueue
import org.adaway.vpn.dns.DnsServerMapper
import org.adaway.vpn.worker.VpnBuilder.establish
import timber.log.Timber
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.util.Queue
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer

class VpnWorker(
    /**
     * The VPN service, also used as [android.content.Context].
     */
    private val vpnService: VpnService
) : DnsPacketProxy.EventLoop {
    /**
     * The queue of packets to send to the device.
     */
    private val deviceWrites: Queue<ByteArray> = ConcurrentLinkedQueue()

    /**
     * The queue of DNS queries.
     */
    private val dnsQueryQueue: DnsQueryQueue = DnsQueryQueue()

    // The mapping between fake and real dns addresses
    private val dnsServerMapper: DnsServerMapper = DnsServerMapper()

    // The object where we actually handle packets.
    private val dnsPacketProxy: DnsPacketProxy = DnsPacketProxy(this, dnsServerMapper)

    private val connectionThrottler: VpnConnectionThrottler = VpnConnectionThrottler()
    private val connectionMonitor: VpnConnectionMonitor = VpnConnectionMonitor(vpnService)

    // Watch dog that checks our connection is alive.
    private val vpnWatchDog: VpnWatchdog = VpnWatchdog()

    /**
     * The VPN worker executor (`null` if not started).
     */
    private val executor: AtomicReference<ExecutorService?> = AtomicReference(null)

    /**
     * The VPN network interface (`null` if not established).
     */
    private val vpnNetworkInterface: AtomicReference<ParcelFileDescriptor?> = AtomicReference(null)

    /**
     * The write end of the pipe polled by the worker to wake it up on stop (`null` if not running).
     * Closing the tunnel file descriptor does not wake up a thread blocked in poll.
     */
    private val wakeUpFd: AtomicReference<FileDescriptor?> = AtomicReference(null)

    /**
     * The write end of the pipe signaled whenever an async callback (e.g. DoH) queues a packet for writing.
     */
    private val writeSignalFd: AtomicReference<FileDescriptor?> = AtomicReference(null)

    /**
     * The current worker run number: a worker whose run is no longer the current one was replaced
     * (it may outlive its executor shutdown while blocked in a native call) and must leave without
     * touching the shared state or notifying any status.
     */
    private val currentRun: AtomicInteger = AtomicInteger(0)

    /**
     * Start the VPN worker.
     * Kill the current worker and restart it if already running.
     */
    fun start() {
        Timber.d("Starting VPN thread…")
        stopPreviousWorker()
        val run = currentRun.incrementAndGet()
        val newExecutor = Executors.newFixedThreadPool(2)
        newExecutor.submit { work(run) }
        newExecutor.submit(connectionMonitor::monitor)
        setExecutor(newExecutor)
        Timber.i("VPN thread started.")
    }

    /**
     * Stop the VPN worker.
     */
    fun stop() {
        Timber.d("Stopping VPN thread.")
        connectionMonitor.reset()
        currentRun.incrementAndGet()
        // Interrupt the worker before waking it up so it cannot miss both signals
        setExecutor(null)
        forceCloseTunnel()
        dnsServerMapper.reset()
        dnsPacketProxy.shutdown()
        Timber.i("VPN thread stopped.")
    }

    /**
     * Stop the previous worker, if any, and wait for it to end so it never overlaps with a new one.
     */
    private fun stopPreviousWorker() {
        val oldExecutor = executor.getAndSet(null) ?: return
        Timber.d("Stopping previous VPN worker…")
        connectionMonitor.reset()
        // Interrupt the worker before waking it up so it cannot miss both signals
        oldExecutor.shutdownNow()
        forceCloseTunnel()
        dnsServerMapper.reset()
        try {
            if (!oldExecutor.awaitTermination(WORKER_STOP_TIMEOUT_MS, MILLISECONDS)) {
                Timber.w("Previous VPN worker did not stop in time.")
            }
        } catch (e: InterruptedException) {
            Timber.d(e, "Interrupted while waiting for previous VPN worker to stop.")
            Thread.currentThread().interrupt()
        }
    }

    /**
     * Keep track of the worker executor.
     * Shut the previous one down if it exists.
     *
     * @param newExecutor The new worker executor, `null` if no executor any more.
     */
    private fun setExecutor(newExecutor: ExecutorService?) {
        val oldExecutor = executor.getAndSet(newExecutor)
        if (oldExecutor != null) {
            Timber.d("Shutting down VPN executor…")
            oldExecutor.shutdownNow()
            Timber.d("VPN executor shut down.")
        }
    }

    /**
     * Allow the next connection right now, without waiting for the reconnection throttling.
     */
    fun resetThrottling() {
        connectionThrottler.reset()
    }

    /**
     * Get the upstream the running tunnel was established with.
     *
     * @return The upstream fingerprint, `null` if the tunnel is not established.
     * @see DnsServerMapper.Upstream.getFingerprint
     */
    fun getUpstreamFingerprint(): String? =
        if (vpnNetworkInterface.get() == null) null else dnsServerMapper.getFingerprint()

    /**
     * Force close the tunnel connection.
     */
    private fun forceCloseTunnel() {
        // Wake up the worker blocked in poll
        val wakeUp = wakeUpFd.getAndSet(null)
        if (wakeUp != null) {
            closeQuietly(wakeUp)
        }
        val networkInterface = vpnNetworkInterface.get()
        if (networkInterface != null) {
            try {
                networkInterface.close()
            } catch (e: IOException) {
                Timber.w(e, "Failed to close VPN network interface.")
            }
        }
    }

    private fun isCurrent(run: Int): Boolean =
        !Thread.currentThread().isInterrupted && currentRun.get() == run

    private fun work(run: Int) {
        Timber.d("Starting work (run %d)…", run)
        // Initialize context
        dnsPacketProxy.initialize(vpnService)
        // Initialize the watchdog
        vpnWatchDog.initialize(PreferenceHelper.getVpnWatchdogEnabled(vpnService))
        // Try connecting the vpn continuously
        while (isCurrent(run)) {
            try {
                connectionThrottler.throttle()
                if (!isCurrent(run)) {
                    break
                }
                vpnService.notifyVpnStatus(STARTING)
                runVpn(run)
                Timber.i("Told to stop")
                break
            } catch (e: InterruptedException) {
                Timber.d(e, "Failed to wait for connexion throttling.")
                Thread.currentThread().interrupt()
                break
            } catch (e: VpnNetworkException) {
                if (!isCurrent(run)) {
                    Timber.d(e, "VPN worker stopped while running.")
                    break
                }
                Timber.w(e, "Network exception in vpn thread, reconnecting…")
                // If an exception was thrown, notify status and try again
                vpnService.notifyVpnStatus(RECONNECTING_NETWORK_ERROR)
            } catch (e: IOException) {
                if (!isCurrent(run)) {
                    Timber.d(e, "VPN worker stopped while running.")
                    break
                }
                Timber.w(e, "Network exception in vpn thread, reconnecting…")
                // If an exception was thrown, notify status and try again
                vpnService.notifyVpnStatus(RECONNECTING_NETWORK_ERROR)
            }
        }
        // The VPN service updates its status itself when it stops or restarts the worker
        if (isCurrent(run)) {
            vpnService.notifyVpnStatus(STOPPING)
            vpnService.notifyVpnStatus(STOPPED)
        }
        Timber.d("Exiting work.")
    }

    @Throws(IOException::class, VpnNetworkException::class)
    private fun runVpn(run: Int) {
        // Allocate the buffer for a single packet.
        val packet = ByteArray(MAX_PACKET_SIZE)
        // Create the pipe to wake up the worker on stop, and a second pipe for async write notifications (DoH)
        val wakeUpPipe: Array<FileDescriptor>
        val writePipe: Array<FileDescriptor>
        try {
            wakeUpPipe = Os.pipe()
            writePipe = Os.pipe()
            Os.fcntlInt(writePipe[0], F_SETFL, O_NONBLOCK)
            Os.fcntlInt(writePipe[1], F_SETFL, O_NONBLOCK)
        } catch (e: ErrnoException) {
            throw IOException("Failed to create wake up pipes.", e)
        }
        wakeUpFd.set(wakeUpPipe[1])
        writeSignalFd.set(writePipe[1])

        // Authenticate and configure the virtual network interface.
        try {
            establish(vpnService, dnsServerMapper).use { pfd ->
                // Read and write views of the tunnel device
                FileInputStream(pfd.fileDescriptor).use { inputStream ->
                    FileOutputStream(pfd.fileDescriptor).use { outputStream ->
                        // Store reference to network interface to close it externally on demand
                        vpnNetworkInterface.set(pfd)
                        // Queries sent over the previous network will never be answered on this one
                        dnsQueryQueue.clear()
                        deviceWrites.clear()
                        // Initialize connection monitor
                        connectionMonitor.initialize()

                        // Update address to ping with default DNS server
                        vpnWatchDog.setTarget(dnsServerMapper.getDefaultDnsServerAddress())

                        // Now we are connected. Set the flag and show the message.
                        vpnService.notifyVpnStatus(RUNNING)

                        // We keep forwarding packets till something goes wrong.
                        var deviceOpened = true
                        while (deviceOpened && isCurrent(run)) {
                            deviceOpened = doOne(inputStream, outputStream, packet, wakeUpPipe[0], writePipe[0])
                        }
                    }
                }
            }
        } finally {
            // A replaced worker must not clear the state of the one that took over
            if (currentRun.get() == run) {
                vpnNetworkInterface.set(null)
                dnsServerMapper.reset()
            }
            closeQuietly(wakeUpPipe[0])
            if (wakeUpFd.compareAndSet(wakeUpPipe[1], null)) {
                closeQuietly(wakeUpPipe[1])
            }
            writeSignalFd.compareAndSet(writePipe[1], null)
            closeQuietly(writePipe[0])
            closeQuietly(writePipe[1])
        }
    }

    @Throws(IOException::class, VpnNetworkException::class)
    private fun doOne(
        inputStream: FileInputStream,
        fileOutputStream: FileOutputStream,
        packet: ByteArray,
        wakeUpReadFd: FileDescriptor,
        writeReadFd: FileDescriptor
    ): Boolean {
        // Create poll FD on tunnel
        val deviceFd = StructPollfd().apply {
            fd = inputStream.fd
            events = (POLLIN or if (deviceWrites.isNotEmpty()) POLLOUT else 0).toShort()
        }
        // Create poll FD on wake up pipe
        val wakeUpPollFd = StructPollfd().apply {
            fd = wakeUpReadFd
            events = POLLIN.toShort()
        }
        // Create poll FD on async write signal pipe
        val writeSignalPollFd = StructPollfd().apply {
            fd = writeReadFd
            events = POLLIN.toShort()
        }
        val queryFds = dnsQueryQueue.getQueryFds()
        val polls = arrayOfNulls<StructPollfd>(3 + queryFds.size)
        polls[0] = deviceFd
        polls[1] = wakeUpPollFd
        polls[2] = writeSignalPollFd
        System.arraycopy(queryFds, 0, polls, 3, queryFds.size)

        val deviceReadyToWrite: Boolean
        val deviceReadyToRead: Boolean
        try {
            Timber.d("doOne: Polling %d file descriptors.", polls.size)
            val numberOfEvents = Os.poll(polls, vpnWatchDog.getPollTimeout())
            if (wakeUpPollFd.revents.toInt() != 0) {
                Timber.d("VPN worker woken up to stop.")
                return false
            }
            if (writeSignalPollFd.revents.toInt() != 0) {
                drainPipe(writeReadFd)
            }
            if (numberOfEvents == 0) {
                // An idle network is not a dead connection: only check it while waiting for something
                if (queryFds.isNotEmpty() || deviceWrites.isNotEmpty()) {
                    vpnWatchDog.handleTimeout()
                }
                return true
            }
            deviceReadyToWrite = (deviceFd.revents.toInt() and POLLOUT) != 0
            deviceReadyToRead = (deviceFd.revents.toInt() and POLLIN) != 0
        } catch (e: ErrnoException) {
            throw IOException("Failed to wait for event on file descriptors. Error number: ${e.errno}", e)
        }

        // Need to do this before reading from the device, otherwise a new insertion there could
        // invalidate one of the sockets we want to read from either due to size or time out
        // constraints
        dnsQueryQueue.handleResponses()
        if (deviceReadyToWrite || deviceWrites.isNotEmpty()) {
            writeToDevice(fileOutputStream)
        }
        if (deviceReadyToRead) {
            return readPacketFromDevice(inputStream, packet) != -1
        }
        return true
    }

    @Throws(IOException::class)
    private fun writeToDevice(fileOutputStream: FileOutputStream) {
        Timber.d("Write to device %d packets.", deviceWrites.size)
        try {
            while (true) {
                val ipPacketData = deviceWrites.poll() ?: break
                fileOutputStream.write(ipPacketData)
            }
        } catch (e: IOException) {
            throw IOException("Failed to write to tunnel output stream.", e)
        }
    }

    @Throws(IOException::class)
    private fun readPacketFromDevice(inputStream: FileInputStream, packet: ByteArray): Int {
        Timber.d("Read a packet from device.")
        // Read the outgoing packet from the input stream.
        val length = inputStream.read(packet)
        if (length < 0) {
            Timber.d("Tunnel input stream closed.")
        } else if (length == 0) {
            Timber.d("Read empty packet from tunnel.")
        } else {
            val readPacket = packet.copyOf(length)
            vpnWatchDog.handlePacket(readPacket)
            try {
                dnsPacketProxy.handleDnsRequest(readPacket)
            } catch (e: RuntimeException) {
                // A packet the proxy cannot handle must never stop the tunnel
                Timber.w(e, "Discarding a packet that failed to be handled.")
            }
        }
        return length
    }

    @Throws(IOException::class)
    override fun forwardPacket(packet: DatagramPacket) {
        try {
            DatagramSocket().use { dnsSocket ->
                vpnService.protect(dnsSocket)
                dnsSocket.send(packet)
            }
        } catch (e: IOException) {
            throw IOException("Failed to forward packet.", e)
        }
    }

    @Throws(IOException::class)
    override fun forwardPacket(packet: DatagramPacket, callback: Consumer<ByteArray>) {
        var dnsSocket: DatagramSocket? = null
        try {
            dnsSocket = DatagramSocket()
            // Packets to be sent to the real DNS server will need to be protected from the VPN
            vpnService.protect(dnsSocket)
            dnsSocket.send(packet)
            // Enqueue DNS query
            dnsQueryQueue.addQuery(dnsSocket, callback)
        } catch (e: IOException) {
            dnsSocket?.close()
            val cause = e.cause
            if (cause is ErrnoException && (cause.errno == ENETUNREACH || cause.errno == EPERM)) {
                throw IOException("Cannot send message:", e)
            }
            Timber.w(e, "handleDnsRequest: Could not send packet to upstream")
        }
    }

    override fun addQuery(socket: DatagramSocket, callback: Consumer<ByteArray>) {
        dnsQueryQueue.addQuery(socket, callback)
    }

    override fun queueDeviceWrite(packet: ByteArray) {
        deviceWrites.add(packet)
        val fd = writeSignalFd.get()
        if (fd != null) {
            try {
                Os.write(fd, byteArrayOf(1), 0, 1)
            } catch (_: ErrnoException) {
                // Non-blocking pipe already signaled or closed
            } catch (_: IOException) {
                // Non-blocking pipe already signaled or closed
            }
        }
    }

    companion object {
        /**
         * Maximum packet size is constrained by the MTU, which is given as a signed short.
         */
        private const val MAX_PACKET_SIZE = Short.MAX_VALUE.toInt()

        /**
         * Maximum time to wait for the previous worker to stop before starting a new one (in milliseconds).
         */
        private const val WORKER_STOP_TIMEOUT_MS = 1000L

        private fun closeQuietly(fd: FileDescriptor) {
            try {
                Os.close(fd)
            } catch (e: ErrnoException) {
                Timber.d(e, "Failed to close file descriptor.")
            }
        }

        private fun drainPipe(fd: FileDescriptor) {
            val buf = ByteArray(64)
            try {
                while (Os.read(fd, buf, 0, buf.size) > 0) {
                    // drain all pending bytes
                }
            } catch (_: ErrnoException) {
                // EAGAIN when pipe is empty
            } catch (_: IOException) {
                // EAGAIN when pipe is empty
            }
        }
    }
}

package org.adaway.vpn.worker

import timber.log.Timber
import kotlin.math.max
import kotlin.math.min

/**
 * This class limits how often the VPN connection is established.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
internal class VpnConnectionThrottler {
    /**
     * The current timeout before any new connection establishment (in ms).
     */
    @Volatile
    private var timeout: Long = INITIAL_TIMEOUT_MS

    /**
     * The last time the throttler was called (timestamp in ms, `0` if not initialized).
     */
    @Volatile
    private var time: Long = 0

    /**
     * Limit the VPN connection to be established too often.
     *
     * @throws InterruptedException If the throttler cannot wait to delay the VPN connection.
     */
    @Throws(InterruptedException::class)
    fun throttle() {
        val now = System.currentTimeMillis()
        // Check first call
        if (time == 0L) {
            time = now
            return
        }
        // Compute time between two throttle calls
        val elapsedTimeBetweenCall = now - time
        // If the call happens before the time out
        if (elapsedTimeBetweenCall < timeout) {
            time = now
            // Increase timeout and wait the remaining time to limit connexion
            increaseTimeout()
            val remainingTime = timeout - elapsedTimeBetweenCall
            Timber.d("Limiting the connexion by wait for %ds.", remainingTime / 1000)
            Thread.sleep(remainingTime)
        } else {
            // If the call happens after the timeout
            time = now
            // Decrease the time out (up to restoring it) and do no limit connexion
            decreaseTimeout(elapsedTimeBetweenCall > MAXIMUM_TIMEOUT_MS)
            Timber.d("Allowing the connexion right now.")
        }
    }

    /**
     * Allow the next connection right now (the user started the VPN or the network came back).
     */
    fun reset() {
        time = 0
        timeout = INITIAL_TIMEOUT_MS
    }

    private fun increaseTimeout() {
        timeout = min(timeout * 2, MAXIMUM_TIMEOUT_MS)
        Timber.d("Increasing timeout to %ds", timeout / 1000)
    }

    private fun decreaseTimeout(reset: Boolean) {
        timeout = if (reset) INITIAL_TIMEOUT_MS else max(timeout / 4, INITIAL_TIMEOUT_MS)
        Timber.d("Decreasing timeout to %ds.", timeout / 1000)
    }

    companion object {
        private const val INITIAL_TIMEOUT_MS = 1_000L
        private const val MAXIMUM_TIMEOUT_MS = 128_000L
    }
}

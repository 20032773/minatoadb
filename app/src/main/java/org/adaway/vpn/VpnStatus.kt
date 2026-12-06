package org.adaway.vpn

import androidx.annotation.StringRes
import org.adaway.R

enum class VpnStatus(
    private val code: Int,
    @get:StringRes val textResource: Int
) {
    STARTING(10, R.string.vpn_notification_starting),
    RUNNING(11, R.string.vpn_notification_running),
    STOPPING(20, R.string.vpn_notification_stopping),
    WAITING_FOR_NETWORK(21, R.string.vpn_notification_waiting_for_net),
    RECONNECTING(22, R.string.vpn_notification_reconnecting),
    RECONNECTING_NETWORK_ERROR(23, R.string.vpn_notification_reconnecting_error),
    STOPPED(0, R.string.vpn_notification_stopped);

    fun toCode(): Int = code

    fun isStarted(): Boolean = this != STOPPED

    companion object {
        @JvmStatic
        fun fromCode(code: Int): VpnStatus =
            values().firstOrNull { it.code == code } ?: STOPPED
    }
}

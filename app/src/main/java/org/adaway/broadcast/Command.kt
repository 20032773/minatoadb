package org.adaway.broadcast

import android.content.Intent
import timber.log.Timber

enum class Command {
    START,
    STOP,
    PAUSE,
    RESUME,
    UNKNOWN;

    fun appendToIntent(intent: Intent) {
        intent.putExtra(INTENT_EXTRA_COMMAND, name)
    }

    companion object {
        private const val INTENT_EXTRA_COMMAND = "COMMAND"

        @JvmStatic
        fun readFromIntent(intent: Intent?): Command {
            val commandName = intent?.getStringExtra(INTENT_EXTRA_COMMAND) ?: return UNKNOWN
            return try {
                valueOf(commandName)
            } catch (_: IllegalArgumentException) {
                Timber.w("Failed to read command named %s.", commandName)
                UNKNOWN
            }
        }
    }
}

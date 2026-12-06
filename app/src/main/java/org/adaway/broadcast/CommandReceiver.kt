package org.adaway.broadcast

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.adaway.AdAwayApplication
import org.adaway.model.adblocking.AdBlockModel
import org.adaway.model.error.HostErrorException
import timber.log.Timber

class CommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (SEND_COMMAND_ACTION == intent.action) {
            val adBlockModel = (context.applicationContext as AdAwayApplication).adBlockModel
            val command = Command.readFromIntent(intent)
            Timber.i("CommandReceiver invoked with command %s.", command)
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    executeCommand(adBlockModel, command)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    private fun executeCommand(adBlockModel: AdBlockModel, command: Command) {
        try {
            when (command) {
                Command.START -> adBlockModel.apply()
                Command.STOP -> adBlockModel.revert()
                Command.PAUSE -> adBlockModel.pause()
                Command.RESUME -> adBlockModel.resume()
                Command.UNKNOWN -> Timber.i("Failed to run an unsupported command.")
            }
        } catch (e: HostErrorException) {
            Timber.w(e, "Failed to apply ad block command %s.", command)
        }
    }

    companion object {
        const val SEND_COMMAND_ACTION = "com.minatoadb.action.SEND_COMMAND"
    }
}

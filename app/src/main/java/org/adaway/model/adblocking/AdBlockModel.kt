package org.adaway.model.adblocking

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.adaway.model.error.HostErrorException
import org.adaway.model.root.RootModel
import org.adaway.model.vpn.DnsStats
import org.adaway.model.vpn.VpnModel
import org.adaway.util.Constants
import timber.log.Timber

/**
 * This class is the base model for all ad block model.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
abstract class AdBlockModel protected constructor(
    /**
     * The application context.
     */
    @JvmField
    protected val context: Context
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * The hosts installation status:
     * - `true` if hosts list is installed,
     * - `false` if default hosts file.
     */
    @JvmField
    protected val applied: MutableStateFlow<Boolean> = MutableStateFlow(false)

    /**
     * The model state.
     */
    private val _state: MutableStateFlow<String> = MutableStateFlow("")

    @Volatile
    private var pausedUntilTimestamp: Long

    /**
     * The end of the current pause (timestamp in milliseconds), `0` if not paused.
     */
    private val pausedUntilData: MutableStateFlow<Long>

    /**
     * Get the end of the current pause.
     *
     * @return The end of the pause (timestamp in milliseconds), `0` if not paused.
     */
    val pausedUntil: StateFlow<Long>

    /**
     * Resumes on time while the process is alive (the scheduled job may run minutes late).
     */
    private var resumeJob: Job? = null

    init {
        val storedPause = getPreferences().getLong(PAUSED_UNTIL_KEY, 0)
        pausedUntilTimestamp = if (storedPause > System.currentTimeMillis()) storedPause else 0
        pausedUntilData = MutableStateFlow(pausedUntilTimestamp)
        pausedUntil = pausedUntilData.asStateFlow()
    }

    /**
     * Check whether the ad blocking is paused.
     *
     * @return `true` if the ad blocking is paused, `false` otherwise.
     */
    val isPaused: Boolean
        get() = pausedUntilTimestamp > System.currentTimeMillis()

    /**
     * Get the end of the current pause, readable from any thread.
     *
     * @return The end of the pause (timestamp in milliseconds), `0` if not paused.
     */
    val pauseEnd: Long
        get() = pausedUntilTimestamp

    /**
     * Pause the ad blocking for [PAUSE_DURATION_MS]. It is resumed automatically.
     *
     * @throws HostErrorException If the ad blocking could not be paused.
     */
    @Synchronized
    @Throws(HostErrorException::class)
    fun pause() {
        val until = System.currentTimeMillis() + PAUSE_DURATION_MS
        val alreadyPaused = isPaused
        setPausedUntil(until)
        // Precise in-process timer, with a background job as fallback if the process is killed
        resumeJob?.cancel()
        resumeJob = ioScope.launch {
            delay(PAUSE_DURATION_MS)
            try {
                resume()
            } catch (e: HostErrorException) {
                Timber.w(e, "Failed to resume ad blocking.")
            }
        }
        PauseResumeWorker.schedule(context, PAUSE_DURATION_MS)
        if (!alreadyPaused) {
            onPause()
        }
    }

    /**
     * Resume the ad blocking if paused.
     *
     * @throws HostErrorException If the ad blocking could not be resumed.
     */
    @Synchronized
    @Throws(HostErrorException::class)
    fun resume() {
        resume(true)
    }

    /**
     * Resume the ad blocking from the scheduled job, without cancelling the running job itself.
     *
     * @throws HostErrorException If the ad blocking could not be resumed.
     */
    @Synchronized
    @Throws(HostErrorException::class)
    internal fun resumeFromJob() {
        resume(false)
    }

    @Throws(HostErrorException::class)
    private fun resume(cancelJob: Boolean) {
        if (pausedUntilTimestamp == 0L) {
            return
        }
        setPausedUntil(0)
        resumeJob?.cancel()
        resumeJob = null
        if (cancelJob) {
            PauseResumeWorker.cancel(context)
        }
        onResume()
    }

    /**
     * Stop blocking for the pause. Nothing to do by default: blocking checks [isPaused].
     *
     * @throws HostErrorException If the ad blocking could not be paused.
     */
    @Throws(HostErrorException::class)
    protected open fun onPause() {
        // Nothing to do by default
    }

    /**
     * Restore the blocking at the end of a pause.
     *
     * @throws HostErrorException If the ad blocking could not be resumed.
     */
    @Throws(HostErrorException::class)
    protected open fun onResume() {
        // Nothing to do by default
    }

    private fun setPausedUntil(until: Long) {
        pausedUntilTimestamp = until
        pausedUntilData.value = until
        getPreferences().edit().putLong(PAUSED_UNTIL_KEY, until).apply()
    }

    private fun getPreferences(): SharedPreferences =
        context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Get ad block method.
     *
     * @return The ad block method of this model.
     */
    abstract val method: AdBlockMethod

    /**
     * Checks if hosts list is applied.
     *
     * @return `true` if applied, `false` if default.
     */
    val isApplied: StateFlow<Boolean> = applied.asStateFlow()

    /**
     * Checks the actual state of the ad blocking, not the cached [isApplied] value.
     * Must be called from a background thread.
     *
     * @return `true` if the ad blocking is currently applied, `false` otherwise.
     */
    open val isAppliedNow: Boolean
        get() = applied.value

    /**
     * Apply hosts list.
     *
     * @throws HostErrorException If the model configuration could not be applied.
     */
    @Throws(HostErrorException::class)
    abstract fun apply()

    /**
     * Revert the hosts list to the default one.
     *
     * @throws HostErrorException If the model configuration could not be revert.
     */
    @Throws(HostErrorException::class)
    abstract fun revert()

    /**
     * Get the model state.
     *
     * @return The model state.
     */
    val state: StateFlow<String> = _state.asStateFlow()

    protected fun setState(@StringRes stateResId: Int, vararg details: Any) {
        val state = context.getString(stateResId, *details)
        Timber.d(state)
        _state.value = state
    }

    /**
     * Whether logs are recording or not.
     */
    abstract var isRecordingLogs: Boolean

    /**
     * Get logs, unique and sorted by date, older first.
     */
    abstract val logs: List<String>

    /**
     * Clear logs.
     */
    abstract fun clearLogs()

    /**
     * Get the applications which requested a logged host.
     *
     * @param host The logged host.
     * @return The application keys (see [org.adaway.model.vpn.AppKeys]), empty if unknown.
     */
    open fun getLogApps(host: String): List<String> = emptyList()

    /**
     * Get the DNS request statistics.
     *
     * @return The statistics, `null` if the ad block method does not count requests.
     */
    open val stats: DnsStats?
        get() = null

    /**
     * Release background jobs and scopes when switching ad-block methods.
     */
    open fun release() {
        resumeJob?.cancel()
        resumeJob = null
        ioScope.cancel()
    }

    companion object {
        /**
         * The duration of a pause of the ad blocking (in milliseconds).
         */
        const val PAUSE_DURATION_MS: Long = 5 * 60 * 1000L
        private const val PAUSED_UNTIL_KEY = "pausedUntil"

        /**
         * Instantiate ad block model.
         *
         * @param context The application context.
         * @param method  The ad block method to get model.
         * @return The instantiated model.
         */
        @JvmStatic
        fun build(context: Context, method: AdBlockMethod): AdBlockModel = when (method) {
            AdBlockMethod.ROOT -> RootModel(context)
            AdBlockMethod.VPN -> VpnModel(context)
            else -> UndefinedBlockModel(context)
        }
    }
}

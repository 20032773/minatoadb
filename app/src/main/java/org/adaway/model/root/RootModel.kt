package org.adaway.model.root

import android.content.Context
import android.content.Context.MODE_PRIVATE
import android.os.SystemClock
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.adaway.R
import org.adaway.db.AppDatabase
import org.adaway.db.dao.HostEntryDao
import org.adaway.db.dao.HostsSourceDao
import org.adaway.db.entity.ListType.REDIRECTED
import org.adaway.helper.PreferenceHelper
import org.adaway.model.adblocking.AdBlockMethod
import org.adaway.model.adblocking.AdBlockMethod.ROOT
import org.adaway.model.adblocking.AdBlockModel
import org.adaway.model.error.HostError.COPY_FAIL
import org.adaway.model.error.HostError.NOT_ENOUGH_SPACE
import org.adaway.model.error.HostError.PRIVATE_FILE_FAILED
import org.adaway.model.error.HostError.REVERT_FAIL
import org.adaway.model.error.HostErrorException
import org.adaway.model.root.MountType.READ_ONLY
import org.adaway.model.root.MountType.READ_WRITE
import org.adaway.model.root.ShellUtils.isWritable
import org.adaway.model.root.ShellUtils.mergeAllLines
import org.adaway.util.Constants.ANDROID_SYSTEM_ETC_HOSTS
import org.adaway.util.Constants.COMMAND_CHMOD_644
import org.adaway.util.Constants.COMMAND_CHOWN
import org.adaway.util.Constants.DEFAULT_HOSTS_FILENAME
import org.adaway.util.Constants.HOSTS_FILENAME
import org.adaway.util.Constants.LINE_SEPARATOR
import org.adaway.util.Constants.LOCALHOST_HOSTNAME
import org.adaway.util.Constants.LOCALHOST_IPV4
import org.adaway.util.Constants.LOCALHOST_IPV6
import timber.log.Timber
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * This class is the model to represent hosts file installation.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class RootModel(context: Context) : AdBlockModel(context) {
    private val hostsSourceDao: HostsSourceDao
    private val hostEntryDao: HostEntryDao
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        val database = AppDatabase.getInstance(this.context)
        hostsSourceDao = database.hostsSourceDao()
        hostEntryDao = database.hostEntryDao()
        ioScope.launch {
            checkApplied()
            syncPreferences(context)
        }
    }

    override val method: AdBlockMethod
        get() = ROOT

    @Throws(HostErrorException::class)
    override fun apply() {
        setState(R.string.status_apply_sources)
        setState(R.string.status_create_new_hosts)
        createNewHostsFile()
        setState(R.string.status_copy_new_hosts)
        copyNewHostsFile()
        setState(R.string.status_check_copy)
        setState(R.string.status_hosts_updated)
        ensureRootStartedAt()
        applied.value = true
    }

    /**
     * Revert to the default hosts file.
     *
     * @throws HostErrorException If the hosts file could not be reverted.
     */
    @Throws(HostErrorException::class)
    override fun revert() {
        revertInternal(clearStartedAt = true)
    }

    @Throws(HostErrorException::class)
    private fun revertInternal(clearStartedAt: Boolean) {
        setState(R.string.status_revert)
        try {
            revertHostFile()
            setState(R.string.status_revert_done)
            if (clearStartedAt) {
                PreferenceHelper.setRootStartedAt(context, 0L)
            }
            applied.value = false
        } catch (exception: IOException) {
            throw HostErrorException(REVERT_FAIL, exception)
        }
    }

    @Throws(HostErrorException::class)
    override fun onPause() {
        // The hosts file has no bypass: restore the default one during the pause (keep uptime counter)
        revertInternal(clearStartedAt = false)
    }

    @Throws(HostErrorException::class)
    override fun onResume() {
        apply()
    }

    override var isRecordingLogs: Boolean
        get() = TcpdumpUtils.isTcpdumpRunning()
        set(recording) {
            if (recording) {
                TcpdumpUtils.startTcpdump(context)
            } else {
                TcpdumpUtils.stopTcpdump()
            }
        }

    override val logs: List<String>
        get() = TcpdumpUtils.getLogs(context)

    override fun clearLogs() {
        TcpdumpUtils.clearLogFile(context)
    }

    private fun checkApplied() {
        val nowApplied = isAppliedNow
        if (nowApplied) {
            ensureRootStartedAt()
        } else if (!isPaused) {
            PreferenceHelper.setRootStartedAt(context, 0L)
        }
        applied.value = nowApplied
    }

    private fun ensureRootStartedAt() {
        val startedAt = PreferenceHelper.getRootStartedAt(context)
        val bootTime = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        if (startedAt <= 0L || startedAt < bootTime) {
            PreferenceHelper.setRootStartedAt(context, System.currentTimeMillis())
        }
    }

    override val isAppliedNow: Boolean
        get() {
            val result = Shell.cmd("head -n 1 $ANDROID_SYSTEM_ETC_HOSTS").exec()
            if (!result.isSuccess) {
                Timber.e("Failed to read first line of hosts file. Error code: %s", result.code)
                return false
            }
            return mergeAllLines(result.out).startsWith(HEADER1)
        }

    private fun syncPreferences(context: Context) {
        // Replace the executables still running from a previous application version
        if (TcpdumpUtils.stopStaleTcpdump(context)) {
            TcpdumpUtils.startTcpdump(context)
        }
    }

    private fun deleteNewHostsFile() {
        context.deleteFile(HOSTS_FILENAME)
    }

    @Throws(HostErrorException::class)
    private fun copyNewHostsFile() {
        try {
            copyHostsFile(HOSTS_FILENAME)
        } catch (exception: CommandException) {
            throw HostErrorException(COPY_FAIL, exception)
        }
    }

    /**
     * Create a new hosts file in a private file from downloaded hosts sources.
     *
     * @throws HostErrorException If the new hosts file could not be created.
     */
    override fun release() {
        super.release()
        ioScope.cancel()
    }

    @Throws(HostErrorException::class)
    private fun createNewHostsFile() {
        deleteNewHostsFile()
        try {
            BufferedWriter(
                OutputStreamWriter(context.openFileOutput(HOSTS_FILENAME, MODE_PRIVATE)),
                HOSTS_WRITER_BUFFER_SIZE
            ).use { writer ->
                writeHostsHeader(writer)
                writeLoopbackToHosts(writer)
                writeHosts(writer)
            }
        } catch (exception: IOException) {
            throw HostErrorException(PRIVATE_FILE_FAILED, exception)
        }
    }

    @Throws(IOException::class)
    private fun writeHostsHeader(writer: BufferedWriter) {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val date = formatter.format(Date())
        writer.write(HEADER1)
        writer.write(date)
        writer.newLine()
        writer.write(HEADER2)
        writer.newLine()
        writer.write(HEADER_SOURCES)
        writer.newLine()
        for (hostsSource in hostsSourceDao.getEnabled()) {
            writer.write("# - ${hostsSource.label}:${hostsSource.url}")
            writer.newLine()
        }
        writer.newLine()
    }

    @Throws(IOException::class)
    private fun writeLoopbackToHosts(writer: BufferedWriter) {
        writer.write("$LOCALHOST_IPV4 $LOCALHOST_HOSTNAME")
        writer.newLine()
        writer.write("$LOCALHOST_IPV6 $LOCALHOST_HOSTNAME")
        writer.newLine()
    }

    @Throws(IOException::class)
    private fun writeHosts(writer: BufferedWriter) {
        val redirectionIpv4 = PreferenceHelper.getRedirectionIpv4(context)
        val redirectionIpv6 = PreferenceHelper.getRedirectionIpv6(context)
        val enableIpv6 = PreferenceHelper.getEnableIpv6(context)
        for (entry in hostEntryDao.getAll()) {
            val hostname = entry.host
            // Hosts files do not support wildcards: subdomain entries only work in VPN mode
            if ('*' in hostname) {
                continue
            }
            if (entry.type == REDIRECTED) {
                writer.write(entry.redirection ?: redirectionIpv4)
                writer.write(' '.code)
                writer.write(hostname)
                writer.write('\n'.code)
            } else {
                writer.write(redirectionIpv4)
                writer.write(' '.code)
                writer.write(hostname)
                writer.write('\n'.code)
                if (enableIpv6) {
                    writer.write(redirectionIpv6)
                    writer.write(' '.code)
                    writer.write(hostname)
                    writer.write('\n'.code)
                }
            }
        }
    }

    /**
     * Revert to default hosts file.
     *
     * @throws IOException If the hosts file could not be reverted.
     */
    @Throws(IOException::class)
    private fun revertHostFile() {
        try {
            context.openFileOutput(DEFAULT_HOSTS_FILENAME, MODE_PRIVATE).use { fos ->
                val localhost = "$LOCALHOST_IPV4 $LOCALHOST_HOSTNAME$LINE_SEPARATOR" +
                    "$LOCALHOST_IPV6 $LOCALHOST_HOSTNAME$LINE_SEPARATOR"
                fos.write(localhost.toByteArray())
            }
            try {
                copyHostsFile(DEFAULT_HOSTS_FILENAME)
            } finally {
                context.deleteFile(DEFAULT_HOSTS_FILENAME)
            }
        } catch (exception: Exception) {
            throw IOException("Unable to revert hosts file.", exception)
        }
    }

    /**
     * Copy source file from private storage of AdAway to hosts file target using root commands.
     */
    @Throws(HostErrorException::class, CommandException::class)
    private fun copyHostsFile(source: String) {
        val privateDir = context.filesDir.absolutePath
        val privateFile = "$privateDir${File.separator}$source"

        // if the target has a trailing slash, it is not a valid target!
        val target = ANDROID_SYSTEM_ETC_HOSTS
        val targetFile = File(target)

        // Check for space on partition
        val size = File(privateFile).length()
        Timber.i("Size of hosts file: %s.", size)
        if (!hasEnoughSpaceOnPartition(targetFile, size)) {
            throw HostErrorException(NOT_ENOUGH_SPACE)
        }

        // Execute commands
        val writable = isWritable(targetFile)
        try {
            if (!writable) {
                Timber.i("Remounting for RW…")
                if (!ShellUtils.remountPartition(targetFile, READ_WRITE)) {
                    throw CommandException("Failed to remount hosts file partition as read-write.")
                }
            }
            val result = Shell.cmd(
                "dd if=$privateFile of=$target",
                "$COMMAND_CHOWN $target",
                "$COMMAND_CHMOD_644 $target"
            ).exec()
            if (!result.isSuccess) {
                throw CommandException("Failed to copy hosts file: ${mergeAllLines(result.err)}")
            }
        } finally {
            if (!writable) {
                ShellUtils.remountPartition(targetFile, READ_ONLY)
            }
        }
    }

    /**
     * Check if there is enough space on partition where target is located.
     *
     * @param target path where to put the file
     * @param size   size of file to put on partition
     * @return `true` if it will fit on partition of target, `false` if it will not fit.
     */
    private fun hasEnoughSpaceOnPartition(target: File, size: Long): Boolean {
        val freeSpace = target.freeSpace
        return freeSpace == 0L || freeSpace > size
    }

    companion object {
        private const val HOSTS_WRITER_BUFFER_SIZE = 64 * 1024
        private const val HEADER1 = "# This hosts file has been generated by MinatoADB on: "
        private const val HEADER2 = "# Please do not modify it directly, it will be overwritten when MinatoADB is applied again."
        private const val HEADER_SOURCES = "# This file is generated from the following sources:"
    }
}

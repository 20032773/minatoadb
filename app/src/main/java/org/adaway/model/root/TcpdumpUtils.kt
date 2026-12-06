/*
 * Copyright (C) 2011-2012 Dominik Schürmann <dominik@dominikschuermann.de>
 *
 * This file is part of AdAway.
 *
 * AdAway is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * AdAway is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with AdAway.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.adaway.model.root

import android.content.Context
import com.topjohnwu.superuser.Shell
import org.adaway.model.root.ShellUtils.isBundledExecutableRunning
import org.adaway.model.root.ShellUtils.killBundledExecutable
import org.adaway.model.root.ShellUtils.killStaleBundledExecutable
import org.adaway.model.root.ShellUtils.mergeAllLines
import org.adaway.model.root.ShellUtils.runBundledExecutable
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.regex.Pattern
import java.util.stream.Collectors

internal object TcpdumpUtils {
    private const val TCPDUMP_EXECUTABLE = "tcpdump"
    private const val TCPDUMP_LOG = "dns_log.txt"
    private const val TCPDUMP_HOSTNAME_REGEX = "(?:A\\?|AAAA\\?)\\s(\\S+)\\.\\s"
    private val TCPDUMP_HOSTNAME_PATTERN = Pattern.compile(TCPDUMP_HOSTNAME_REGEX)

    /**
     * Checks if tcpdump is running.
     *
     * @return `true` if tcpdump is running.
     */
    fun isTcpdumpRunning(): Boolean = isBundledExecutableRunning(TCPDUMP_EXECUTABLE)

    /**
     * Start tcpdump tool.
     *
     * @param context The application context.
     * @return `true` if starting worked.
     */
    fun startTcpdump(context: Context): Boolean {
        Timber.d("Starting tcpdump...")
        checkSystemTcpdump()

        val file = getLogFile(context)
        try {
            if (!file.exists() && !file.createNewFile()) {
                return false
            }
        } catch (e: IOException) {
            Timber.e(e, "Problem while getting cache directory!")
            return false
        }

        // "-i any": listen on any network interface
        // "-p": disable promiscuous mode (doesn't work anyway)
        // "-n": don't resolve addresses (reverse lookups add their own DNS queries to the log)
        // "-l": Make stdout line buffered. Useful if you want to see the data while capturing it.
        // "-v": verbose
        // "-t": don't print a timestamp
        // "-s 512": capture first 512 bytes of packet to get DNS content
        val parameters = "-i any -p -n -l -v -t -s 512 'udp dst port 53' >> $file 2>&1"

        return runBundledExecutable(context, TCPDUMP_EXECUTABLE, parameters)
    }

    /**
     * Stop tcpdump.
     */
    fun stopTcpdump() {
        killBundledExecutable(TCPDUMP_EXECUTABLE)
    }

    /**
     * Stop tcpdump if started by a previous application version.
     *
     * @param context The application context.
     * @return `true` if a stale tcpdump was stopped, `false` otherwise.
     */
    fun stopStaleTcpdump(context: Context): Boolean =
        killStaleBundledExecutable(context, TCPDUMP_EXECUTABLE)

    /**
     * Check if tcpdump binary is bundled in the system.
     */
    fun checkSystemTcpdump() {
        try {
            val result = Shell.cmd("tcpdump --version").exec()
            val exitCode = result.code
            val output = mergeAllLines(result.out)
            val status = if (exitCode == 0) "present" else "missing ($exitCode)"
            Timber.i("Tcpdump %s\n%s", status, output)
        } catch (exception: Exception) {
            Timber.w(exception, "Failed to check system tcpdump binary.")
        }
    }

    /**
     * Get the tcpdump log file.
     *
     * @param context The application context.
     * @return The tcpdump log file.
     */
    fun getLogFile(context: Context): File = File(context.cacheDir, TCPDUMP_LOG)

    /**
     * Get the tcpdump log content.
     *
     * @param context The application context.
     * @return The tcpdump log file content.
     */
    fun getLogs(context: Context): List<String> {
        val logPath = getLogFile(context).toPath()
        if (!Files.exists(logPath)) {
            return emptyList()
        }
        return try {
            Files.lines(logPath).use { lines ->
                lines
                    .map(::getTcpdumpHostname)
                    .filter { it != null }
                    .map { it!! }
                    .distinct()
                    .collect(Collectors.toList())
            }
        } catch (exception: IOException) {
            Timber.e(exception, "Can not get cache directory.")
            emptyList()
        }
    }

    /**
     * Delete log file of tcpdump.
     *
     * @param context The application context.
     */
    fun clearLogFile(context: Context): Boolean {
        val file = getLogFile(context)
        if (!file.exists()) {
            return true
        }
        return try {
            FileOutputStream(file, false).use {
                // Only truncate the file
            }
            true
        } catch (exception: IOException) {
            Timber.e(exception, "Error while truncating the tcpdump file!")
            false
        }
    }

    /**
     * Gets hostname out of tcpdump log line.
     *
     * @param input One line from dns log.
     * @return A hostname or `null` if no DNS query in the input.
     */
    private fun getTcpdumpHostname(input: String): String? {
        val matcher = TCPDUMP_HOSTNAME_PATTERN.matcher(input)
        return if (matcher.find()) {
            matcher.group(1)
        } else {
            Timber.d("Does not find: %s.", input)
            null
        }
    }
}

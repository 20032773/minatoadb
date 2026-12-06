package org.adaway.model.root

import android.content.Context
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils.escapedString
import timber.log.Timber
import java.io.File

/**
 * This object is a utility to help with shell commands.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
object ShellUtils {
    private const val EXECUTABLE_PREFIX = "lib"
    private const val EXECUTABLE_SUFFIX = "_exec.so"

    @JvmStatic
    fun mergeAllLines(lines: List<String>): String = lines.joinToString("\n")

    @JvmStatic
    fun isBundledExecutableRunning(executable: String): Boolean =
        Shell.cmd("ps -A | grep $EXECUTABLE_PREFIX$executable$EXECUTABLE_SUFFIX").exec().isSuccess

    @JvmStatic
    fun runBundledExecutable(context: Context, executable: String, parameters: String): Boolean {
        val nativeLibraryDir = context.applicationInfo.nativeLibraryDir
        val command = "LD_LIBRARY_PATH=$nativeLibraryDir " +
            "$nativeLibraryDir${File.separator}$EXECUTABLE_PREFIX$executable$EXECUTABLE_SUFFIX " +
            "$parameters &"
        return Shell.cmd(command).exec().isSuccess
    }

    @JvmStatic
    fun killBundledExecutable(executable: String) {
        Shell.cmd("killall $EXECUTABLE_PREFIX$executable$EXECUTABLE_SUFFIX").exec()
    }

    /**
     * Kill the instances of a bundled executable started by a previous application version.
     * After an update, they keep running the binary of the deleted previous application directory.
     *
     * @param context    The application context.
     * @param executable The bundled executable name.
     * @return `true` if a stale instance was killed, `false` otherwise.
     */
    @JvmStatic
    fun killStaleBundledExecutable(context: Context, executable: String): Boolean {
        val name = "$EXECUTABLE_PREFIX$executable$EXECUTABLE_SUFFIX"
        val currentPath = "${context.applicationInfo.nativeLibraryDir}${File.separator}$name"
        // Kill each instance not running the current binary and wait for it to exit (and release its ports)
        val result = Shell.cmd(
            "for pid in $(pidof $name); do " +
                "if [ \"$(readlink /proc/\$pid/exe)\" != ${escapedString(currentPath)} ]; then " +
                "kill \$pid && echo \$pid; " +
                "for i in $(seq 1 30); do [ -d /proc/\$pid ] || break; sleep 0.1; done; " +
                "fi; " +
                "done"
        ).exec()
        val killed = result.out.filter { it.isNotEmpty() }
        if (killed.isEmpty()) {
            return false
        }
        Timber.i("Killed %s started by a previous application version: %s.", name, killed)
        return true
    }

    /**
     * Check if a path is writable.
     *
     * @param file The file to check.
     * @return `true` if the path is writable, `false` otherwise.
     */
    @JvmStatic
    fun isWritable(file: File): Boolean {
        if (file.canWrite()) {
            return true
        }
        return Shell.cmd("test -w ${escapedString(file.absolutePath)}")
            .exec()
            .isSuccess
    }

    @JvmStatic
    fun remountPartition(file: File, type: MountType): Boolean {
        val partition = findPartition(file) ?: return false
        val result = Shell.cmd("mount -o ${type.option},remount $partition").exec()
        val success = result.isSuccess
        if (!success) {
            Timber.w("Failed to remount partition %s as %s: %s.", partition, type.option, mergeAllLines(result.err))
        }
        return success
    }

    private fun findPartition(file: File): String? {
        val result = Shell.cmd("cat /proc/mounts | cut -d ' ' -f2").exec()
        val out = result.out
        var current: File? = file
        while (current != null) {
            val path = current.absolutePath
            if (path in out) {
                return path
            }
            current = current.parentFile
        }
        return null
    }
}

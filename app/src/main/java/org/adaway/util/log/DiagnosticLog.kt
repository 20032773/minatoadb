package org.adaway.util.log

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

object DiagnosticLog {
    private const val DIRECTORY = "diagnostic"
    private const val FILE_NAME = "diagnostic.log"
    private const val OLD_FILE_NAME = "diagnostic.log.1"
    private const val EXPORT_FILE_NAME = "MinatoADB-diagnostic.txt"
    private const val MAX_FILE_SIZE = 512L * 1024L

    private var tree: Tree? = null

    @JvmStatic
    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        if (enabled && tree == null) {
            val newTree = Tree(getDirectory(context))
            tree = newTree
            Timber.plant(newTree)
            Timber.i(
                "Diagnostic log started: %s %s, Android %s (SDK %d), %s %s.",
                context.packageName,
                getVersionName(context),
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT,
                Build.MANUFACTURER,
                Build.MODEL
            )
        } else if (!enabled && tree != null) {
            Timber.uproot(tree!!)
            tree = null
        }
    }

    @JvmStatic
    fun clear(context: Context) {
        val current = tree
        val delete = Runnable {
            val directory = getDirectory(context)
            File(directory, FILE_NAME).delete()
            File(directory, OLD_FILE_NAME).delete()
        }
        if (current != null) {
            current.executor.execute(delete)
        } else {
            delete.run()
        }
    }

    @JvmStatic
    fun getSize(context: Context): Long {
        val directory = getDirectory(context)
        return File(directory, FILE_NAME).length() + File(directory, OLD_FILE_NAME).length()
    }

    @JvmStatic
    @Throws(IOException::class)
    fun createShareIntent(context: Context): Intent? {
        val directory = getDirectory(context)
        val export = File(directory, EXPORT_FILE_NAME)
        var empty = true
        FileOutputStream(export).use { output ->
            val header = "MinatoADB ${getVersionName(context)} - Android ${Build.VERSION.RELEASE} " +
                "(SDK ${Build.VERSION.SDK_INT}) - ${Build.MANUFACTURER} ${Build.MODEL}\n\n"
            output.write(header.toByteArray(StandardCharsets.UTF_8))
            for (name in arrayOf(OLD_FILE_NAME, FILE_NAME)) {
                val file = File(directory, name)
                if (file.isFile && file.length() > 0) {
                    Files.copy(file.toPath(), output)
                    empty = false
                }
            }
        }
        if (empty) return null
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", export)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, EXPORT_FILE_NAME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null)
    }

    private fun getDirectory(context: Context): File =
        File(context.filesDir, DIRECTORY).apply { mkdirs() }

    private fun getVersionName(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (_: Exception) {
        "?"
    }

    private class Tree(directory: File) : Timber.DebugTree() {
        private val file = File(directory, FILE_NAME)
        private val oldFile = File(directory, OLD_FILE_NAME)
        val executor: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "DiagnosticLog") }
        private val dateFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)

        override fun isLoggable(tag: String?, priority: Int): Boolean = priority >= Log.INFO

        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            val time = System.currentTimeMillis()
            val thread = Thread.currentThread().name
            executor.execute { write(time, priority, tag, thread, message, t) }
        }

        private fun write(
            time: Long,
            priority: Int,
            tag: String?,
            thread: String,
            message: String,
            t: Throwable?
        ) {
            val line = StringBuilder()
                .append(dateFormat.format(Date(time)))
                .append(' ').append(level(priority))
                .append('/').append(tag ?: "MinatoADB")
                .append(" [").append(thread).append("]: ")
                .append(message)
            if (t != null && !message.contains(t.javaClass.name)) {
                val trace = StringWriter()
                t.printStackTrace(PrintWriter(trace))
                line.append('\n').append(trace)
            }
            line.append('\n')
            if (file.length() > MAX_FILE_SIZE) {
                oldFile.delete()
                file.renameTo(oldFile)
            }
            try {
                FileOutputStream(file, true).use { it.write(line.toString().toByteArray(StandardCharsets.UTF_8)) }
            } catch (_: IOException) {
                // Avoid recursive logging
            }
        }

        private fun level(priority: Int): Char = when (priority) {
            Log.INFO -> 'I'
            Log.WARN -> 'W'
            Log.ERROR -> 'E'
            Log.ASSERT -> 'A'
            else -> 'D'
        }
    }
}

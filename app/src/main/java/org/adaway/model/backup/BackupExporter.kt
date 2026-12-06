package org.adaway.model.backup

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.annotation.UiThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.adaway.R
import org.adaway.db.AppDatabase
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostsSource
import org.adaway.db.entity.ListType.ALLOWED
import org.adaway.db.entity.ListType.BLOCKED
import org.adaway.db.entity.ListType.REDIRECTED
import org.adaway.model.backup.BackupFormat.ALLOWED_KEY
import org.adaway.model.backup.BackupFormat.BLOCKED_KEY
import org.adaway.model.backup.BackupFormat.REDIRECTED_KEY
import org.adaway.model.backup.BackupFormat.SOURCES_KEY
import org.adaway.model.backup.BackupFormat.hostToJson
import org.adaway.model.backup.BackupFormat.sourceToJson
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.OutputStreamWriter

/**
 * This object is a helper to export user lists and hosts sources to a backup file.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
object BackupExporter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Export all user lists and hosts sources to a backup file on the external storage.
     *
     * @param context The application context.
     */
    @JvmStatic
    fun exportToBackup(context: Context, backupUri: Uri) {
        scope.launch {
            var successful = true
            try {
                exportBackup(context, backupUri)
            } catch (e: IOException) {
                Timber.e(e, "Failed to import backup.")
                successful = false
            }
            val fileName = getFileNameFromUri(backupUri)
            withContext(Dispatchers.Main) { notifyExportEnd(context, successful, fileName) }
        }
    }

    private fun getFileNameFromUri(backupUri: Uri): String {
        val path = backupUri.path
        return if (path == null) "" else File(path).name
    }

    @UiThread
    private fun notifyExportEnd(context: Context, successful: Boolean, backupUri: String) {
        Toast.makeText(
            context,
            context.getString(if (successful) R.string.export_success else R.string.export_failed, backupUri),
            Toast.LENGTH_LONG
        ).show()
    }

    @Throws(IOException::class)
    internal fun exportBackup(context: Context, backupUri: Uri) {
        try {
            val outputStream = context.contentResolver.openOutputStream(backupUri)
                ?: throw IOException("Could not open output stream for $backupUri.")
            BufferedWriter(OutputStreamWriter(outputStream)).use { writer ->
                val backup = makeBackup(context)
                writer.write(backup.toString(4))
            }
        } catch (e: JSONException) {
            throw IOException("Failed to generate backup.", e)
        } catch (e: IOException) {
            throw IOException("Could not write file.", e)
        }
    }

    @Throws(JSONException::class)
    private fun makeBackup(context: Context): JSONObject {
        val database = AppDatabase.getInstance(context)
        val hostsSourceDao = database.hostsSourceDao()
        val hostListItemDao = database.hostsListItemDao()

        val userHosts = hostListItemDao.getUserList()
        val blockedHosts = userHosts.filter { it.type == BLOCKED }
        val allowedHosts = userHosts.filter { it.type == ALLOWED }
        val redirectedHosts = userHosts.filter { it.type == REDIRECTED }

        return JSONObject().apply {
            put(SOURCES_KEY, buildSourcesBackup(hostsSourceDao.getAll()))
            put(BLOCKED_KEY, buildListBackup(blockedHosts))
            put(ALLOWED_KEY, buildListBackup(allowedHosts))
            put(REDIRECTED_KEY, buildListBackup(redirectedHosts))
        }
    }

    @Throws(JSONException::class)
    private fun buildSourcesBackup(sources: List<HostsSource>): JSONArray {
        val sourceArray = JSONArray()
        for (source in sources) {
            sourceArray.put(sourceToJson(source))
        }
        return sourceArray
    }

    @Throws(JSONException::class)
    private fun buildListBackup(hosts: List<HostListItem>): JSONArray {
        val listArray = JSONArray()
        for (host in hosts) {
            listArray.put(hostToJson(host))
        }
        return listArray
    }
}

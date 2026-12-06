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
import org.adaway.db.dao.HostListItemDao
import org.adaway.db.dao.HostsSourceDao
import org.adaway.db.entity.ListType
import org.adaway.db.entity.ListType.ALLOWED
import org.adaway.db.entity.ListType.BLOCKED
import org.adaway.db.entity.ListType.REDIRECTED
import org.adaway.model.backup.BackupFormat.ALLOWED_KEY
import org.adaway.model.backup.BackupFormat.BLOCKED_KEY
import org.adaway.model.backup.BackupFormat.REDIRECTED_KEY
import org.adaway.model.backup.BackupFormat.SOURCES_KEY
import org.adaway.model.backup.BackupFormat.hostFromJson
import org.adaway.model.backup.BackupFormat.sourceFromJson
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber
import java.io.BufferedReader
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStreamReader

/**
 * This object is a helper to import user lists and hosts sources from a backup file.
 * Importing a file source will not restore read access from Storage Access Framework.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
object BackupImporter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Import a backup file.
     *
     * @param context   The application context.
     * @param backupUri The URI of a backup file.
     */
    @UiThread
    @JvmStatic
    fun importFromBackup(context: Context, backupUri: Uri) {
        scope.launch {
            var successful = true
            try {
                importBackup(context, backupUri)
            } catch (e: IOException) {
                Timber.e(e, "Failed to import backup.")
                successful = false
            }
            withContext(Dispatchers.Main) { notifyImportEnd(context, successful) }
        }
    }

    @UiThread
    private fun notifyImportEnd(context: Context, successful: Boolean) {
        Toast.makeText(
            context,
            context.getString(if (successful) R.string.import_success else R.string.import_failed),
            Toast.LENGTH_LONG
        ).show()
    }

    @Throws(IOException::class)
    internal fun importBackup(context: Context, backupUri: Uri) {
        try {
            val inputStream = context.contentResolver.openInputStream(backupUri)
                ?: throw FileNotFoundException("Could not open input stream for $backupUri.")
            BufferedReader(InputStreamReader(inputStream)).use { reader ->
                val contentBuilder = StringBuilder()
                var line = reader.readLine()
                while (line != null) {
                    contentBuilder.append(line)
                    line = reader.readLine()
                }
                val backupObject = JSONObject(contentBuilder.toString())
                importBackup(context, backupObject)
            }
        } catch (exception: JSONException) {
            throw IOException("Failed to parse backup file.", exception)
        } catch (exception: FileNotFoundException) {
            throw IOException("Failed to find backup file.", exception)
        } catch (exception: IOException) {
            throw IOException("Failed to read backup file.", exception)
        }
    }

    @Throws(JSONException::class)
    private fun importBackup(context: Context, backupObject: JSONObject) {
        val database = AppDatabase.getInstance(context)
        val hostsSourceDao = database.hostsSourceDao()
        val hostListItemDao = database.hostsListItemDao()

        importSourceBackup(hostsSourceDao, backupObject.getJSONArray(SOURCES_KEY))
        importListBackup(hostListItemDao, BLOCKED, backupObject.getJSONArray(BLOCKED_KEY))
        importListBackup(hostListItemDao, ALLOWED, backupObject.getJSONArray(ALLOWED_KEY))
        importListBackup(hostListItemDao, REDIRECTED, backupObject.getJSONArray(REDIRECTED_KEY))
    }

    @Throws(JSONException::class)
    private fun importSourceBackup(hostsSourceDao: HostsSourceDao, sources: JSONArray) {
        for (index in 0 until sources.length()) {
            val sourceObject = sources.getJSONObject(index)
            hostsSourceDao.insert(sourceFromJson(sourceObject))
        }
    }

    @Throws(JSONException::class)
    private fun importListBackup(hostListItemDao: HostListItemDao, type: ListType, hosts: JSONArray) {
        for (index in 0 until hosts.length()) {
            val hostObject = hosts.getJSONObject(index)
            val host = hostFromJson(hostObject)
            host.type = type
            val id = hostListItemDao.getHostId(host.host)
            if (id.isPresent) {
                host.id = id.get()
                hostListItemDao.update(host)
            } else {
                hostListItemDao.insert(host)
            }
        }
    }
}

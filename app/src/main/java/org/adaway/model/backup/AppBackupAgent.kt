package org.adaway.model.backup

import android.app.backup.BackupAgentHelper
import android.app.backup.BackupDataInputStream
import android.app.backup.BackupDataOutput
import android.app.backup.FileBackupHelper
import android.app.backup.SharedPreferencesBackupHelper
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import org.adaway.util.Constants.PREFS_NAME
import timber.log.Timber
import java.io.File
import java.io.IOException

/**
 * This class is a [android.app.backup.BackupAgent] to backup and restore application state
 * using Android Backup Service. It is based on key-value pairs backup to prevent killing the
 * application during the backup (leaving the VPN foreground service always running). It backs up
 * and restores the application preferences and the user rules.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class AppBackupAgent : BackupAgentHelper() {
    override fun onCreate() {
        super.onCreate()
        addHelper(PREFS_BACKUP_KEY, SharedPreferencesBackupHelper(this, PREFS_NAME))
        addHelper(RULES_BACKUP_KEY, SourceBackupHelper(this))
    }

    /**
     * This class is a [android.app.backup.BackupHelper] to backup and restore user rules.
     *
     * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
     */
    private class SourceBackupHelper(private val context: Context) :
        FileBackupHelper(context, RULES_FILE_NAME) {

        override fun performBackup(
            oldState: ParcelFileDescriptor?,
            data: BackupDataOutput?,
            newState: ParcelFileDescriptor?
        ) {
            try {
                BackupExporter.exportBackup(context, getRulesFileUri())
                super.performBackup(oldState, data, newState)
            } catch (e: IOException) {
                Timber.w(e, "Failed to export rules to backup.")
            }
        }

        override fun restoreEntity(data: BackupDataInputStream?) {
            super.restoreEntity(data)
            try {
                BackupImporter.importBackup(context, getRulesFileUri())
            } catch (e: IOException) {
                Timber.w(e, "Failed to import rules from backup.")
            }
        }

        private fun getRulesFileUri(): Uri {
            val ruleFile = File(context.filesDir, RULES_FILE_NAME)
            return Uri.fromFile(ruleFile)
        }

        companion object {
            private const val RULES_FILE_NAME = "rules-backup.json"
        }
    }

    companion object {
        private const val PREFS_BACKUP_KEY = "prefs"
        private const val RULES_BACKUP_KEY = "rules"
    }
}

package org.adaway.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.adaway.R
import org.adaway.db.converter.ListTypeConverter
import org.adaway.db.converter.ZonedDateTimeConverter
import org.adaway.db.dao.HostEntryDao
import org.adaway.db.dao.HostListItemDao
import org.adaway.db.dao.HostsSourceDao
import org.adaway.db.entity.HostEntry
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostsSource
import org.adaway.db.entity.HostsSource.Companion.USER_SOURCE_ID
import org.adaway.db.entity.HostsSource.Companion.USER_SOURCE_URL
import org.adaway.util.Constants

@Database(entities = [HostsSource::class, HostListItem::class, HostEntry::class], version = 1)
@TypeConverters(ListTypeConverter::class, ZonedDateTimeConverter::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun hostsSourceDao(): HostsSourceDao
    abstract fun hostsListItemDao(): HostListItemDao
    abstract fun hostEntryDao(): HostEntryDao

    private class BuiltinSource(val label: Int, val url: String)

    companion object {
        private val EXTRA_SOURCES = arrayOf(
            BuiltinSource(
                R.string.hosts_hagezi_normal_source,
                "https://raw.githubusercontent.com/hagezi/dns-blocklists-legacy/main/hosts/multi.txt"
            ),
            BuiltinSource(
                R.string.hosts_hagezi_pro_source,
                "https://raw.githubusercontent.com/hagezi/dns-blocklists-legacy/main/hosts/pro.txt"
            ),
            BuiltinSource(
                R.string.hosts_easyprivacy_source,
                "https://raw.githubusercontent.com/ProgramComputer/Easylist_hosts/main/EasyPrivacy/hosts"
            ),
            BuiltinSource(
                R.string.hosts_easylist_china_source,
                "https://raw.githubusercontent.com/ProgramComputer/Easylist_hosts/main/EasyListChina+EasyList/hosts"
            )
        )
        private const val BUILTIN_SOURCES_VERSION = 1
        private const val BUILTIN_SOURCES_VERSION_KEY = "builtinSourcesVersion"

        @Volatile
        private var instance: AppDatabase? = null

        @JvmStatic
        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(AppDatabase::class.java) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "app.db"
                ).addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        // Seed default sources synchronously inside onCreate so the very first query
                        // (e.g. onboarding initial sync) never races against background seeding.
                        seedInitialSources(context.applicationContext, db)
                    }

                    override fun onOpen(db: SupportSQLiteDatabase) {
                        val appCtx = context.applicationContext
                        CoroutineScope(Dispatchers.IO).launch {
                            addMissingBuiltinSources(appCtx, getInstance(appCtx))
                        }
                    }
                }).build().also { instance = it }
            }
        }

        private fun seedInitialSources(context: Context, db: SupportSQLiteDatabase) {
            fun insertRow(
                id: Int? = null,
                label: String,
                url: String,
                enabled: Boolean = true,
                allowEnabled: Boolean = false,
                redirectEnabled: Boolean = false
            ) {
                val values = ContentValues().apply {
                    if (id != null) put("id", id)
                    put("label", label)
                    put("url", url)
                    put("enabled", if (enabled) 1 else 0)
                    put("allowEnabled", if (allowEnabled) 1 else 0)
                    put("redirectEnabled", if (redirectEnabled) 1 else 0)
                    put("size", 0)
                }
                db.insert("hosts_sources", SQLiteDatabase.CONFLICT_IGNORE, values)
            }

            insertRow(
                id = USER_SOURCE_ID,
                label = context.getString(R.string.hosts_user_source),
                url = USER_SOURCE_URL,
                enabled = true,
                allowEnabled = true,
                redirectEnabled = true
            )
            insertRow(
                label = context.getString(R.string.hosts_adaway_source),
                url = "https://adaway.org/hosts.txt"
            )
            insertRow(
                label = context.getString(R.string.hosts_stevenblack_source),
                url = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
            )
            insertRow(
                label = context.getString(R.string.hosts_peterlowe_source),
                url = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext"
            )
            for (builtinSource in EXTRA_SOURCES) {
                insertRow(
                    label = context.getString(builtinSource.label),
                    url = builtinSource.url,
                    enabled = false
                )
            }
            context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(BUILTIN_SOURCES_VERSION_KEY, BUILTIN_SOURCES_VERSION)
                .apply()
        }

        @JvmStatic
        fun isOptionalBuiltinSource(url: String?): Boolean =
            EXTRA_SOURCES.any { it.url == url }

        private fun addMissingBuiltinSources(context: Context, database: AppDatabase) {
            val preferences = context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE)
            if (preferences.getInt(BUILTIN_SOURCES_VERSION_KEY, 0) >= BUILTIN_SOURCES_VERSION) return
            val hostsSourceDao = database.hostsSourceDao()
            if (hostsSourceDao.getAll().isEmpty()) return
            for (builtinSource in EXTRA_SOURCES) {
                hostsSourceDao.insert(HostsSource().apply {
                    label = context.getString(builtinSource.label)
                    url = builtinSource.url
                    isEnabled = false
                })
            }
            preferences.edit()
                .putInt(BUILTIN_SOURCES_VERSION_KEY, BUILTIN_SOURCES_VERSION)
                .apply()
        }
    }
}

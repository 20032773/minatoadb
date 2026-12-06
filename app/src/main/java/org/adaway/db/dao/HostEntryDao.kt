package org.adaway.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import org.adaway.db.entity.HostEntry
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.ListType

/**
 * DAO for [HostEntry] records.
 */
@Dao
interface HostEntryDao {
    @Query("DELETE FROM `host_entries`")
    fun clear()

    @Query("INSERT INTO `host_entries` SELECT DISTINCT `host`, `type`, `redirection` FROM `hosts_lists` WHERE `type` = 0 AND `enabled` = 1")
    fun importBlocked()

    @Query("SELECT host FROM hosts_lists WHERE type = 1 AND enabled = 1")
    fun getEnabledAllowedHosts(): List<String>

    @Query("DELETE FROM `host_entries` WHERE `host` LIKE :hostPattern")
    fun allowHost(hostPattern: String)

    @Query("SELECT * FROM hosts_lists WHERE type = 2 AND enabled = 1 ORDER BY host ASC, source_id DESC")
    fun getEnabledRedirectedHosts(): List<HostListItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun redirectHost(redirection: HostEntry)

    /**
     * Synchronize the host entries based on the current hosts lists table records atomically.
     */
    @Transaction
    fun sync() {
        clear()
        importBlocked()
        for (rawAllowedHost in getEnabledAllowedHosts()) {
            val allowedHost = rawAllowedHost.replace('*', '%').replace('?', '_')
            allowHost(allowedHost)
        }
        for (redirectedHost in getEnabledRedirectedHosts()) {
            val entry = HostEntry().apply {
                host = redirectedHost.host
                type = ListType.REDIRECTED
                redirection = redirectedHost.redirection
            }
            redirectHost(entry)
        }
    }

    @Query("SELECT * FROM `host_entries` ORDER BY `host`")
    fun getAll(): List<HostEntry>

    @Query("SELECT `type` FROM `host_entries` WHERE `host` == :host LIMIT 1")
    fun getTypeOfHost(host: String): ListType?

    @Query("SELECT IFNULL((SELECT `type` FROM `host_entries` WHERE `host` == :host LIMIT 1), 1)")
    fun getTypeForHost(host: String): ListType

    @Query("SELECT * FROM `host_entries` WHERE `host` == :host LIMIT 1")
    fun getEntry(host: String): HostEntry?

    /**
     * Check whether any subdomain wildcard entry (`*.example.com`) exists.
     */
    @Query("SELECT EXISTS(SELECT 1 FROM `host_entries` WHERE `host` >= '*.' AND `host` < '*/')")
    fun hasWildcardEntries(): Boolean

    /**
     * Check whether a host matches an enabled allowed host, wildcards included.
     */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM `hosts_lists` WHERE `type` = 1 AND `enabled` = 1 " +
            "AND :host LIKE REPLACE(REPLACE(`host`, '*', '%'), '?', '_'))"
    )
    fun isAllowedHost(host: String): Boolean
}

package org.adaway.db.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostRuleMatch
import java.util.Optional

/**
 * DAO for [HostListItem] entities.
 */
@Dao
interface HostListItemDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(vararg item: HostListItem)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(items: List<HostListItem>)

    @Update
    fun update(item: HostListItem)

    @Delete
    fun delete(item: HostListItem)

    @Query("DELETE FROM hosts_lists WHERE source_id = 1 AND host = :host")
    fun deleteUserFromHost(host: String)

    @Query(
        "SELECT * FROM hosts_lists WHERE type = :type AND host LIKE :query " +
            "AND ((:includeSources == 0 AND source_id == 1) || (:includeSources == 1)) " +
            "GROUP BY host ORDER BY host ASC"
    )
    fun loadList(type: Int, includeSources: Boolean, query: String): PagingSource<Int, HostListItem>

    @Query("SELECT * FROM hosts_lists ORDER BY host ASC")
    fun getAll(): List<HostListItem>

    @Query("SELECT * FROM hosts_lists WHERE source_id = 1")
    fun getUserList(): List<HostListItem>

    @Query("SELECT id FROM hosts_lists WHERE host = :host AND source_id = 1 LIMIT 1")
    fun getHostId(host: String): Optional<Int>

    @Query("SELECT COUNT(DISTINCT host) FROM hosts_lists WHERE type = 0 AND enabled = 1")
    fun observeBlockedHostCount(): Flow<Int>

    @Query("SELECT COUNT(DISTINCT host) FROM hosts_lists WHERE type = 1 AND enabled = 1")
    fun observeAllowedHostCount(): Flow<Int>

    @Query("SELECT COUNT(DISTINCT host) FROM hosts_lists WHERE type = 2 AND enabled = 1")
    fun observeRedirectHostCount(): Flow<Int>

    @Query("DELETE FROM hosts_lists WHERE source_id = :sourceId")
    fun clearSourceHosts(sourceId: Int)

    @Query(
        "SELECT hosts_lists.host AS host, hosts_lists.type AS type, hosts_lists.redirection AS redirection, " +
            "hosts_lists.enabled AS enabled, hosts_lists.source_id AS sourceId, hosts_sources.label AS sourceLabel, " +
            "hosts_sources.enabled AS sourceEnabled FROM hosts_lists " +
            "INNER JOIN hosts_sources ON hosts_lists.source_id = hosts_sources.id " +
            "WHERE hosts_lists.host IN (:hosts) ORDER BY hosts_lists.source_id ASC, hosts_lists.host ASC"
    )
    fun findRules(hosts: List<String>): List<HostRuleMatch>
}

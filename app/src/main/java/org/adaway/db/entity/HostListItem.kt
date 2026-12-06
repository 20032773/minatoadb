package org.adaway.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "hosts_lists",
    indices = [
        Index(value = ["host"]),
        Index(value = ["source_id"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = HostsSource::class,
            parentColumns = ["id"],
            childColumns = ["source_id"],
            onUpdate = CASCADE,
            onDelete = CASCADE
        )
    ]
)
class HostListItem {
    @PrimaryKey(autoGenerate = true)
    var id: Int = 0
    var host: String = ""
    var type: ListType = ListType.BLOCKED
    @ColumnInfo(name = "enabled")
    var isEnabled: Boolean = false
    var redirection: String? = null

    @ColumnInfo(name = "source_id")
    var sourceId: Int = 0

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HostListItem) return false
        return id == other.id &&
            isEnabled == other.isEnabled &&
            sourceId == other.sourceId &&
            host == other.host &&
            type == other.type &&
            redirection == other.redirection
    }

    override fun hashCode(): Int {
        var result = id
        result = 31 * result + host.hashCode()
        result = 31 * result + type.hashCode()
        result = 31 * result + if (isEnabled) 1 else 0
        result = 31 * result + (redirection?.hashCode() ?: 0)
        result = 31 * result + sourceId
        return result
    }
}

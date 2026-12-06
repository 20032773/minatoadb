package org.adaway.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "host_entries",
    indices = [Index(value = ["host"], unique = true)]
)
class HostEntry {
    @PrimaryKey
    var host: String = ""
    var type: ListType = ListType.BLOCKED
    var redirection: String? = null
}

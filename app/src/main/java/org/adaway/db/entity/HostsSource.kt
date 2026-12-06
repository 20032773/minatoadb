package org.adaway.db.entity

import android.webkit.URLUtil
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.ZonedDateTime

@Entity(
    tableName = "hosts_sources",
    indices = [Index(value = ["url"], unique = true)]
)
class HostsSource {
    @PrimaryKey(autoGenerate = true)
    var id: Int = 0
    var label: String = ""
    var url: String = ""
    @ColumnInfo(name = "enabled")
    var isEnabled: Boolean = true

    @ColumnInfo(name = "allowEnabled")
    var isAllowEnabled: Boolean = false

    @ColumnInfo(name = "redirectEnabled")
    var isRedirectEnabled: Boolean = false

    @ColumnInfo(name = "last_modified_local")
    var localModificationDate: ZonedDateTime? = null

    @ColumnInfo(name = "last_modified_online")
    var onlineModificationDate: ZonedDateTime? = null

    var entityTag: String? = null
    var size: Int = 0

    val type: SourceType
        get() = when {
            url.startsWith("https://") -> SourceType.URL
            url.startsWith("content://") -> SourceType.FILE
            else -> SourceType.UNSUPPORTED
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HostsSource) return false
        return id == other.id &&
            isEnabled == other.isEnabled &&
            url == other.url &&
            localModificationDate == other.localModificationDate &&
            onlineModificationDate == other.onlineModificationDate
    }

    override fun hashCode(): Int {
        var result = id
        result = 31 * result + url.hashCode()
        result = 31 * result + if (isEnabled) 1 else 0
        result = 31 * result + (localModificationDate?.hashCode() ?: 0)
        result = 31 * result + (onlineModificationDate?.hashCode() ?: 0)
        return result
    }

    companion object {
        const val USER_SOURCE_ID = 1
        const val USER_SOURCE_URL = "content://org.adaway/user/hosts"

        @JvmStatic
        fun isValidUrl(url: String?): Boolean =
            url != null && (("https://" != url && URLUtil.isHttpsUrl(url)) || URLUtil.isContentUrl(url))
    }
}

package org.adaway.db.converter

import androidx.room.TypeConverter
import org.adaway.db.entity.ListType

object ListTypeConverter {
    @JvmStatic
    @TypeConverter
    fun fromValue(value: Int?): ListType? = value?.let { ListType.fromValue(it) }

    @JvmStatic
    @TypeConverter
    fun typeToValue(type: ListType?): Int? = type?.value
}

package org.adaway.db.entity

enum class ListType(val value: Int) {
    BLOCKED(0),
    ALLOWED(1),
    REDIRECTED(2);

    companion object {
        @JvmStatic
        fun fromValue(value: Int): ListType =
            entries.firstOrNull { it.value == value }
                ?: throw IllegalArgumentException("Invalid value for list type: $value")
    }
}

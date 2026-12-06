package org.adaway.ui.log

import org.adaway.db.entity.ListType

data class LogEntry @JvmOverloads constructor(
    val host: String,
    val type: ListType? = null,
    val apps: List<String> = emptyList()
)

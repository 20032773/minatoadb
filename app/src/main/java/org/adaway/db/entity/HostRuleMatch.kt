package org.adaway.db.entity

class HostRuleMatch {
    @JvmField
    var host: String = ""

    @JvmField
    var type: Int = 0

    @JvmField
    var redirection: String? = null

    @JvmField
    var enabled: Boolean = false

    @JvmField
    var sourceId: Int = 0

    @JvmField
    var sourceLabel: String = ""

    @JvmField
    var sourceEnabled: Boolean = false

    fun getType(): ListType = ListType.fromValue(type)
}

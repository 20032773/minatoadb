package org.adaway.model.adblocking

import android.content.Context

/**
 * This class is a stub model when no ad block method is defined.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class UndefinedBlockModel(context: Context) : AdBlockModel(context) {
    override val method: AdBlockMethod
        get() = AdBlockMethod.UNDEFINED

    override fun apply() {
        // Unsupported operation
    }

    override fun revert() {
        // Unsupported operation
    }

    override var isRecordingLogs: Boolean
        get() = false
        set(_) {
            // Unsupported operation
        }

    override val logs: List<String>
        get() = emptyList()

    override fun clearLogs() {
        // Unsupported operation
    }
}

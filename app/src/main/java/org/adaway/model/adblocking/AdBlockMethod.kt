package org.adaway.model.adblocking

/**
 * This enum represents the ad blocking methods.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
enum class AdBlockMethod(private val code: Int) {
    /**
     * Not defined ad block method.
     */
    UNDEFINED(0),

    /**
     * The system hosts file ad block method.
     */
    ROOT(1),

    /**
     * The VPN based ad block method.
     */
    VPN(2);

    fun toCode(): Int = code

    companion object {
        @JvmStatic
        fun fromCode(code: Int): AdBlockMethod =
            entries.find { it.code == code } ?: UNDEFINED
    }
}

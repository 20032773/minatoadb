package org.adaway.model.root

/**
 * This class is an enum to define mount type.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
enum class MountType(
    /**
     * Related command line option.
     */
    val option: String
) {
    /**
     * Mount as read only.
     */
    READ_ONLY("ro"),

    /**
     * Mount as read/write.
     */
    READ_WRITE("rw")
}

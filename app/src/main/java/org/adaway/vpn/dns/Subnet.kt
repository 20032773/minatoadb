package org.adaway.vpn.dns

import java.net.InetAddress
import java.net.UnknownHostException

/**
 * This class represents a sub network.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
internal class Subnet private constructor(
    /**
     * The subnet address.
     */
    val address: InetAddress,
    /**
     * The subnet prefix length.
     */
    val prefixLength: Int
) {
    /**
     * Get an address of the subnet.
     *
     * @param index The host index.
     * @return An address of the subnet.
     */
    fun getAddress(index: Int): InetAddress {
        val bytes = address.address
        bytes[bytes.size - 1] = (index + 1).toByte()
        return try {
            InetAddress.getByAddress(bytes)
        } catch (e: UnknownHostException) {
            throw IllegalStateException("Failed to create address $index in subnet $this", e)
        }
    }

    override fun toString(): String = "$address/$prefixLength"

    companion object {
        /**
         * Parse a subnet string representation.
         *
         * @param subnet The subnet string representation.
         * @return The parsed subnet.
         */
        fun parse(subnet: String): Subnet {
            val parts = subnet.split("/")
            return try {
                Subnet(InetAddress.getByName(parts[0]), parts[1].toInt())
            } catch (e: UnknownHostException) {
                throw IllegalStateException("Failed to parse hardcoded documentation subnet.", e)
            }
        }
    }
}

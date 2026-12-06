package org.adaway.model.update

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
import android.content.pm.Signature
import timber.log.Timber
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException

/**
 * This enum represents the stores to get AdAway updates.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
enum class UpdateStore(
    /**
     * The store name.
     */
    @JvmField val storeName: String,
    /**
     * The store signing certificate digest.
     */
    @JvmField val sign: String
) {
    /**
     * The official store (usually GitHub releases) with AdAway signing key.
     */
    ADAWAY("adaway", "D647FDAC42961502AC78F99919B8E1901747E8DA78FE13E1EABA688FECC4C99E"),

    /**
     * The F-Droid store with F-Droid signing key.
     */
    F_DROID("fdroid", "42203F1AC857426D1496E971DB96FBE1F88C25C9E1F895A5C98D703891292277"),

    /**
     * An unknown store.
     */
    UNKNOWN("unknown", "");

    /**
     * Get the store name.
     *
     * @return The store name.
     */
    fun getName(): String = storeName

    companion object {
        /**
         * Get the store of the running application.
         *
         * @param context The application context.
         * @return The application store, [UNKNOWN] if store can't be defined.
         */
        @SuppressLint("PackageManagerGetSignatures")
        @JvmStatic
        fun getApkStore(context: Context): UpdateStore {
            val packageManager = context.packageManager
            val packageName = context.packageName
            val signatures = try {
                packageManager.getPackageInfo(packageName, GET_SIGNING_CERTIFICATES)
                    .signingInfo
                    ?.signingCertificateHistory
            } catch (e: PackageManager.NameNotFoundException) {
                Timber.w(e, "Failed to get application package info.")
                return UNKNOWN
            } ?: return UNKNOWN
            return getFromSigns(signatures)
        }

        private fun getFromSigns(signatures: Array<Signature>): UpdateStore {
            try {
                val md = MessageDigest.getInstance("SHA-256")
                for (signature in signatures) {
                    md.update(signature.toByteArray())
                    val sign = bytesToHex(md.digest())
                    for (store in entries) {
                        if (store.sign == sign) {
                            return store
                        }
                    }
                }
            } catch (e: NoSuchAlgorithmException) {
                Timber.w(e, "SHA-256 algorithm is not supported.")
            }
            return UNKNOWN
        }

        private fun bytesToHex(bytes: ByteArray): String {
            val hexArray = charArrayOf(
                '0', '1', '2', '3', '4', '5', '6', '7',
                '8', '9', 'A', 'B', 'C', 'D', 'E', 'F'
            )
            val hexChars = CharArray(bytes.size * 2)
            for (j in bytes.indices) {
                val v = bytes[j].toInt() and 0xFF
                hexChars[j * 2] = hexArray[v ushr 4]
                hexChars[j * 2 + 1] = hexArray[v and 0x0F]
            }
            return String(hexChars)
        }
    }
}

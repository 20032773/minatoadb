package org.adaway.util

object Constants {
    const val PREFS_NAME = "preferences"

    const val LOCALHOST_IPV4 = "127.0.0.1"
    const val LOCALHOST_IPV6 = "::1"
    const val BOGUS_IPV4 = "0.0.0.0"
    const val LOCALHOST_HOSTNAME = "localhost"

    const val HOSTS_FILENAME = "hosts"
    const val DEFAULT_HOSTS_FILENAME = "default_hosts"

    @JvmField
    val LINE_SEPARATOR: String = System.getProperty("line.separator") ?: "\n"

    const val COMMAND_CHOWN = "chown 0:0"
    const val COMMAND_CHMOD_644 = "chmod 644"

    const val ANDROID_SYSTEM_ETC_HOSTS = "/system/etc/$HOSTS_FILENAME"
}

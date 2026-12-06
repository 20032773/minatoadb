package org.adaway.model.backup

import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostsSource
import org.adaway.db.entity.HostsSource.Companion.USER_SOURCE_ID
import org.json.JSONException
import org.json.JSONObject

/**
 * This object defines user lists and hosts sources file format.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
internal object BackupFormat {
    /*
     * Source backup format.
     */
    const val SOURCES_KEY = "sources"
    const val SOURCE_LABEL_ATTRIBUTE = "label"
    const val SOURCE_URL_ATTRIBUTE = "url"
    const val SOURCE_ENABLED_ATTRIBUTE = "enabled"
    const val SOURCE_ALLOW_ATTRIBUTE = "allow"
    const val SOURCE_REDIRECT_ATTRIBUTE = "redirect"

    /*
     * User source backup format.
     */
    const val BLOCKED_KEY = "blocked"
    const val ALLOWED_KEY = "allowed"
    const val REDIRECTED_KEY = "redirected"
    const val ENABLED_ATTRIBUTE = "enabled"
    const val HOST_ATTRIBUTE = "host"
    const val REDIRECT_ATTRIBUTE = "redirect"

    @Throws(JSONException::class)
    fun sourceToJson(source: HostsSource): JSONObject = JSONObject().apply {
        put(SOURCE_LABEL_ATTRIBUTE, source.label)
        put(SOURCE_URL_ATTRIBUTE, source.url)
        put(SOURCE_ENABLED_ATTRIBUTE, source.isEnabled)
        put(SOURCE_ALLOW_ATTRIBUTE, source.isAllowEnabled)
        put(SOURCE_REDIRECT_ATTRIBUTE, source.isRedirectEnabled)
    }

    @Throws(JSONException::class)
    fun sourceFromJson(sourceObject: JSONObject): HostsSource {
        val url = sourceObject.getString(SOURCE_URL_ATTRIBUTE)
        if (!HostsSource.isValidUrl(url)) {
            throw JSONException("Invalid source URL: $url")
        }
        return HostsSource().apply {
            label = sourceObject.getString(SOURCE_LABEL_ATTRIBUTE)
            this.url = url
            isEnabled = sourceObject.getBoolean(SOURCE_ENABLED_ATTRIBUTE)
            isAllowEnabled = sourceObject.getBoolean(SOURCE_ALLOW_ATTRIBUTE)
            isRedirectEnabled = sourceObject.getBoolean(SOURCE_REDIRECT_ATTRIBUTE)
        }
    }

    @Throws(JSONException::class)
    fun hostToJson(host: HostListItem): JSONObject = JSONObject().apply {
        put(HOST_ATTRIBUTE, host.host)
        val redirection = host.redirection
        if (!redirection.isNullOrEmpty()) {
            put(REDIRECT_ATTRIBUTE, redirection)
        }
        put(ENABLED_ATTRIBUTE, host.isEnabled)
    }

    @Throws(JSONException::class)
    fun hostFromJson(hostObject: JSONObject): HostListItem = HostListItem().apply {
        host = hostObject.getString(HOST_ATTRIBUTE)
        if (hostObject.has(REDIRECT_ATTRIBUTE)) {
            redirection = hostObject.getString(REDIRECT_ATTRIBUTE)
        }
        isEnabled = hostObject.getBoolean(ENABLED_ATTRIBUTE)
        sourceId = USER_SOURCE_ID
    }
}

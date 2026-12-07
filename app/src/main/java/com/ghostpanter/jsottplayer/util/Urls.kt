package com.ghostpanter.jsottplayer.util

import android.net.Uri

object Urls {
    /** Neutral placeholders shown in the UI instead of the user's real server address. */
    const val PLACEHOLDER_BASE = "http://example.com/jsott"
    const val PLACEHOLDER_M3U = "http://example.com/jsott/api/m3u"
    const val PLACEHOLDER_EPG = "http://example.com/jsott/api/epg"
    const val PLACEHOLDER_HOST = "example.com"

    private val URL_TOKEN = Regex("(?i)\\b(?:https?|rtmp|rtsp|udp|rtp)://[^\\s]+")
    private val IP_TOKEN = Regex("\\b\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d+)?\\b")
    private val HOST_TOKEN = Regex("(?i)\\b(?:[a-z0-9-]+\\.)+(?:com|net|org|top|cn|io|me|tv|xyz|cc|info|site|online|club|vip|link|app|dev|local|lan)(?::\\d+)?\\b")

    /**
     * Replace any URL, IP address or host name in [text] with a neutral placeholder,
     * so error, toast and label text never echoes the real address.
     */
    fun maskText(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        var out = URL_TOKEN.replace(text, PLACEHOLDER_BASE)
        out = IP_TOKEN.replace(out, PLACEHOLDER_HOST)
        out = HOST_TOKEN.replace(out) { m -> if (m.value.equals(PLACEHOLDER_HOST, true)) m.value else PLACEHOLDER_HOST }
        return out
    }

    /** Placeholder shown for a playlist's address: never the stored real value. */
    fun displayAddress(baseUrl: String?, m3uUrl: String?, epgUrl: String?): String = when {
        !baseUrl.isNullOrBlank() -> PLACEHOLDER_BASE
        !m3uUrl.isNullOrBlank() -> PLACEHOLDER_M3U
        !epgUrl.isNullOrBlank() -> PLACEHOLDER_EPG
        else -> ""
    }
    fun trimSlash(url: String): String = url.trim().trimEnd('/')

    fun isBlank(url: String?): Boolean = url.isNullOrBlank()

    fun join(base: String, path: String): String {
        val b = trimSlash(base)
        val p = if (path.startsWith("/")) path else "/$path"
        return b + p
    }

    fun withApiKey(url: String, apiKey: String?): String {
        if (apiKey.isNullOrBlank()) return url
        val uri = Uri.parse(url)
        if (uri.getQueryParameter("api_key") != null) return url
        val sep = if (url.contains("?")) "&" else "?"
        return url + sep + "api_key=" + Uri.encode(apiKey)
    }

    fun resolveM3u(baseUrl: String?, m3uUrl: String?, apiKey: String?): String? {
        val custom = m3uUrl?.trim().orEmpty()
        if (custom.isNotEmpty()) return withApiKey(custom, apiKey)
        val base = baseUrl?.trim().orEmpty()
        if (base.isEmpty()) return null
        return withApiKey(join(base, "/api/m3u"), apiKey)
    }

    fun resolveEpg(baseUrl: String?, epgUrl: String?, apiKey: String?): String? {
        val custom = epgUrl?.trim().orEmpty()
        if (custom.isNotEmpty()) return withApiKey(custom, apiKey)
        val base = baseUrl?.trim().orEmpty()
        if (base.isEmpty()) return null
        return withApiKey(join(base, "/api/epg"), apiKey)
    }

    fun looksLikeHttp(url: String): Boolean {
        val u = url.trim().lowercase()
        return u.startsWith("http://") || u.startsWith("https://")
    }
}

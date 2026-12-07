package com.ghostpanter.jsottplayer.data

data class Playlist(
    val id: String,
    val name: String,
    val baseUrl: String = "",
    val m3uUrl: String = "",
    val epgUrl: String = "",
    val apiKey: String = "",
    /** Display name of an imported local M3U (private copy). Non-blank = local playlist. */
    val localM3u: String = "",
    /** Display name of an imported local XMLTV file (private copy), may be attached to any playlist. */
    val localEpg: String = ""
) {
    val isLocal: Boolean get() = localM3u.isNotBlank()
}

data class Channel(
    val key: String,
    val tvgId: String,
    val tvgName: String,
    val name: String,
    val group: String,
    val logoUrl: String,
    val playUrl: String
)

data class Programme(
    val channelId: String,
    val startMs: Long,
    val stopMs: Long,
    val title: String,
    val description: String
)

data class NowNext(
    val now: Programme?,
    val next: Programme?
)

data class RefreshResult(
    val channels: Int,
    val programmes: Int,
    val epgError: String? = null
)

enum class DecoderMode {
    AUTO, HARDWARE, SOFTWARE
}

package com.ghostpanter.jsottplayer.data

object M3uParser {
    private val ATTR = Regex("""([A-Za-z0-9-]+)=("([^"]*)"|'([^']*)'|(\S+))""")

    data class Result(
        val epgUrl: String?,
        val channels: List<Channel>
    )

    fun parse(text: String): Result {
        val lines = text.removePrefix("\uFEFF").split('\n')
        var headerEpg: String? = null
        val channels = mutableListOf<Channel>()
        var pending: Pending? = null
        var index = 0
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTM3U", ignoreCase = true)) {
                headerEpg = attr(line, "x-tvg-url") ?: attr(line, "url-tvg")
                continue
            }
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                pending = parseExtInf(line, index)
                index++
                continue
            }
            if (line.startsWith("#")) continue
            var info = pending
            pending = null
            if (info == null) {
                // Plain URL list without #EXTINF: accept it as an unnamed channel.
                if (!line.contains("://")) continue
                index++
                info = Pending("", "", "", "", "频道 $index")
            }
            val playUrl = line.trim()
            if (playUrl.isEmpty()) continue
            val tvgId = info.tvgId
            val keyBase = if (tvgId.isNotBlank()) tvgId else info.name + "|" + playUrl
            channels.add(
                Channel(
                    key = keyBase,
                    tvgId = tvgId,
                    tvgName = info.tvgName,
                    name = info.name,
                    group = info.group.ifBlank { "其他" },
                    logoUrl = info.logo,
                    playUrl = playUrl
                )
            )
        }
        return Result(headerEpg, channels)
    }

    private data class Pending(
        val tvgId: String,
        val tvgName: String,
        val logo: String,
        val group: String,
        val name: String
    )

    private fun parseExtInf(line: String, index: Int): Pending {
        val comma = line.lastIndexOf(',')
        val name = if (comma >= 0) line.substring(comma + 1).trim() else "频道 ${index + 1}"
        val head = if (comma >= 0) line.substring(0, comma) else line
        val tvgId = attr(head, "tvg-id").orEmpty()
        val tvgName = attr(head, "tvg-name").orEmpty()
        return Pending(
            tvgId = tvgId,
            tvgName = tvgName,
            logo = attr(head, "tvg-logo").orEmpty(),
            group = attr(head, "group-title").orEmpty(),
            name = name.ifBlank { tvgName.ifBlank { tvgId.ifBlank { "频道 ${index + 1}" } } }
        )
    }

    private fun attr(line: String, key: String): String? {
        val match = ATTR.findAll(line).firstOrNull { it.groupValues[1].equals(key, ignoreCase = true) }
            ?: return null
        return match.groupValues[3].ifEmpty { match.groupValues[4].ifEmpty { match.groupValues[5] } }
    }
}

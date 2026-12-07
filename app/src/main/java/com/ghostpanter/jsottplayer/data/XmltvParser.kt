package com.ghostpanter.jsottplayer.data

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object XmltvParser {
    data class Result(val programmes: Int)

    fun parse(input: InputStream, onProgramme: (Programme) -> Unit): Result {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        var event = parser.eventType
        var count = 0
        var inProgramme = false
        var inTitle = false
        var inDesc = false
        var channel = ""
        var startMs = 0L
        var stopMs = 0L
        val title = StringBuilder()
        val desc = StringBuilder()
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "programme" -> {
                            inProgramme = true
                            channel = parser.getAttributeValue(null, "channel") ?: ""
                            startMs = parseTime(parser.getAttributeValue(null, "start"))
                            stopMs = parseTime(parser.getAttributeValue(null, "stop"))
                            title.setLength(0)
                            desc.setLength(0)
                        }
                        "title" -> if (inProgramme && title.isEmpty()) inTitle = true
                        "desc" -> if (inProgramme && desc.isEmpty()) inDesc = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inTitle) title.append(parser.text)
                    if (inDesc) desc.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "title" -> inTitle = false
                        "desc" -> inDesc = false
                        "programme" -> {
                            if (inProgramme && channel.isNotBlank() && startMs > 0L && stopMs > startMs) {
                                onProgramme(
                                    Programme(
                                        channelId = channel,
                                        startMs = startMs,
                                        stopMs = stopMs,
                                        title = title.toString().trim(),
                                        description = desc.toString().trim()
                                    )
                                )
                                count++
                            }
                            inProgramme = false
                        }
                    }
                }
            }
            event = parser.next()
        }
        return Result(count)
    }

    fun parseTime(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val text = raw.trim()
        return try {
            if (text.length >= 14) {
                val core = text.substring(0, 14)
                val tz = if (text.length >= 18) {
                    val rest = text.substring(14).trim()
                    if (rest.startsWith("+") || rest.startsWith("-")) rest.replace(" ", "") else ""
                } else ""
                val pattern = if (tz.isNotEmpty()) "yyyyMMddHHmmssZ" else "yyyyMMddHHmmss"
                val fmt = SimpleDateFormat(pattern, Locale.US)
                if (tz.isEmpty()) fmt.timeZone = TimeZone.getTimeZone("GMT+08:00")
                val value = if (tz.isNotEmpty()) core + tz else core
                fmt.parse(value)?.time ?: 0L
            } else 0L
        } catch (_: Exception) {
            0L
        }
    }
}

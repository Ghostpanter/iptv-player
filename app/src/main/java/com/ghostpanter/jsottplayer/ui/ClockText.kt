package com.ghostpanter.jsottplayer.ui

import android.os.Handler
import android.os.Looper
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Formats for the top-bar clock: large HH:mm plus a "12月1日 周二" line. */
object ClockText {
    private val WEEK = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    fun time(ms: Long): String = timeFormat.format(Date(ms))

    fun date(ms: Long): String {
        val c = Calendar.getInstance()
        c.timeInMillis = ms
        return "${c.get(Calendar.MONTH) + 1}月${c.get(Calendar.DAY_OF_MONTH)}日 ${WEEK[c.get(Calendar.DAY_OF_WEEK) - 1]}"
    }

    /** Short day label for the time axis, e.g. "今天" or "12月2日". */
    fun dayLabel(ms: Long): String {
        val c = Calendar.getInstance()
        val today = c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
        c.timeInMillis = ms
        val day = c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
        return when (day - today) {
            0 -> "今天"
            1 -> "明天"
            -1 -> "昨天"
            else -> "${c.get(Calendar.MONTH) + 1}月${c.get(Calendar.DAY_OF_MONTH)}日"
        }
    }
}

/** Keeps a time/date TextView pair current, ticking at each minute boundary. */
class ClockBinder(private val timeView: TextView, private val dateView: TextView?) {
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            if (running) {
                val now = System.currentTimeMillis()
                handler.postDelayed(this, 60_000L - (now % 60_000L) + 50L)
            }
        }
    }

    fun refresh() {
        val now = System.currentTimeMillis()
        timeView.text = ClockText.time(now)
        dateView?.text = ClockText.date(now)
    }

    fun start() {
        if (running) return
        running = true
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tick)
    }
}

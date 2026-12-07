package com.ghostpanter.jsottplayer.player

import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.Timeline
import kotlin.math.max
import kotlin.math.min

data class TimeshiftRange(
    val startMs: Long,
    val liveEdgeMs: Long,
    val positionMs: Long,
    val atLiveEdge: Boolean,
    val seekable: Boolean,
    val wallClockStartMs: Long
) {
    val spanMs: Long get() = (liveEdgeMs - startMs).coerceAtLeast(1L)

    fun progressOf(position: Long): Int =
        (((position - startMs).coerceIn(0L, spanMs) * 1000L) / spanMs).toInt()

    fun positionOf(progress: Int): Long =
        startMs + (spanMs * progress.coerceIn(0, 1000)) / 1000L
}

object Timeshift {
    fun range(player: ExoPlayer, estimatedLiveEdgeMs: Long? = null): TimeshiftRange? {
        if (player.playbackState == Player.STATE_IDLE) return null
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return null
        val index = player.currentWindowIndex
        if (index < 0 || index >= timeline.windowCount) return null
        val window = Timeline.Window()
        timeline.getWindow(index, window)
        val position = player.currentPosition.coerceAtLeast(0L)
        val offset = player.currentLiveOffset
        var liveEdge = when {
            estimatedLiveEdgeMs != null && estimatedLiveEdgeMs > position -> estimatedLiveEdgeMs
            offset != C.TIME_UNSET && offset >= 0L -> position + offset
            window.defaultPositionUs != C.TIME_UNSET -> window.defaultPositionUs / 1000L
            player.duration != C.TIME_UNSET && player.duration > 0L -> player.duration
            player.bufferedPosition > position -> player.bufferedPosition
            else -> position
        }
        liveEdge = max(liveEdge, position)
        var start = (liveEdge - PlayerEngine.BACK_BUFFER_MS).coerceAtLeast(0L)
        if (window.durationUs != C.TIME_UNSET && window.durationUs > 0L) {
            val windowStart = (liveEdge - window.durationUs / 1000L).coerceAtLeast(0L)
            start = max(start, windowStart)
        }
        start = min(start, position)
        val atLive = (liveEdge - position) <= PlayerEngine.LIVE_EDGE_TOLERANCE_MS
        val seekable = window.isSeekable || liveEdge - start > 1_000L
        return TimeshiftRange(
            startMs = start,
            liveEdgeMs = liveEdge,
            positionMs = position,
            atLiveEdge = atLive,
            seekable = seekable,
            wallClockStartMs = window.windowStartTimeMs
        )
    }
}

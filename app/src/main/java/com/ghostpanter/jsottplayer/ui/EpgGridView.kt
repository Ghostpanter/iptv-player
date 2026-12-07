package com.ghostpanter.jsottplayer.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.LruCache
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.OverScroller
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import com.ghostpanter.jsottplayer.R
import com.ghostpanter.jsottplayer.data.Channel
import com.ghostpanter.jsottplayer.data.Programme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * TV-guide grid. Programme cells stay compact until the selection box
 * settles; after [DETAIL_DELAY_MS] an inline detail strip expands on the
 * focused row only. Moving focus again hides the strip and restarts the delay.
 */
class EpgGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : View(context, attrs, defStyle) {

    interface Listener {
        fun onWindowNeeded(fromMs: Long, toMs: Long)
        fun onPlayRequested(channel: Channel, programme: Programme?)
        fun isFavorite(channel: Channel): Boolean = false
        fun logoFile(channel: Channel): File? = null
    }

    var listener: Listener? = null

    /** When true, paints a translucent grid so live video can show through. */
    /** Uniform black backing (percent) behind the overlay body; set from Settings (t112). */
    var backingPercent: Int = 5
        set(value) {
            field = value.coerceIn(0, 90)
            if (overlayMode) bgPaint.color = backingColor()
            invalidate()
        }

    private fun backingColor(): Int = ((backingPercent * 255 + 50) / 100) shl 24

    var overlayMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                applyPalette()
                invalidate()
            }
        }

    /** Extra left inset in the time-header so a back button can sit over the date. */
    var headerLeftInset: Int = 0
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val channels = mutableListOf<Channel>()
    private val programmes = HashMap<String, List<Programme>>()
    private var rangeStart = 0L
    private var rangeEnd = 0L

    private var scrollXpx = 0
    private var scrollYpx = 0
    private var focusIndex = 0
    private var focusStart = 0L

    private var detailShown = false
    private var infoIndex = -1
    private var infoStart = 0L
    private var pendingDetailKey: String? = null

    private val scroller = OverScroller(context)
    private val detector: GestureDetector
    private val hourFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val clockFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val bigClockPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val guideTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    /** Title drawn at the left of the top bar. */
    var guideTitle: String = ""
    private val rangeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cellBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint()
    private val hourLinePaint = Paint()
    private val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val nowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val focusFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val channelBg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val channelFocusBg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val durationLinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val logoPlaceholder = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val numberPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val detailTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val clockPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val tmpRect = RectF()
    private val tmpRect2 = RectF()
    private val bitmapSrc = Rect()
    private val scratchPath = Path()
    private val scratchPath2 = Path()

    private val headerH: Int
    private val topBarH: Int
    private val axisH: Int
    private val channelW: Int
    private val rowH: Int
    private val logoSize: Int
    private val logoLarge: Int
    private val pxPerMin: Float
    private val density: Float

    private val colorApp: Int
    private val colorSurface: Int
    private val colorGroup: Int
    private val colorBlockSolid: Int
    private val colorPastSolid: Int
    private val colorNowSolid: Int
    private val colorFocus: Int
    private val colorNowLine: Int
    private val colorText: Int
    private val colorMuted: Int
    private val colorDivider: Int
    private val colorAccentWarm: Int
    private val colorOverlayFill: Int
    private val colorOverlayColumn: Int
    private val colorOverlayHeader: Int
    private val colorDetailPanel: Int
    private val colorBlockTrans: Int
    private val colorNowTrans: Int
    private val colorPastTrans: Int
    private val colorCellBorder: Int
    private val colorGridLine: Int
    private val colorTextShadow: Int
    private val colorMenuFocus: Int

    private var colorBlock = 0
    private var colorPast = 0
    private var colorNow = 0

    private val handler = Handler(Looper.getMainLooper())
    private val logoExecutor = Executors.newFixedThreadPool(2)
    private val logoCache = LruCache<String, Bitmap>(48)
    private val logoLoading = HashSet<String>()
    private val missingLogos = HashSet<String>()
    private val starFilled = AppCompatResources.getDrawable(context, R.drawable.ic_star)
    private val starOutline = AppCompatResources.getDrawable(context, R.drawable.ic_star_outline)

    private val showDetailRunnable = Runnable {
        if (pendingDetailKey != null && pendingDetailKey == focusKey()) {
            detailShown = true
            infoIndex = focusIndex
            infoStart = focusStart
            invalidate()
        }
    }

    private val clockTick = object : Runnable {
        override fun run() {
            invalidate()
            handler.postDelayed(this, 15_000)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        density = resources.displayMetrics.density
        topBarH = resources.getDimensionPixelSize(R.dimen.epg_top_bar)
        axisH = resources.getDimensionPixelSize(R.dimen.epg_time_header)
        headerH = topBarH + axisH
        channelW = resources.getDimensionPixelSize(R.dimen.epg_channel_col)
        rowH = resources.getDimensionPixelSize(R.dimen.epg_row_height)
        logoSize = resources.getDimensionPixelSize(R.dimen.epg_logo)
        logoLarge = resources.getDimensionPixelSize(R.dimen.epg_logo_large)
        pxPerMin = 2.6f * density

        colorApp = ContextCompat.getColor(context, R.color.bg_app)
        colorSurface = ContextCompat.getColor(context, R.color.bg_surface)
        colorGroup = ContextCompat.getColor(context, R.color.bg_group)
        colorBlockSolid = ContextCompat.getColor(context, R.color.epg_block)
        colorPastSolid = ContextCompat.getColor(context, R.color.epg_block_past)
        colorNowSolid = ContextCompat.getColor(context, R.color.epg_block_now)
        colorFocus = ContextCompat.getColor(context, R.color.accent)
        colorNowLine = ContextCompat.getColor(context, R.color.now_line)
        colorText = ContextCompat.getColor(context, R.color.text_primary)
        colorMuted = ContextCompat.getColor(context, R.color.text_secondary)
        colorDivider = ContextCompat.getColor(context, R.color.divider)
        colorAccentWarm = ContextCompat.getColor(context, R.color.accent_warm)
        colorOverlayFill = ContextCompat.getColor(context, R.color.epg_overlay_fill)
        colorOverlayColumn = ContextCompat.getColor(context, R.color.epg_overlay_column)
        colorOverlayHeader = ContextCompat.getColor(context, R.color.epg_overlay_header)
        colorDetailPanel = ContextCompat.getColor(context, R.color.epg_detail_panel)
        colorBlockTrans = ContextCompat.getColor(context, R.color.epg_block_translucent)
        colorNowTrans = ContextCompat.getColor(context, R.color.epg_block_now_translucent)
        colorPastTrans = ContextCompat.getColor(context, R.color.epg_block_past_translucent)
        colorCellBorder = ContextCompat.getColor(context, R.color.epg_cell_border)
        colorGridLine = ContextCompat.getColor(context, R.color.epg_grid_line)
        colorTextShadow = ContextCompat.getColor(context, R.color.text_shadow)
        colorMenuFocus = ContextCompat.getColor(context, R.color.menu_focus_fill)

        gridPaint.strokeWidth = 1f
        hourLinePaint.strokeWidth = 1f
        nowPaint.strokeWidth = 2f * density
        focusPaint.style = Paint.Style.STROKE
        focusPaint.strokeWidth = 2.5f * density
        focusPaint.color = colorFocus
        focusFillPaint.color = colorFocus
        focusFillPaint.alpha = 28
        titlePaint.color = colorText
        titlePaint.textSize = 13f * density
        titlePaint.typeface = Typeface.DEFAULT_BOLD
        captionPaint.color = colorMuted
        captionPaint.textSize = 11f * density
        timePaint.color = colorMuted
        timePaint.textSize = 12f * density
        numberPaint.color = colorMuted
        numberPaint.textSize = 11f * density
        numberPaint.typeface = Typeface.DEFAULT_BOLD
        detailTitlePaint.color = colorText
        detailTitlePaint.textSize = 18f * density
        detailTitlePaint.typeface = Typeface.DEFAULT_BOLD
        clockPaint.color = colorMuted
        clockPaint.textSize = 12f * density
        bigClockPaint.color = colorText
        bigClockPaint.textSize = 26f * density
        bigClockPaint.typeface = Typeface.DEFAULT_BOLD
        guideTitlePaint.color = colorText
        guideTitlePaint.textSize = 17f * density
        guideTitlePaint.typeface = Typeface.DEFAULT_BOLD
        durationLinePaint.color = colorMuted
        durationLinePaint.strokeWidth = 2f * density
        durationLinePaint.strokeCap = Paint.Cap.ROUND
        logoPlaceholder.color = colorSurface
        applyPalette()

        detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                if (!scroller.isFinished) scroller.forceFinished(true)
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                setScroll((scrollXpx + distanceX).toInt(), (scrollYpx + distanceY).toInt())
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                scroller.fling(
                    scrollXpx, scrollYpx,
                    (-velocityX).toInt(), (-velocityY).toInt(),
                    0, maxScrollX(), 0, maxScrollY()
                )
                postInvalidateOnAnimationCompat()
                return true
            }

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                handleTap(e.x, e.y)
                return true
            }
        })
    }

    private fun applyPalette() {
        val shadowTargets = arrayOf(titlePaint, captionPaint, timePaint, numberPaint, detailTitlePaint, clockPaint, bigClockPaint, guideTitlePaint)
        if (overlayMode) {
            // t106: the body is see-through; only text, thin borders, focus and now-line carry contrast.
            bgPaint.color = backingColor()
            headerPaint.color = colorOverlayHeader
            headerPaint.shader = android.graphics.LinearGradient(
                0f, 0f, 0f, headerH.toFloat(),
                0x33000000, 0x00000000, android.graphics.Shader.TileMode.CLAMP
            )
            channelBg.color = colorOverlayColumn
            colorBlock = colorBlockTrans
            colorPast = colorPastTrans
            colorNow = colorNowTrans
            gridPaint.color = colorGridLine
            hourLinePaint.color = colorGridLine
            channelFocusBg.color = colorMenuFocus
            logoPlaceholder.color = 0x33FFFFFF
            focusFillPaint.color = colorFocus
            focusFillPaint.alpha = 70
            focusPaint.strokeWidth = 3f * density
            cellBorderPaint.style = Paint.Style.STROKE
            cellBorderPaint.strokeWidth = 1f * density
            cellBorderPaint.color = colorCellBorder
            for (tp in shadowTargets) tp.setShadowLayer(4f * density, 0f, 1f * density, colorTextShadow)
        } else {
            bgPaint.color = colorApp
            headerPaint.shader = null
            headerPaint.color = colorSurface
            channelBg.color = colorGroup
            colorBlock = colorBlockSolid
            colorPast = colorPastSolid
            colorNow = colorNowSolid
            gridPaint.color = colorDivider
            hourLinePaint.color = colorDivider
            channelFocusBg.color = colorNowSolid
            logoPlaceholder.color = colorSurface
            focusFillPaint.color = colorFocus
            focusFillPaint.alpha = 28
            focusPaint.strokeWidth = 2.5f * density
            cellBorderPaint.color = 0
            for (tp in shadowTargets) tp.clearShadowLayer()
        }
        nowPaint.color = colorNowLine
        nowPaint.strokeWidth = (if (overlayMode) 2.5f else 2f) * density
        detailPaint.color = colorDetailPanel
    }

    fun setData(list: List<Channel>, start: Long, end: Long, initialKey: String?) {
        channels.clear()
        channels.addAll(list)
        rangeStart = start
        rangeEnd = max(end, start + 60L * 60L * 1000L)
        if (initialKey != null) {
            val idx = channels.indexOfFirst { it.key == initialKey }
            if (idx >= 0) focusIndex = idx
        } else if (focusIndex >= channels.size) {
            focusIndex = 0
        }
        val now = System.currentTimeMillis()
        focusStart = now
        val nowX = timeToX(now) - (width - channelW) / 4
        setScroll(nowX, rowTop(focusIndex) - rowH * 2)
        requestWindow()
        scheduleDetails()
        invalidate()
    }

    fun setProgrammes(map: Map<String, List<Programme>>) {
        programmes.clear()
        programmes.putAll(map)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.removeCallbacks(clockTick)
        handler.post(clockTick)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(clockTick)
        handler.removeCallbacks(showDetailRunnable)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        setScroll(scrollXpx, scrollYpx)
        requestWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handled = detector.onTouchEvent(event)
        return handled || super.onTouchEvent(event)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            setScroll(scroller.currX, scroller.currY)
            postInvalidateOnAnimationCompat()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (channels.isEmpty()) return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                moveFocus(focusIndex - 1, keepTime = true)
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                moveFocus(focusIndex + 1, keepTime = true)
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                stepProgramme(-1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                stepProgramme(1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                val ch = channels.getOrNull(focusIndex) ?: return true
                listener?.onPlayRequested(ch, programmeAt(ch, focusStart))
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (overlayMode) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        } else {
            canvas.drawColor(colorApp)
        }
        if (channels.isEmpty() || width == 0) return
        val now = System.currentTimeMillis()
        val visStart = xToTime(scrollXpx)
        val visEnd = xToTime(scrollXpx + (width - channelW))
        val firstRow = firstVisibleRow()
        val lastRow = lastVisibleRow()

        // Programme grid
        canvas.save()
        canvas.clipRect(channelW, headerH, width, height)
        canvas.translate(channelW - scrollXpx.toFloat(), headerH - scrollYpx.toFloat())
        for (i in firstRow..lastRow) {
            val ch = channels[i]
            val top = rowTop(i).toFloat()
            val h = heightOf(i).toFloat()
            canvas.drawLine(0f, top + h, contentWidth().toFloat(), top + h, gridPaint)
            val list = programmes[ch.key].orEmpty()
            var drawn = false
            for (p in list) {
                if (p.stopMs <= visStart || p.startMs >= visEnd) continue
                drawn = true
                drawProgrammeBlock(canvas, p, top, now)
            }
            if (!drawn && list.isEmpty()) {
                val left = timeToX(visStart).toFloat()
                val right = timeToX(min(visEnd, rangeEnd)).toFloat()
                if (right - left > 80f * density) {
                    captionPaint.color = colorMuted
                    val hint = resources.getString(R.string.no_programme)
                    canvas.drawText(hint, left + 8f, top + rowH / 2f + 4f, captionPaint)
                }
            }
            if (i == focusIndex) {
                val focusedProg = programmeAt(ch, focusStart)
                val left = timeToX(focusedProg?.startMs ?: focusStart).toFloat()
                val right = timeToX(focusedProg?.stopMs ?: (focusStart + 30L * 60L * 1000L)).toFloat()
                tmpRect.set(left + 1, top + 2, right - 1, top + rowH - 2)
                fillRoundRect(canvas, tmpRect, 6f, focusFillPaint, scratchPath)
                strokeRoundRect(canvas, tmpRect, 6f, focusPaint, scratchPath)
            }
        }
        var t = alignHalfHour(visStart)
        while (t <= visEnd) {
            val x = timeToX(t).toFloat()
            val hour = (t % (60L * 60L * 1000L) == 0L)
            canvas.drawLine(x, 0f, x, contentHeight().toFloat(), if (hour) hourLinePaint else gridPaint)
            t += 30L * 60L * 1000L
        }
        val nowX = timeToX(now).toFloat()
        canvas.drawLine(nowX, 0f, nowX, contentHeight().toFloat(), nowPaint)
        canvas.restore()

        // Channel column
        canvas.save()
        canvas.clipRect(0, headerH, channelW, height)
        canvas.drawRect(0f, headerH.toFloat(), channelW.toFloat(), height.toFloat(), channelBg)
        canvas.translate(0f, headerH - scrollYpx.toFloat())
        for (i in firstRow..lastRow) {
            val ch = channels[i]
            val top = rowTop(i).toFloat()
            val compactH = rowH.toFloat()
            if (i == focusIndex) {
                canvas.drawRect(0f, top, channelW.toFloat(), top + compactH, channelFocusBg)
            }
            drawChannelRow(canvas, ch, i, top, compactH)
            canvas.drawLine(0f, top + heightOf(i), channelW.toFloat(), top + heightOf(i).toFloat(), gridPaint)
        }
        canvas.restore()

        // Top header: selected-programme info on the left, large clock + date on the right.
        canvas.drawRect(0f, 0f, width.toFloat(), headerH.toFloat(), headerPaint)
        val timeText = clockFormat.format(Date(now))
        val dateText = ClockText.date(now)
        val rightX = width - 16f * density
        val tw = bigClockPaint.measureText(timeText)
        val clockBase = 40f * density
        canvas.drawText(timeText, rightX - tw, clockBase, bigClockPaint)
        val dw = clockPaint.measureText(dateText)
        canvas.drawText(dateText, rightX - dw, clockBase + 17f * density, clockPaint)
        val clockLeft = rightX - max(tw, dw)
        drawInfoHeader(canvas, now, clockLeft - 20f * density)
        canvas.drawLine(0f, topBarH.toFloat(), width.toFloat(), topBarH.toFloat(), gridPaint)

        // Time axis row with half-hour ticks.
        canvas.drawLine(0f, headerH.toFloat(), width.toFloat(), headerH.toFloat(), gridPaint)
        val axisMid = topBarH + axisH / 2f + 5f
        canvas.drawText(ClockText.dayLabel(visStart), 10f, axisMid, timePaint)
        canvas.save()
        canvas.clipRect(channelW, topBarH, width, headerH)
        canvas.translate(channelW - scrollXpx.toFloat(), 0f)
        t = alignHalfHour(visStart)
        while (t <= visEnd + 30L * 60L * 1000L) {
            val x = timeToX(t).toFloat()
            val label = hourFormat.format(Date(t))
            canvas.drawText(label, x + 6f, axisMid, timePaint)
            canvas.drawLine(x, headerH - 8f * density, x, headerH.toFloat(), gridPaint)
            t += 30L * 60L * 1000L
        }
        canvas.drawLine(timeToX(now).toFloat(), topBarH.toFloat(), timeToX(now).toFloat(), headerH.toFloat(), nowPaint)
        canvas.restore()
        canvas.drawLine(channelW.toFloat(), topBarH.toFloat(), channelW.toFloat(), height.toFloat(), gridPaint)
    }

    private fun drawProgrammeBlock(canvas: Canvas, p: Programme, top: Float, now: Long) {
        val left = timeToX(p.startMs).toFloat()
        val right = timeToX(p.stopMs).toFloat()
        tmpRect.set(left + 2, top + 4, right - 2, top + rowH - 4)
        if (tmpRect.width() < 4) return
        blockPaint.color = when {
            p.startMs <= now && p.stopMs > now -> colorNow
            p.stopMs <= now -> colorPast
            else -> colorBlock
        }
        fillRoundRect(canvas, tmpRect, 6f, blockPaint, scratchPath)
        if (overlayMode) strokeRoundRect(canvas, tmpRect, 6f, cellBorderPaint, scratchPath)
        titlePaint.color = colorText
        val text = TextUtils.ellipsize(p.title, titlePaint, tmpRect.width() - 10, TextUtils.TruncateAt.END)
        canvas.drawText(text, 0, text.length, tmpRect.left + 6, top + rowH / 2f + 5, titlePaint)
    }

    private fun drawChannelRow(canvas: Canvas, ch: Channel, index: Int, top: Float, compactH: Float) {
        val num = (index + 1).toString()
        val numX = 8f
        val mid = top + compactH / 2f
        numberPaint.color = if (index == focusIndex) colorText else colorMuted
        canvas.drawText(num, numX, mid + 4f, numberPaint)
        val numW = numberPaint.measureText("000")
        val logoLeft = numX + numW + 4f
        val logoTop = mid - logoSize / 2f
        tmpRect2.set(logoLeft, logoTop, logoLeft + logoSize, logoTop + logoSize)
        drawLogo(canvas, ch, tmpRect2, logoSize)
        val nameX = logoLeft + logoSize + 8f
        titlePaint.color = if (index == focusIndex) colorText else colorText
        val name = TextUtils.ellipsize(ch.name, titlePaint, channelW - nameX - 8f, TextUtils.TruncateAt.END)
        canvas.drawText(name, 0, name.length, nameX, mid + 5f, titlePaint)
    }

    /**
     * Programme info in the top header. It is latched to [infoIndex]/[infoStart]
     * and only changes once the selection box has settled for [DETAIL_DELAY_MS].
     */
    private fun drawInfoHeader(canvas: Canvas, now: Long, maxRight: Float) {
        val left = headerLeftInset + 16f * density
        val ch = channels.getOrNull(infoIndex)
        if (!detailShown || ch == null) {
            if (guideTitle.isNotEmpty()) {
                canvas.drawText(guideTitle, left, topBarH / 2f + 6f * density, guideTitlePaint)
            }
            return
        }
        val prog = programmeAt(ch, infoStart)
        val logoTop = 14f * density
        tmpRect2.set(left, logoTop, left + logoLarge, logoTop + logoLarge)
        drawLogo(canvas, ch, tmpRect2, logoLarge)
        // channel number + favourite + group under the logo column
        val textLeft = tmpRect2.right + 16f * density
        val textWidth = (maxRight - textLeft).coerceAtLeast(60f * density)

        // 1. channel line (small, muted) with favourite star and group
        captionPaint.color = colorMuted
        var y = 24f * density
        val fav = listener?.isFavorite(ch) == true
        val chLine = buildString {
            append(infoIndex + 1).append("  ").append(ch.name)
            if (ch.group.isNotBlank()) append("  ·  ").append(ch.group)
        }
        val starSize = (13f * density).toInt()
        val chEllip = TextUtils.ellipsize(chLine, captionPaint, textWidth - starSize - 8f * density, TextUtils.TruncateAt.END)
        canvas.drawText(chEllip, 0, chEllip.length, textLeft, y, captionPaint)
        if (fav) {
            val sx = (textLeft + captionPaint.measureText(chEllip, 0, chEllip.length) + 6f * density).toInt()
            val sy = (y - starSize + 2f * density).toInt()
            starFilled?.let { star ->
                star.setBounds(sx, sy, sx + starSize, sy + starSize)
                tintDrawable(star, colorAccentWarm)
                star.draw(canvas)
            }
        }

        // 2. programme title (large)
        y += 24f * density
        val title = if (prog != null && prog.title.isNotBlank()) prog.title else resources.getString(R.string.no_programme)
        val titleEllip = TextUtils.ellipsize(title, detailTitlePaint, textWidth, TextUtils.TruncateAt.END)
        canvas.drawText(titleEllip, 0, titleEllip.length, textLeft, y, detailTitlePaint)

        // 3. start–end, duration, progress bar
        y += 20f * density
        if (prog != null) {
            val range = context.getString(
                R.string.epg_time_range,
                rangeFormat.format(Date(prog.startMs)), rangeFormat.format(Date(prog.stopMs))
            )
            val mins = ((prog.stopMs - prog.startMs) / 60_000L).toInt().coerceAtLeast(1)
            val meta = range + "   " + context.getString(R.string.epg_duration, mins)
            timePaint.color = colorText
            canvas.drawText(meta, textLeft, y, timePaint)
            timePaint.color = colorMuted
            val barLeft = textLeft + timePaint.measureText(meta) + 14f * density
            val barRight = min(barLeft + 140f * density, textLeft + textWidth)
            if (barRight - barLeft > 30f * density) {
                val barY = y - 5f * density
                val barH = 3f * density
                tmpRect.set(barLeft, barY - barH / 2f, barRight, barY + barH / 2f)
                blockPaint.color = if (overlayMode) 0x40FFFFFF else colorDivider
                fillRoundRect(canvas, tmpRect, barH / 2f, blockPaint, scratchPath)
                val frac = ((now - prog.startMs).toFloat() / (prog.stopMs - prog.startMs).coerceAtLeast(1L))
                    .coerceIn(0f, 1f)
                if (frac > 0f) {
                    tmpRect.right = barLeft + (barRight - barLeft) * frac
                    blockPaint.color = colorFocus
                    fillRoundRect(canvas, tmpRect, barH / 2f, blockPaint, scratchPath)
                }
            }
        } else {
            captionPaint.color = colorMuted
            canvas.drawText(resources.getString(R.string.epg_no_data_hint), textLeft, y, captionPaint)
        }

        // 4. short description
        y += 18f * density
        val desc = prog?.description?.trim().orEmpty().replace('\n', ' ')
        if (desc.isNotEmpty()) {
            captionPaint.color = colorMuted
            val d = TextUtils.ellipsize(desc, captionPaint, textWidth, TextUtils.TruncateAt.END)
            canvas.drawText(d, 0, d.length, textLeft, y, captionPaint)
            y += 16f * density
        }

        // 5. next programme
        val list = programmes[ch.key].orEmpty()
        val next = if (prog != null) list.firstOrNull { it.startMs >= prog.stopMs }
        else list.firstOrNull { it.startMs > infoStart }
        val nextText = if (next != null) {
            context.getString(R.string.next_prefix, rangeFormat.format(Date(next.startMs)) + "  " + next.title)
        } else {
            resources.getString(R.string.next_none)
        }
        captionPaint.color = colorMuted
        val n = TextUtils.ellipsize(nextText, captionPaint, textWidth, TextUtils.TruncateAt.END)
        if (y < topBarH - 4f * density) canvas.drawText(n, 0, n.length, textLeft, y, captionPaint)
    }

    @Suppress("DEPRECATION")
    private fun tintDrawable(d: android.graphics.drawable.Drawable, color: Int) {
        if (Build.VERSION.SDK_INT >= 21) d.setTint(color)
        else d.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN)
    }

    private fun drawLogo(canvas: Canvas, ch: Channel, dest: RectF, size: Int) {
        fillRoundRect(canvas, dest, 6f, logoPlaceholder, scratchPath2)
        val bmp = logoBitmap(ch, size)
        if (bmp != null && !bmp.isRecycled) {
            canvas.save()
            scratchPath2.reset()
            scratchPath2.addRoundRect(dest, 6f, 6f, Path.Direction.CW)
            canvas.clipPath(scratchPath2)
            bitmapSrc.set(0, 0, bmp.width, bmp.height)
            canvas.drawBitmap(bmp, bitmapSrc, dest, blockPaint)
            canvas.restore()
        } else {
            captionPaint.color = colorMuted
            val label = "TV"
            val tw = captionPaint.measureText(label)
            canvas.drawText(label, dest.centerX() - tw / 2f, dest.centerY() + 4f, captionPaint)
        }
    }

    private fun logoBitmap(ch: Channel, size: Int): Bitmap? {
        val url = ch.logoUrl
        if (url.isBlank()) return null
        logoCache.get(url)?.let { return it }
        if (url in missingLogos || url in logoLoading) return null
        logoLoading.add(url)
        logoExecutor.execute {
            val file = listener?.logoFile(ch)
            val decoded = if (file != null && file.exists()) decodeLogo(file, size * 2) else null
            handler.post {
                logoLoading.remove(url)
                if (decoded != null) {
                    logoCache.put(url, decoded)
                } else {
                    missingLogos.add(url)
                }
                invalidate()
            }
        }
        return null
    }

    private fun decodeLogo(file: File, size: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w > 0 && h > 0) {
                while (w / sample > size && h / sample > size) sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Exception) {
            null
        }
    }

    private fun fillRoundRect(canvas: Canvas, rect: RectF, rx: Float, paint: Paint, path: Path) {
        if (Build.VERSION.SDK_INT >= 21) {
            canvas.drawRoundRect(rect, rx, rx, paint)
        } else {
            path.reset()
            path.addRoundRect(rect, rx, rx, Path.Direction.CW)
            canvas.drawPath(path, paint)
        }
    }

    private fun strokeRoundRect(canvas: Canvas, rect: RectF, rx: Float, paint: Paint, path: Path) {
        if (Build.VERSION.SDK_INT >= 21) {
            canvas.drawRoundRect(rect, rx, rx, paint)
        } else {
            path.reset()
            path.addRoundRect(rect, rx, rx, Path.Direction.CW)
            canvas.drawPath(path, paint)
        }
    }

    private fun handleTap(x: Float, y: Float) {
        if (channels.isEmpty() || y < headerH) return
        val contentY = (y - headerH + scrollYpx).toInt()
        val row = rowAtY(contentY) ?: return
        val ch = channels[row]
        val time = if (x < channelW) {
            if (row == focusIndex) focusStart else System.currentTimeMillis()
        } else {
            xToTime((x - channelW + scrollXpx).toInt())
        }
        val prog = programmeAt(ch, time)
        val newStart = prog?.startMs ?: time
        val already = row == focusIndex && sameSlot(focusStart, newStart, prog)
        focusIndex = row
        focusStart = newStart
        ensureFocusVisible()
        if (already) {
            listener?.onPlayRequested(ch, prog)
        } else {
            scheduleDetails()
        }
        invalidate()
    }

    private fun sameSlot(oldStart: Long, newStart: Long, prog: Programme?): Boolean {
        return if (prog != null) programmeAt(channels.getOrNull(focusIndex) ?: return false, oldStart)?.startMs == prog.startMs
        else kotlin.math.abs(oldStart - newStart) < 60_000L
    }

    private fun moveFocus(index: Int, keepTime: Boolean) {
        if (channels.isEmpty()) return
        val next = index.coerceIn(0, channels.size - 1)
        if (next == focusIndex && keepTime) return
        focusIndex = next
        if (!keepTime) focusStart = System.currentTimeMillis()
        ensureFocusVisible()
        scheduleDetails()
        invalidate()
    }

    private fun stepProgramme(dir: Int) {
        val ch = channels.getOrNull(focusIndex) ?: return
        val list = programmes[ch.key].orEmpty()
        if (list.isEmpty()) {
            focusStart += dir * 30L * 60L * 1000L
            ensureFocusVisible()
            scheduleDetails()
            invalidate()
            return
        }
        val current = programmeAt(ch, focusStart)
        val next = if (dir > 0) {
            if (current == null) list.firstOrNull { it.startMs >= focusStart } ?: list.last()
            else list.firstOrNull { it.startMs >= current.stopMs } ?: current
        } else {
            if (current == null) list.lastOrNull { it.stopMs <= focusStart } ?: list.first()
            else list.lastOrNull { it.stopMs <= current.startMs } ?: current
        }
        if (next != null) focusStart = next.startMs + 1
        ensureFocusVisible()
        scheduleDetails()
        invalidate()
    }

    private fun scheduleDetails() {
        handler.removeCallbacks(showDetailRunnable)
        pendingDetailKey = focusKey()
        handler.postDelayed(showDetailRunnable, DETAIL_DELAY_MS)
    }

    private fun focusKey(): String {
        val ch = channels.getOrNull(focusIndex) ?: return ""
        val p = programmeAt(ch, focusStart)
        return if (p != null) "${ch.key}:${p.startMs}" else "${ch.key}:gap:${focusStart / 60_000L}"
    }

    private fun ensureFocusVisible() {
        if (width == 0 || height == 0) return
        val ch = channels.getOrNull(focusIndex) ?: return
        val p = programmeAt(ch, focusStart)
        val start = p?.startMs ?: focusStart
        val end = p?.stopMs ?: (focusStart + 30L * 60L * 1000L)
        val y = rowTop(focusIndex)
        val rowHeight = heightOf(focusIndex)
        val bodyH = height - headerH
        var sy = scrollYpx
        if (y < sy) sy = y
        if (y + rowHeight > sy + bodyH) sy = y + rowHeight - bodyH
        var sx = scrollXpx
        val left = timeToX(start)
        val right = timeToX(end)
        val bodyW = width - channelW
        if (left < sx) sx = left
        if (right > sx + bodyW) sx = right - bodyW
        setScroll(sx, sy)
    }

    private fun setScroll(x: Int, y: Int) {
        val nx = x.coerceIn(0, maxScrollX())
        val ny = y.coerceIn(0, maxScrollY())
        if (nx != scrollXpx || ny != scrollYpx) {
            scrollXpx = nx
            scrollYpx = ny
            requestWindow()
            invalidate()
        }
    }

    private fun requestWindow() {
        if (rangeStart == 0L) return
        val from = xToTime(scrollXpx) - 2L * 60L * 60L * 1000L
        val to = xToTime(scrollXpx + max(width - channelW, 1)) + 2L * 60L * 60L * 1000L
        listener?.onWindowNeeded(from, to)
    }

    private fun programmeAt(channel: Channel, time: Long): Programme? {
        return programmes[channel.key].orEmpty().firstOrNull { it.startMs <= time && it.stopMs > time }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun heightOf(index: Int): Int = rowH

    private fun rowTop(index: Int): Int {
        return index * rowH
    }

    private fun firstVisibleRow(): Int {
        var y = 0
        for (i in channels.indices) {
            val h = heightOf(i)
            if (y + h > scrollYpx) return i
            y += h
        }
        return 0
    }

    private fun lastVisibleRow(): Int {
        val bottom = scrollYpx + max(1, height - headerH)
        var y = 0
        var last = 0
        for (i in channels.indices) {
            if (y >= bottom) break
            last = i
            y += heightOf(i)
        }
        return last
    }

    private fun rowAtY(contentY: Int): Int? {
        if (contentY < 0) return null
        var y = 0
        for (i in channels.indices) {
            val h = heightOf(i)
            if (contentY < y + h) return i
            y += h
        }
        return null
    }

    private fun contentWidth(): Int = max(1, ((rangeEnd - rangeStart) / 60000.0 * pxPerMin).toInt())
    private fun contentHeight(): Int {
        var h = channels.size * rowH
        return max(1, h)
    }
    private fun maxScrollX(): Int = max(0, contentWidth() - max(1, width - channelW))
    private fun maxScrollY(): Int = max(0, contentHeight() - max(1, height - headerH))
    private fun timeToX(time: Long): Int = (((time - rangeStart) / 60000.0) * pxPerMin).toInt()
    private fun xToTime(x: Int): Long = rangeStart + ((x / pxPerMin) * 60000.0).toLong()
    private fun alignHalfHour(time: Long): Long {
        val step = 30L * 60L * 1000L
        return time - (time % step)
    }

    private fun postInvalidateOnAnimationCompat() {
        if (Build.VERSION.SDK_INT >= 16) postInvalidateOnAnimation() else postInvalidate()
    }

    companion object {
        const val DETAIL_DELAY_MS = 320L
    }
}

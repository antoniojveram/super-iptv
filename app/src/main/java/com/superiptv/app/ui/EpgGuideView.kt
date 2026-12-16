package com.superiptv.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import com.superiptv.app.core.EpgProgram
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.MediaItem
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Custom canvas-drawn EPG timeline. Only visible rows and overlapping programmes are drawn, so a
 * provider with thousands of channels still scrolls smoothly on low-end devices.
 *
 * Touch: drag to scroll (with fling), tap a programme to select it, tap a channel to play.
 * D-pad: left/right moves between programmes, up/down between channels, center plays.
 */
class EpgGuideView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    data class GuideRow(val channel: MediaItem, val programs: List<EpgProgram>)

    var onProgramSelected: ((GuideRow?, EpgProgram?) -> Unit)? = null
    var onChannelActivated: ((GuideRow) -> Unit)? = null

    private var rows: List<GuideRow> = emptyList()
    private var windowStart = 0L
    private var windowEnd = 0L
    private var nowMs = System.currentTimeMillis()

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val headerH = 40f * density
    private val rowH = 62f * density
    private var channelColW = 170f * density
    private val gap = 3f * density
    private val corner = 8f * density
    private val minPxPerMin = 1.1f * density
    private val maxPxPerMin = 8f * density
    private var pxPerMin = 3.0f * density

    private var offsetX = 0f
    private var offsetY = 0f
    private var selectedRow = 0
    private var selectedProgramIndex = -1
    private var initialScrollDone = false

    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    private val programRect = RectF()
    private val tempRect = RectF()

    // Paints (allocated once, reused on every frame)
    private val bgPaint = Paint().apply { color = Color.parseColor("#0A0E14") }
    private val headerBgPaint = Paint().apply { color = Color.parseColor("#0E1520") }
    private val colBgPaint = Paint().apply { color = Color.parseColor("#0D141E") }
    private val gridPaint = Paint().apply {
        color = Color.parseColor("#1A2637"); strokeWidth = 1f; style = Paint.Style.STROKE
    }
    private val dividerPaint = Paint().apply {
        color = Color.parseColor("#1D2A3C"); strokeWidth = 1f; style = Paint.Style.STROKE
    }
    private val programBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#172334") }
    private val programCurrentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#19383E") }
    private val programSelectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#123B3A") }
    private val programStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#26364D"); strokeWidth = 1f * density; style = Paint.Style.STROKE
    }
    private val selectedStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2DD4BF"); strokeWidth = 2f * density; style = Paint.Style.STROKE
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2DD4BF") }
    private val nowLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F87171"); strokeWidth = 1.6f * density
    }
    private val selectedRowPaint = Paint().apply { color = Color.parseColor("#1A2C3F") }
    private val rowAltPaint = Paint().apply { color = Color.parseColor("#0C121B") }
    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E2D42") }
    private val activeCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B4A48") }

    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F3F6FA"); textSize = sp(13f); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val programTimePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A7B4C6"); textSize = sp(10.5f)
    }
    private val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A7B4C6"); textSize = sp(11f); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val headerSelectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2DD4BF"); textSize = sp(11f); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val channelNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F3F6FA"); textSize = sp(12.5f); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val channelNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6E7F97"); textSize = sp(10f)
    }
    private val circleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5EEAD4"); textSize = sp(11f); textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A7B4C6"); textSize = sp(14f); textAlign = Paint.Align.CENTER
    }
    private val emptySubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6E7F97"); textSize = sp(12.5f); textAlign = Paint.Align.CENTER
    }
    private val footerLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6E7F97"); textSize = sp(10f); letterSpacing = 0.08f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val circleColors = intArrayOf(
        Color.parseColor("#5EEAD4"), Color.parseColor("#93C5FD"), Color.parseColor("#FDE68A"),
        Color.parseColor("#F9A8D4"), Color.parseColor("#C4B5FD"), Color.parseColor("#86EFAC"),
    )

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        pxPerMin = if (resources.configuration.smallestScreenWidthDp >= 600) 3.0f * density else 2.0f * density
    }

    private fun sp(v: Float): Float = v * scaledDensity

    private val bodyTop: Float get() = headerH
    private val bodyHeight: Float get() = (height - headerH).coerceAtLeast(1f)
    private val timelineViewportWidth: Float get() = (width - channelColW).coerceAtLeast(1f)
    private val timelineWidth: Float get() = ((windowEnd - windowStart).coerceAtLeast(1L) / 60000f) * pxPerMin
    private val maxOffsetX: Float get() = max(0f, timelineWidth - timelineViewportWidth)
    private val maxOffsetY: Float get() = max(0f, rows.size * rowH - bodyHeight)

    fun setData(newRows: List<GuideRow>, startMs: Long, endMs: Long, now: Long = System.currentTimeMillis()) {
        rows = newRows
        windowStart = startMs
        windowEnd = endMs
        nowMs = now
        initialScrollDone = false
        selectedRow = pickInitialRow(now)
        selectedProgramIndex = pickProgramForTime(rows.getOrNull(selectedRow), now, preferCurrent = true)
        if (width > 0) {
            scrollToNowInternal()
            initialScrollDone = true
        }
        invalidate()
    }

    private fun pickInitialRow(now: Long): Int {
        if (rows.isEmpty()) return 0
        for ((index, row) in rows.withIndex()) {
            if (row.programs.any { it.start <= now && it.end > now }) return index
        }
        for ((index, row) in rows.withIndex()) {
            if (row.programs.isNotEmpty()) return index
        }
        return 0
    }

    private fun pickProgramForTime(row: GuideRow?, time: Long, preferCurrent: Boolean): Int {
        if (row == null || row.programs.isEmpty()) return -1
        val programs = row.programs
        if (preferCurrent) {
            val idx = programs.indexOfLast { it.start <= time && it.end > time }
            if (idx >= 0) return idx
        }
        val next = programs.indexOfFirst { it.start > time }
        if (next >= 0) return next
        return programs.size - 1
    }

    fun setCurrentTime(now: Long) {
        if (now != nowMs) {
            nowMs = now
            invalidate()
        }
    }

    fun goToNow() {
        nowMs = System.currentTimeMillis()
        val row = rows.getOrNull(selectedRow)
        val idx = pickProgramForTime(row, nowMs, preferCurrent = true)
        if (idx >= 0) selectedProgramIndex = idx
        scrollToNowInternal()
        dispatchSelection()
        invalidate()
    }

    private fun scrollToNowInternal() {
        if (width <= 0) return
        val nowX = ((nowMs - windowStart) / 60000f) * pxPerMin
        offsetX = (nowX - timelineViewportWidth * 0.28f).coerceIn(0f, maxOffsetX)
        if (rows.isNotEmpty()) {
            val rowTop = selectedRow * rowH
            val rowBottom = rowTop + rowH
            if (rowTop < offsetY) offsetY = rowTop
            else if (rowBottom > offsetY + bodyHeight) offsetY = rowBottom - bodyHeight
            offsetY = offsetY.coerceIn(0f, maxOffsetY)
        } else {
            offsetY = 0f
        }
    }

    fun zoomIn() = setPxPerMin(pxPerMin * 1.3f)
    fun zoomOut() = setPxPerMin(pxPerMin / 1.3f)

    private fun setPxPerMin(newValue: Float) {
        val clamped = newValue.coerceIn(minPxPerMin, maxPxPerMin)
        if (abs(clamped - pxPerMin) < 0.001f) return
        val viewportW = timelineViewportWidth
        val centerTimeMin = (offsetX + viewportW / 2f) / pxPerMin
        pxPerMin = clamped
        offsetX = (centerTimeMin * pxPerMin - viewportW / 2f).coerceIn(0f, maxOffsetX)
        invalidate()
    }

    fun selectedGuideRow(): GuideRow? = rows.getOrNull(selectedRow)

    fun selectedChannel(): MediaItem? = rows.getOrNull(selectedRow)?.channel

    fun selectedProgram(): EpgProgram? = rows.getOrNull(selectedRow)?.programs?.getOrNull(selectedProgramIndex)

    // ------------------------------------------------------------ layout / drawing

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        channelColW = (w * 0.34f).coerceIn(114f * density, 186f * density)
        if (!initialScrollDone && rows.isNotEmpty() && w > 0) {
            scrollToNowInternal()
            initialScrollDone = true
        } else {
            offsetX = offsetX.coerceIn(0f, maxOffsetX)
            offsetY = offsetY.coerceIn(0f, maxOffsetY)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        val bodyTop = headerH
        val bodyH = bodyHeight

        if (rows.isEmpty()) {
            drawHeader(canvas, w)
            canvas.drawRect(channelColW, bodyTop, w, h, colBgPaint)
            canvas.drawText("No hay canales para mostrar en la guía", w / 2f, h / 2f - 10f * density, emptyPaint)
            canvas.drawText("Selecciona otra categoría o actualiza la lista", w / 2f, h / 2f + 14f * density, emptySubPaint)
            drawDockLines(canvas, w, h)
            return
        }

        val firstRow = (offsetY / rowH).toInt().coerceAtLeast(0)
        val lastRow = min(rows.size - 1, ((offsetY + bodyH) / rowH).toInt() + 1)
        val viewStartMs = windowStart + (offsetX / pxPerMin * 60000f).toLong()
        val viewEndMs = windowStart + ((offsetX + timelineViewportWidth) / pxPerMin * 60000f).toLong() + 60000L

        // ---------------- timeline area (clipped right of the fixed channel column)
        canvas.save()
        canvas.clipRect(channelColW, bodyTop, w, h)

        // horizontal row backgrounds
        for (r in firstRow..lastRow) {
            val top = bodyTop + r * rowH - offsetY
            if (r % 2 == 1) canvas.drawRect(channelColW, top, w, top + rowH, rowAltPaint)
            if (r == selectedRow) canvas.drawRect(channelColW, top, w, top + rowH, selectedRowPaint)
        }

        // vertical half-hour grid lines
        val firstTick = ((viewStartMs / 1800_000L) + 1) * 1800_000L
        var tick = firstTick
        while (tick < viewEndMs) {
            val x = channelColW + ((tick - windowStart) / 60000f) * pxPerMin - offsetX
            canvas.drawLine(x, bodyTop, x, h, gridPaint)
            tick += 1800_000L
        }

        // row separators
        for (r in firstRow..lastRow + 1) {
            val y = bodyTop + r * rowH - offsetY
            canvas.drawLine(channelColW, y, w, y, dividerPaint)
        }

        // programmes
        for (r in firstRow..lastRow) {
            val row = rows[r]
            val rowTop = bodyTop + r * rowH - offsetY
            val blockTop = rowTop + gap
            val blockBottom = rowTop + rowH - gap
            val blockH = blockBottom - blockTop
            if (row.programs.isEmpty()) continue
            val programs = row.programs
            for (i in programs.indices) {
                val p = programs[i]
                if (p.end <= viewStartMs) continue
                if (p.start >= viewEndMs) break
                val x1 = channelColW + ((p.start - windowStart) / 60000f) * pxPerMin - offsetX + gap
                val x2 = channelColW + ((p.end - windowStart) / 60000f) * pxPerMin - offsetX - gap
                if (x2 <= channelColW || x1 >= w) continue
                val blockW = x2 - x1
                if (blockW < 3f) continue
                val isCurrent = p.start <= nowMs && p.end > nowMs
                val isSelected = r == selectedRow && i == selectedProgramIndex
                val fill = when {
                    isSelected -> programSelectedPaint
                    isCurrent -> programCurrentPaint
                    else -> programBgPaint
                }
                programRect.set(x1, blockTop, x2, blockBottom)
                canvas.drawRoundRect(programRect, corner, corner, fill)
                if (isSelected) {
                    canvas.drawRoundRect(programRect, corner, corner, selectedStrokePaint)
                } else {
                    canvas.drawRoundRect(programRect, corner, corner, programStrokePaint)
                }
                if (isCurrent && blockW > 16f * density) {
                    val progress = p.progress(nowMs)
                    val innerW = (blockW - 2f * density) * progress
                    tempRect.set(x1 + density, blockBottom - 3f * density, x1 + density + innerW, blockBottom - density)
                    canvas.drawRoundRect(tempRect, 1.5f * density, 1.5f * density, progressPaint)
                }
                // Text (clipped inside the block so it never overflows into neighbours)
                val textLeft = max(x1, channelColW) + 8f * density
                val textRight = min(x2, w) - 6f * density
                if (textRight - textLeft > 18f * density) {
                    val titleY = rowTop + rowH * 0.42f
                    val availW = textRight - textLeft
                    titlePaint.color = if (isSelected || isCurrent) Color.parseColor("#F8FAFC") else Color.parseColor("#DCE5F0")
                    val titleText = TextUtils.ellipsize(p.title, titlePaint, availW, TextUtils.TruncateAt.END).toString()
                    canvas.drawText(titleText, textLeft, titleY, titlePaint)
                    if (blockW > 62f * density) {
                        val timeText = TextUtils.ellipsize(Fmt.timeRange(p.start, p.end), programTimePaint, availW, TextUtils.TruncateAt.END).toString()
                        canvas.drawText(timeText, textLeft, titleY + 15f * density, programTimePaint)
                    }
                }
            }
        }

        // current time line
        val nowX = channelColW + ((nowMs - windowStart) / 60000f) * pxPerMin - offsetX
        if (nowX in channelColW..w) {
            canvas.drawLine(nowX, bodyTop, nowX, h, nowLinePaint)
            circlePaint.let {
                canvas.drawCircle(nowX, bodyTop + 2f * density, 4f * density, nowLinePaint)
            }
        }
        canvas.restore()

        // ---------------- fixed channel column
        canvas.save()
        canvas.clipRect(0f, bodyTop, channelColW, h)
        canvas.drawRect(0f, bodyTop, channelColW, h, colBgPaint)
        for (r in firstRow..lastRow) {
            val row = rows[r]
            val top = bodyTop + r * rowH - offsetY
            if (r == selectedRow) {
                canvas.drawRect(0f, top, channelColW, top + rowH, selectedRowPaint)
                canvas.drawRect(0f, top, 3f * density, top + rowH, progressPaint)
            }
            canvas.drawLine(0f, top + rowH, channelColW, top + rowH, dividerPaint)
            val cy = top + rowH / 2f
            val cx = 25f * density
            val hash = (row.channel.name.hashCode() and 0x7fffffff)
            circlePaint.color = if (r == selectedRow) Color.parseColor("#1B4A48") else Color.parseColor("#1E2D42")
            canvas.drawCircle(cx, cy, 16f * density, circlePaint)
            circleTextPaint.color = circleColors[hash % circleColors.size]
            val initials = Fmt.initials(row.channel.name)
            canvas.drawText(initials, cx, cy - (circleTextPaint.descent() + circleTextPaint.ascent()) / 2f, circleTextPaint)

            val textX = 49f * density
            val maxTextW = channelColW - textX - 6f * density
            if (maxTextW > 20f * density) {
                val numberText = if (row.channel.channelNumber > 0) "Canal ${row.channel.channelNumber}" else "Televisión"
                val hasPrograms = row.programs.isNotEmpty()
                val titleY = if (hasPrograms || true) cy - 2f * density else cy + 4f * density
                canvas.save()
                canvas.clipRect(textX, top + 4f * density, textX + maxTextW, top + rowH - 4f * density)
                channelNamePaint.color = if (r == selectedRow) Color.parseColor("#F8FAFC") else Color.parseColor("#E5EDF6")
                canvas.drawText(row.channel.name, textX, titleY, channelNamePaint)
                channelNumPaint.color = Color.parseColor("#7B8CA5")
                canvas.drawText(numberText, textX, titleY + 15f * density, channelNumPaint)
                canvas.restore()
            }
        }
        canvas.restore()

        // ---------------- fixed time header
        drawHeader(canvas, w)

        // dock lines
        drawDockLines(canvas, w, h)
    }

    private fun drawHeader(canvas: Canvas, w: Float) {
        canvas.save()
        canvas.clipRect(channelColW, 0f, w, headerH)
        canvas.drawRect(channelColW, 0f, w, headerH, headerBgPaint)
        val stepMin = if (pxPerMin >= 5.2f * density) 30 else 60
        val stepMs = stepMin * 60000L
        var tick = ((windowStart / stepMs) * stepMs)
        while (tick < windowEnd) {
            val x = channelColW + ((tick - windowStart) / 60000f) * pxPerMin - offsetX
            if (x > channelColW - 60f * density && x < w + 10f) {
                if (x >= channelColW) {
                    val isHour = ((tick / 3600_000L) * 3600_000L) == tick
                    canvas.drawLine(x, headerH, x, headerH + 6f * density, dividerPaint)
                    canvas.drawText(Fmt.clock(tick), if (x + 24f * density > w) w - 34f * density else x + 6f * density, headerH * 0.62f, if (isHour) headerSelectedPaint else headerTextPaint)
                }
            }
            tick += stepMs
        }
        // current time marker on header
        val nowX = channelColW + ((nowMs - windowStart) / 60000f) * pxPerMin - offsetX
        if (nowX in channelColW..w) {
            canvas.drawLine(nowX, 0f, nowX, headerH, nowLinePaint)
            canvas.drawCircle(nowX, headerH, 3.2f * density, nowLinePaint)
        }
        canvas.restore()

        canvas.save()
        canvas.clipRect(0f, 0f, channelColW, headerH)
        canvas.drawRect(0f, 0f, channelColW, headerH, headerBgPaint)
        canvas.drawText("GUÍA EPG", 12f * density, headerH * 0.62f, footerLabelPaint)
        canvas.restore()
    }

    private fun drawDockLines(canvas: Canvas, w: Float, h: Float) {
        canvas.drawLine(channelColW, 0f, channelColW, h, dividerPaint)
        canvas.drawLine(0f, headerH, w, headerH, dividerPaint)
    }

    // ------------------------------------------------------------ selection & scrolling

    private fun dispatchSelection() {
        val row = rows.getOrNull(selectedRow)
        val program = row?.programs?.getOrNull(selectedProgramIndex)
        onProgramSelected?.invoke(row, program)
    }

    private fun scrollByInternal(dx: Float, dy: Float) {
        offsetX = (offsetX + dx).coerceIn(0f, maxOffsetX)
        offsetY = (offsetY + dy).coerceIn(0f, maxOffsetY)
        invalidate()
    }

    private fun ensureProgramVisible(program: EpgProgram) {
        val startX = ((program.start - windowStart) / 60000f) * pxPerMin
        val endX = ((program.end - windowStart) / 60000f) * pxPerMin
        val viewW = timelineViewportWidth
        val margin = 18f * density
        if (startX < offsetX + margin) {
            offsetX = (startX - margin * 2f).coerceIn(0f, maxOffsetX)
        } else if (endX > offsetX + viewW - margin) {
            // Prefer showing the start of the programme when it does not fit entirely
            offsetX = if (endX - startX <= viewW - margin * 3f) {
                (endX - viewW + margin * 2f).coerceIn(0f, maxOffsetX)
            } else {
                (startX - margin * 2f).coerceIn(0f, maxOffsetX)
            }
        }
    }

    private fun ensureRowVisible(row: Int) {
        val top = row * rowH
        val bottom = top + rowH
        if (top < offsetY) offsetY = top
        else if (bottom > offsetY + bodyHeight) offsetY = bottom - bodyHeight
        offsetY = offsetY.coerceIn(0f, maxOffsetY)
    }

    private fun moveHorizontal(delta: Int): Boolean {
        val row = rows.getOrNull(selectedRow) ?: return false
        if (row.programs.isEmpty()) return false
        var idx = selectedProgramIndex
        if (idx !in row.programs.indices) {
            idx = pickProgramForTime(row, windowStart + ((offsetX + timelineViewportWidth / 2f) / pxPerMin * 60000f).toLong(), preferCurrent = true)
        }
        val newIdx = idx + delta
        if (newIdx !in row.programs.indices) return false
        selectedProgramIndex = newIdx
        ensureProgramVisible(row.programs[newIdx])
        invalidate()
        dispatchSelection()
        return true
    }

    private fun moveVertical(delta: Int): Boolean {
        val newRow = selectedRow + delta
        if (newRow !in rows.indices) return false
        val anchorTime = selectedProgram()?.start
            ?: (windowStart + ((offsetX + timelineViewportWidth / 2f) / pxPerMin * 60000f).toLong())
        selectedRow = newRow
        val row = rows[newRow]
        selectedProgramIndex = if (row.programs.isEmpty()) -1 else {
            val covering = row.programs.indexOfLast { it.start <= anchorTime && it.end > anchorTime }
            if (covering >= 0) covering else pickProgramForTime(row, anchorTime, preferCurrent = false)
        }
        ensureRowVisible(newRow)
        row.programs.getOrNull(selectedProgramIndex)?.let { ensureProgramVisible(it) }
        invalidate()
        dispatchSelection()
        return true
    }

    private fun handleTap(x: Float, y: Float) {
        if (y < headerH) return
        val row = ((y - headerH + offsetY) / rowH).toInt()
        if (row !in rows.indices) return
        if (x < channelColW) {
            selectedRow = row
            selectedProgramIndex = pickProgramForTime(rows[row], nowMs, preferCurrent = true)
            invalidate()
            dispatchSelection()
            performClick()
            onChannelActivated?.invoke(rows[row])
            return
        }
        val time = windowStart + (((x - channelColW + offsetX) / pxPerMin) * 60000f).toLong()
        val programs = rows[row].programs
        val idx = programs.indexOfFirst { it.start <= time && it.end > time }
        selectedRow = row
        selectedProgramIndex = if (idx >= 0) idx else -1
        invalidate()
        dispatchSelection()
        performClick()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                scroller.forceFinished(true)
                downX = event.x
                downY = event.y
                lastX = downX
                lastY = downY
                dragging = false
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val x = event.x
                val y = event.y
                if (!dragging && (abs(x - downX) > touchSlop || abs(y - downY) > touchSlop)) dragging = true
                if (dragging) {
                    scrollByInternal(lastX - x, lastY - y)
                }
                lastX = x
                lastY = y
                velocityTracker?.addMovement(event)
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                val vt = velocityTracker
                if (dragging) {
                    vt?.addMovement(event)
                    vt?.computeCurrentVelocity(1000)
                    val vx = vt?.xVelocity ?: 0f
                    val vy = vt?.yVelocity ?: 0f
                    scroller.fling(
                        offsetX.roundToInt(), offsetY.roundToInt(), (-vx).roundToInt(), (-vy).roundToInt(),
                        0, maxOffsetX.roundToInt().coerceAtLeast(0), 0, maxOffsetY.roundToInt().coerceAtLeast(0)
                    )
                    postInvalidateOnAnimation()
                } else {
                    handleTap(event.x, event.y)
                }
                velocityTracker?.recycle()
                velocityTracker = null
                dragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                velocityTracker?.recycle()
                velocityTracker = null
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            offsetX = scroller.currX.toFloat().coerceIn(0f, maxOffsetX)
            offsetY = scroller.currY.toFloat().coerceIn(0f, maxOffsetY)
            postInvalidateOnAnimation()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (rows.isEmpty()) return super.onKeyDown(keyCode, event)
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (moveHorizontal(-1)) true else super.onKeyDown(keyCode, event)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (moveHorizontal(1)) true else super.onKeyDown(keyCode, event)
            KeyEvent.KEYCODE_DPAD_UP -> if (moveVertical(-1)) true else super.onKeyDown(keyCode, event)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (moveVertical(1)) true else super.onKeyDown(keyCode, event)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                rows.getOrNull(selectedRow)?.let { onChannelActivated?.invoke(it) }
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }
}

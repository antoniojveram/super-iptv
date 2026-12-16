package com.superiptv.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.superiptv.app.R
import com.superiptv.app.core.Fmt
import com.superiptv.app.data.ImageLoader
import kotlinx.coroutines.Job

/**
 * Lightweight image view drawn directly on canvas with rounded clipping, initials fallback and
 * multiple display modes. Avoids the overhead of a full image loading library.
 */
class RemoteImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    enum class Mode { LOGO, POSTER, BACKDROP, COVER }

    private var mode = Mode.LOGO
    private var aspectRatio = 0f
    private var radius = 0f
    private var backgroundColor = Color.parseColor("#182331")
    private var currentUrl = ""
    private var fallbackText = "TV"
    private var fallbackColor = Color.parseColor("#5EEAD4")
    private var bitmap: Bitmap? = null
    private var loadJob: Job? = null
    private var hasAttrs = false

    private val srcRect = Rect()
    private val dstRect = RectF()
    private val clipPath = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    init {
        val density = resources.displayMetrics.density
        radius = 10f * density
        if (attrs != null) {
            val ta = context.obtainStyledAttributes(attrs, R.styleable.RemoteImageView)
            try {
                hasAttrs = true
                val m = ta.getInt(R.styleable.RemoteImageView_rivMode, 0)
                mode = when (m) {
                    1 -> Mode.POSTER
                    2 -> Mode.BACKDROP
                    3 -> Mode.COVER
                    else -> Mode.LOGO
                }
                aspectRatio = ta.getFloat(R.styleable.RemoteImageView_rivAspect, 0f)
                radius = ta.getDimension(R.styleable.RemoteImageView_rivRadius, if (mode == Mode.LOGO) 12f * density else 10f * density)
            } finally {
                ta.recycle()
            }
        }
        when (mode) {
            Mode.LOGO -> backgroundColor = Color.parseColor("#162131")
            Mode.POSTER -> backgroundColor = Color.parseColor("#172233")
            Mode.BACKDROP -> backgroundColor = Color.parseColor("#111A26")
            Mode.COVER -> backgroundColor = Color.parseColor("#172233")
        }
        if (!hasAttrs) aspectRatio = 0f
    }

    fun setMode(newMode: Mode) {
        mode = newMode
        backgroundColor = when (mode) {
            Mode.LOGO -> Color.parseColor("#162131")
            Mode.POSTER -> Color.parseColor("#172233")
            Mode.BACKDROP -> Color.parseColor("#111A26")
            Mode.COVER -> Color.parseColor("#172233")
        }
        invalidate()
    }

    /** Binds a remote image URL with an accessible fallback label (initials are derived from it). */
    fun setSource(url: String?, fallbackName: String) {
        val cleanUrl = url?.trim().orEmpty()
        val label = fallbackName.trim().ifEmpty { "TV" }
        fallbackText = Fmt.initials(label)
        fallbackColor = fallbackPalette[(label.hashCode() and 0x7fffffff) % fallbackPalette.size]
        contentDescription = label
        if (cleanUrl == currentUrl && bitmap != null) return
        currentUrl = cleanUrl
        bitmap = null
        loadJob?.cancel()
        loadJob = null
        invalidate()
        if (cleanUrl.isNotEmpty()) startLoad()
    }

    private fun targetWidthPx(): Int {
        if (width > 0) return width
        return when (mode) {
            Mode.LOGO -> (96 * resources.displayMetrics.density).toInt().coerceAtLeast(96)
            Mode.POSTER -> (220 * resources.displayMetrics.density).toInt().coerceAtLeast(320)
            Mode.BACKDROP -> (360 * resources.displayMetrics.density).toInt().coerceAtLeast(480)
            Mode.COVER -> (72 * resources.displayMetrics.density).toInt().coerceAtLeast(112)
        }
    }

    private fun startLoad() {
        val url = currentUrl
        if (url.isEmpty()) return
        val targetW = targetWidthPx().coerceAtMost(1100)
        val peeked = ImageLoader.peek(url, targetW, mode == Mode.LOGO)
        if (peeked != null) {
            bitmap = peeked
            invalidate()
            return
        }
        loadJob = ImageLoader.load(url, targetW, mode == Mode.LOGO) { bmp ->
            if (currentUrl == url) {
                bitmap = bmp
                invalidate()
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (bitmap == null && currentUrl.isNotEmpty() && (loadJob == null || loadJob?.isActive == false)) {
            startLoad()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        loadJob?.cancel()
        loadJob = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (aspectRatio > 0f && width > 0 && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) {
            val height = (width / aspectRatio).toInt()
            setMeasuredDimension(width, height)
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = radius.coerceAtMost(minOf(w, h) / 2f)
        canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW)
        canvas.clipPath(clipPath)
        canvas.drawColor(backgroundColor)

        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            srcRect.set(0, 0, bmp.width, bmp.height)
            when (mode) {
                Mode.LOGO -> {
                    val pad = minOf(w, h) * 0.12f
                    val availW = w - pad * 2
                    val availH = h - pad * 2
                    val scale = minOf(availW / bmp.width, availH / bmp.height)
                    val dw = bmp.width * scale
                    val dh = bmp.height * scale
                    dstRect.set((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f)
                    canvas.drawBitmap(bmp, srcRect, dstRect, paint)
                }
                else -> {
                    val srcAspect = bmp.width.toFloat() / bmp.height
                    val dstAspect = w / h
                    if (srcAspect > dstAspect) {
                        // source wider: crop left/right
                        val newW = (bmp.height * dstAspect).toInt().coerceAtLeast(1)
                        val left = (bmp.width - newW) / 2
                        srcRect.set(left, 0, left + newW, bmp.height)
                    } else {
                        val newH = (bmp.width / dstAspect).toInt().coerceAtLeast(1)
                        val top = (bmp.height - newH) / 2
                        srcRect.set(0, top, bmp.width, top + newH)
                    }
                    dstRect.set(0f, 0f, w, h)
                    canvas.drawBitmap(bmp, srcRect, dstRect, paint)
                }
            }
        } else {
            textPaint.color = fallbackColor
            textPaint.textSize = minOf(w, h) * (if (mode == Mode.LOGO) 0.34f else 0.30f)
            val baseline = h / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(fallbackText, w / 2f, baseline, textPaint)
        }
        canvas.restore()
    }

    companion object {
        private val fallbackPalette = intArrayOf(
            Color.parseColor("#5EEAD4"),
            Color.parseColor("#93C5FD"),
            Color.parseColor("#FDE68A"),
            Color.parseColor("#F9A8D4"),
            Color.parseColor("#C4B5FD"),
            Color.parseColor("#86EFAC"),
            Color.parseColor("#FDBA74"),
        )
    }
}

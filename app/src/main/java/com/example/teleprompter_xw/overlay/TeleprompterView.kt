package com.example.teleprompter_xw.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Choreographer
import android.view.View

/**
 * 悬浮提词渲染 View：Canvas 自绘匀速滚动文本，Choreographer 帧同步保证流畅。
 * 文本自上而下滚动，黄色读行标记固定在视区上方 22% 处。
 */
class TeleprompterView(context: Context) : View(context) {

    companion object {
        /** 黄色标记线（与薛哥字幕重点色一致） */
        private const val MARKER_COLOR = 0xFFFFD400.toInt()
        /** 速度档位范围 */
        private const val SPEED_MIN = 0.25f
        private const val SPEED_MAX = 4f
        private const val SPEED_STEP = 0.25f
    }

    /** 滚动到底结束时回调（用于呼出工具栏） */
    var onFinished: (() -> Unit)? = null

    /** 滚动速度倍率，1.0 = 基准速度（每秒约 1 行，适合口播跟读） */
    var speedMultiplier = 1f
        private set

    var isRunning = false
        private set

    private val density = resources.displayMetrics.density

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(20f)
        setShadowLayer(6f, 0f, 3f, 0x88000000.toInt())
    }
    private val markerLinePaint = Paint().apply {
        color = MARKER_COLOR
        strokeWidth = 2f * density
    }
    private val markerArrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MARKER_COLOR
    }

    private var layout: StaticLayout? = null
    private var pendingText: String = ""
    private var lineSpacingFactor = 0.35f
    private var markerFraction = 0.22f
    private var scrollPx = 0f
    private var lastFrameNs = 0L
    private var finished = false

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private val baseSpeedPxPerSec: Float
        get() = textPaint.textSize * 1.0f * speedMultiplier

    private val markerY: Float
        get() = height * markerFraction

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (isRunning) {
                val last = lastFrameNs
                lastFrameNs = frameTimeNanos
                if (last > 0L) {
                    val dt = (frameTimeNanos - last) / 1_000_000_000f
                    scrollPx += baseSpeedPxPerSec * dt
                    val l = layout
                    if (l != null && scrollPx - markerY >= l.height) {
                        scrollPx = markerY + l.height
                        finished = true
                        pause()
                        onFinished?.invoke()
                    }
                    invalidate()
                }
            } else {
                lastFrameNs = 0L
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    fun setText(text: String) {
        pendingText = text
        scrollPx = 0f
        finished = false
        rebuildLayout()
        invalidate()
    }

    private fun rebuildLayout() {
        val width = width - paddingLeft - paddingRight
        layout = if (pendingText.isBlank() || width <= 0) null else StaticLayout.Builder
            .obtain(pendingText, 0, pendingText.length, textPaint, width)
            .setLineSpacing(lineSpacingFactor * textPaint.textSize, 1f)
            .build()
    }

    /** 应用悬浮窗配置（字号/行距/读行位置），保留当前滚动进度 */
    fun applyConfig(fontSizeSp: Float, lineSpacing: Float, marker: Float) {
        textPaint.textSize = sp(fontSizeSp)
        lineSpacingFactor = lineSpacing
        markerFraction = marker.coerceIn(0.05f, 0.8f)
        rebuildLayout()
        invalidate()
    }

    fun speedUp() { speedMultiplier = (speedMultiplier + SPEED_STEP).coerceAtMost(SPEED_MAX) }
    fun speedDown() { speedMultiplier = (speedMultiplier - SPEED_STEP).coerceAtLeast(SPEED_MIN) }

    /** 直接设置速度倍率（用于应用配置里的默认速度） */
    fun setSpeed(multiplier: Float) {
        speedMultiplier = multiplier.coerceIn(SPEED_MIN, SPEED_MAX)
    }

    /** 内容区手动拖拽：手指上滑 = 文字前进，下滑 = 回退 */
    fun scrubBy(deltaPx: Float) {
        val l = layout ?: return
        val maxScroll = l.height + markerY
        scrollPx = (scrollPx + deltaPx).coerceIn(0f, maxScroll)
        if (finished) finished = false
        invalidate()
    }

    fun play() {
        if (finished) { scrollPx = 0f; finished = false }
        isRunning = true
        lastFrameNs = 0L
    }

    fun pause() { isRunning = false }

    fun togglePlay() {
        if (isRunning) pause() else play()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 尺寸变化后按新宽度重排版（含首次测量前 setText 的场景）
        rebuildLayout()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = layout ?: run {
            return
        }
        val my = markerY
        // 黄色读行标记
        canvas.drawLine(0f, my, width.toFloat(), my, markerLinePaint)
        val arrow = Path().apply {
            moveTo(width - 14f * density, my - 6f * density)
            lineTo(width - 4f * density, my)
            lineTo(width - 14f * density, my + 6f * density)
            close()
        }
        canvas.drawPath(arrow, markerArrowPaint)
        // 滚动文本
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), my - scrollPx)
        l.draw(canvas)
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }
}

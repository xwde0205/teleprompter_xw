package com.example.teleprompter_xw.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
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
        /** 右侧拖拽手柄尺寸（dp）：贴牢右缘的竖向胶囊 */
        private const val HANDLE_W_DP = 22f
        private const val HANDLE_H_DP = 52f
        /** 速度档位上限（0–200，默认 10） */
        private const val SPEED_LEVEL_MAX = 200f
        /** 速度基准系数：100 档 ≈ 每秒 0.7 行，适合口播跟读 */
        private const val BASE_SPEED_FACTOR = 0.7f
    }

    /** 滚动到底结束时回调（用于呼出工具栏） */
    var onFinished: (() -> Unit)? = null

    /** 从头到尾完整滚过一遍的回调（自动滚完或手动拖到底都算，一次文稿只触发一次） */
    var onScrollCompleted: (() -> Unit)? = null

    /** 滚动速度档位（0–200，默认 100；100 档 ≈ 每秒 0.7 行） */
    var speedLevel = 100f
        private set

    var isRunning = false
        private set

    /** 是否已滚动到底（滚完或手动拖到底） */
    val isFinished: Boolean
        get() = finished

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
    /** 右侧拖拽手柄：半透明胶囊底 + 黄色描边 + 黄色横纹拖拽纹路 */
    private val handleFillPaint = Paint().apply {
        color = 0x2E101010
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MARKER_COLOR
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val handleGripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MARKER_COLOR
    }

    private var layout: StaticLayout? = null
    private var pendingText: String = ""
    private var lineSpacingFactor = 0.35f
    private var markerFraction = 0.22f
    private var mirrorHorizontal = false
    private var textCentered = false
    private var edgeFade = false
    private val fadeMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private var fadeMaskHeight = -1
    private val handlePath = Path()
    private val handleRect = RectF()
    private val handleRadii = FloatArray(8)
    private val gripRect = RectF()
    private var scrollPx = 0f
    private var lastFrameNs = 0L
    private var finished = false
    private var scrollCompletedNotified = false

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private val baseSpeedPxPerSec: Float
        get() = textPaint.textSize * BASE_SPEED_FACTOR * (speedLevel / 100f)

    private val markerY: Float
        get() = height * markerFraction

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            // 不滚动或已脱离窗口时停止自我 repost：省电，窗口 GONE 也不空转；play() 时重新挂回
            if (!isRunning || !isAttachedToWindow) {
                callbackScheduled = false
                lastFrameNs = 0L
                return
            }
            val last = lastFrameNs
            lastFrameNs = frameTimeNanos
            if (last > 0L) {
                val dt = (frameTimeNanos - last) / 1_000_000_000f
                scrollPx += baseSpeedPxPerSec * dt
                val l = layout
                if (l != null && scrollPx - markerY >= l.height) {
                    scrollPx = markerY + l.height
                    finished = true
                    notifyScrollCompleted()
                    pause()
                    onFinished?.invoke()
                }
                invalidate()
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** 帧回调是否已挂在 Choreographer 上（防止 play/pause 快速切换导致重复挂载） */
    private var callbackScheduled = false

    init {
        // 不再常驻挂帧回调：静止时不占用每一帧，play() 时才挂回
    }

    fun setText(text: String) {
        pendingText = text
        scrollPx = 0f
        finished = false
        scrollCompletedNotified = false
        rebuildLayout()
        invalidate()
    }

    /** 滚动进度到达末尾时通知（只通知一次） */
    private fun notifyScrollCompleted() {
        if (!scrollCompletedNotified) {
            scrollCompletedNotified = true
            onScrollCompleted?.invoke()
        }
    }

    private fun rebuildLayout() {
        val availW = width - paddingLeft - paddingRight
        val align = if (textCentered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL
        layout = if (pendingText.isBlank() || availW <= 0) null else StaticLayout.Builder
            .obtain(pendingText, 0, pendingText.length, textPaint, availW)
            .setAlignment(align)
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

    /** 设置文稿文字颜色（来自配置 textColor），实时生效 */
    fun setTextColor(color: Int) {
        textPaint.color = color
        invalidate()
    }

    /** 设置文稿文字是否加粗，实时生效 */
    fun setTextBold(bold: Boolean) {
        val tf = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        if (textPaint.typeface != tf) {
            textPaint.typeface = tf
            rebuildLayout()
            invalidate()
        }
    }

    /** 设置水平镜像翻转（配合分光镜提词架），实时生效 */
    fun setMirrorHorizontal(mirror: Boolean) {
        if (mirrorHorizontal != mirror) {
            mirrorHorizontal = mirror
            invalidate()
        }
    }

    /** 设置文稿文本是否居中对齐，实时生效 */
    fun setTextCentered(centered: Boolean) {
        if (textCentered != centered) {
            textCentered = centered
            rebuildLayout()
            invalidate()
        }
    }

    /** 设置上下边缘渐变淡出（聚焦当前读行区），实时生效 */
    fun setEdgeFade(enabled: Boolean) {
        if (edgeFade != enabled) {
            edgeFade = enabled
            invalidate()
        }
    }

    /** 直接设置速度档位（0–200，来自配置里的默认速度） */
    fun setSpeed(level: Float) {
        speedLevel = level.coerceIn(0f, SPEED_LEVEL_MAX)
    }

    /** 当前文稿内容（供设置面板的速度预览复用） */
    fun currentText(): String = pendingText

    /** 内容区手动拖拽：手指上滑 = 文字前进，下滑 = 回退 */
    fun scrubBy(deltaPx: Float) {
        val l = layout ?: return
        val maxScroll = l.height + markerY
        scrollPx = (scrollPx + deltaPx).coerceIn(0f, maxScroll)
        if (finished) finished = false
        // 手动拖到底也算完整滚动一次
        if (scrollPx >= maxScroll) notifyScrollCompleted()
        invalidate()
    }

    /** 当前滚动进度比例（0–1，相对「全文高度 + 读行偏移」），供断点续播与时长估算使用 */
    fun progressFraction(): Float {
        val l = layout ?: return 0f
        val maxScroll = l.height + markerY
        if (maxScroll <= 0f) return 0f
        return (scrollPx / maxScroll).coerceIn(0f, 1f)
    }

    /** 直接跳到指定进度比例（0–1），用于「继续上次位置」 */
    fun seekToFraction(fraction: Float) {
        val l = layout ?: return
        val maxScroll = l.height + markerY
        scrollPx = fraction.coerceIn(0f, 1f) * maxScroll
        if (finished) finished = false
        if (scrollPx >= maxScroll) notifyScrollCompleted()
        invalidate()
    }

    fun play() {
        if (finished) { scrollPx = 0f; finished = false }
        if (!isRunning) {
            isRunning = true
            lastFrameNs = 0L
            if (!callbackScheduled) {
                callbackScheduled = true
                Choreographer.getInstance().postFrameCallback(frameCallback)
            }
        }
    }

    fun pause() { isRunning = false }

    /** 回到滚动起点：暂停 + 进度归零 + 清除完成态（下一次完整滚动会重新打完成标记） */
    fun resetToStart() {
        pause()
        scrollPx = 0f
        finished = false
        scrollCompletedNotified = false
        invalidate()
    }

    fun togglePlay() {
        if (isRunning) pause() else play()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // StaticLayout 仅依赖可用宽度；高度变化时跳过重排，降低实时缩放开销
        if (w != oldw || (layout == null && pendingText.isNotBlank())) {
            rebuildLayout()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = layout ?: run {
            return
        }
        val my = markerY
        // 黄色读行标记
        canvas.drawLine(0f, my, width.toFloat(), my, markerLinePaint)
        drawDragHandle(canvas, my)
        // 滚动文本（支持水平镜像与上下边缘渐变淡出）
        if (edgeFade && height > 0) {
            if (fadeMaskHeight != height) {
                fadeMaskHeight = height
                fadeMaskPaint.shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(0x00000000, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x00000000),
                    floatArrayOf(0f, 0.16f, 0.78f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
            canvas.save()
            if (mirrorHorizontal) {
                canvas.scale(-1f, 1f, width / 2f, 0f)
            }
            canvas.translate(paddingLeft.toFloat(), my - scrollPx)
            l.draw(canvas)
            canvas.restore()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fadeMaskPaint)
            canvas.restoreToCount(layer)
        } else {
            canvas.save()
            if (mirrorHorizontal) {
                canvas.scale(-1f, 1f, width / 2f, 0f)
            }
            canvas.translate(paddingLeft.toFloat(), my - scrollPx)
            l.draw(canvas)
            canvas.restore()
        }
    }

    /** 贴牢右缘的拖拽手柄：竖向胶囊（右缘两角为直角），内画三条黄色横纹表示可上下拖 */
    private fun drawDragHandle(canvas: Canvas, my: Float) {
        val handleW = HANDLE_W_DP * density
        val handleH = HANDLE_H_DP * density
        val left = width - handleW
        val top = my - handleH / 2f
        val r = 10f * density
        handleRadii[0] = r
        handleRadii[1] = r
        handleRadii[2] = 0f
        handleRadii[3] = 0f
        handleRadii[4] = 0f
        handleRadii[5] = 0f
        handleRadii[6] = r
        handleRadii[7] = r
        handleRect.set(left, top, width.toFloat(), top + handleH)
        handlePath.rewind()
        handlePath.addRoundRect(handleRect, handleRadii, Path.Direction.CW)
        canvas.drawPath(handlePath, handleFillPaint)
        canvas.drawPath(handlePath, handleStrokePaint)
        // 三条横纹：拖拽纹路
        val barW = 10f * density
        val barH = 2f * density
        val gap = 4.5f * density
        val cx = left + handleW / 2f
        for (i in -1..1) {
            val by = my + i * (barH + gap)
            gripRect.set(cx - barW / 2f, by - barH / 2f, cx + barW / 2f, by + barH / 2f)
            canvas.drawRoundRect(gripRect, barH, barH, handleGripPaint)
        }
    }

    /** 判断本地坐标是否落在右侧拖拽手柄热区（四周略放宽，方便手指按住） */
    fun isOnDragHandle(x: Float, y: Float): Boolean {
        val expand = 12f * density
        val handleW = HANDLE_W_DP * density
        val handleH = HANDLE_H_DP * density
        val my = markerY
        return x >= width - handleW - expand / 2f &&
            y >= my - handleH / 2f - expand &&
            y <= my + handleH / 2f + expand
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        callbackScheduled = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }
}

package com.example.teleprompter_xw.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Choreographer
import android.view.View

/**
 * 速度预览小窗：Canvas 自绘循环滚动文本，速度公式与 TeleprompterView 完全一致。
 * 悬浮窗设置面板与 App 内设置页共用——拖动速度滑杆时实时滚动，让用户直观感受手感。
 * 圆角底色由宿主容器负责（悬浮窗用 GradientDrawable，Compose 用 clip+background）。
 */
class SpeedPreviewView(context: Context) : View(context) {

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(20f)
        setShadowLayer(6f, 0f, 3f, 0x88000000.toInt())
    }
    private var layout: StaticLayout? = null
    private var pendingText: String = ""
    private var lineSpacingFactor = 0.35f
    private var speedLevel = 100f
    private var scrollPx = 0f
    private var lastFrameNs = 0L
    private var callbackScheduled = false
    /** 排版参数变化后置 true，下一帧重建 StaticLayout（不清滚动进度） */
    private var needsRebuild = true

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    /** 与 TeleprompterView 同款：100 档 ≈ 每秒 0.7 行 */
    private val baseSpeedPxPerSec: Float
        get() = textPaint.textSize * 0.7f * (speedLevel / 100f)

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (visibility != View.VISIBLE || !isAttachedToWindow) {
                callbackScheduled = false
                lastFrameNs = 0L
                return
            }
            if (needsRebuild) rebuild()
            val l = layout
            if (l != null && l.height > 0) {
                val last = lastFrameNs
                lastFrameNs = frameTimeNanos
                if (last > 0L) {
                    val dt = (frameTimeNanos - last) / 1_000_000_000f
                    scrollPx += baseSpeedPxPerSec * dt
                    if (scrollPx >= l.height) scrollPx %= l.height
                    invalidate()
                }
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun startLoop() {
        if (!callbackScheduled && isAttachedToWindow && visibility == View.VISIBLE) {
            callbackScheduled = true
            lastFrameNs = 0L
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private fun stopLoop() {
        callbackScheduled = false
        lastFrameNs = 0L
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    /** 更新预览参数（档位/字号/行距/文本）。只更新速度时不重建排版、不清进度，
     *  保证拖动滑杆期间文字持续滚动，让用户实时感受速度变化 */
    fun update(level: Float, fontSizeSp: Float, lineSpacing: Float, text: String) {
        speedLevel = level.coerceIn(0f, 200f)
        val newText = text.take(600)
        val newSize = sp(fontSizeSp)
        if (newText != pendingText) {
            pendingText = newText
            scrollPx = 0f
            needsRebuild = true
        } else if (newSize != textPaint.textSize || lineSpacing != lineSpacingFactor) {
            textPaint.textSize = newSize
            lineSpacingFactor = lineSpacing
            needsRebuild = true
        }
        startLoop()
        invalidate()
    }

    private fun rebuild() {
        val w = width - paddingLeft - paddingRight
        layout = if (pendingText.isBlank() || w <= 0) null else StaticLayout.Builder
            .obtain(pendingText, 0, pendingText.length, textPaint, w)
            .setLineSpacing(lineSpacingFactor * textPaint.textSize, 1f)
            .build()
        needsRebuild = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        needsRebuild = true
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (needsRebuild) rebuild()
        val l = layout ?: return
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        // 无缝循环：画两份首尾相接的文本
        canvas.translate(0f, -scrollPx)
        l.draw(canvas)
        canvas.translate(0f, l.height.toFloat())
        l.draw(canvas)
        canvas.restore()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startLoop()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == View.VISIBLE) startLoop() else stopLoop()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }
}

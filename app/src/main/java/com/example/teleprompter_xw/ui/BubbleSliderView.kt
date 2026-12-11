package com.example.teleprompter_xw.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.util.TypedValue
import android.view.View

/**
 * 共享自定义滑杆：粗胶囊轨道内嵌一个比轨道矮一号的拖拽按钮（胶囊），
 * 数值直接显示在按钮内部，随按钮一起移动。
 * 悬浮窗设置面板与 App 内设置页共用，保证两处外观完全一致。
 * 品牌黄描边按钮，轨道深灰，按钮内黄色文字。
 */
class BubbleSliderView @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density

    private var min = 0f
    private var max = 1f
    private var steps = 0
    private var value = 0f

    /** 数值格式化（按钮内文字） */
    var format: ((Float) -> String)? = null
    /** 拖动中持续回调（已按步进取整） */
    var onValueChanged: ((Float) -> Unit)? = null
    /** 开始按下滑杆 */
    var onDraggingStarted: (() -> Unit)? = null
    /** 松手结束拖动 */
    var onDraggingFinished: (() -> Unit)? = null

    // ---------- 尺寸 ----------
    /** 粗胶囊轨道高度 */
    private val trackH = 36f * density
    /** 按钮比轨道上下各小 2px（按钮高度 = 轨道高度 - 4px） */
    private val thumbInset = 2f
    private val thumbMinW = 40f * density
    private val thumbPadH = 14f * density
    private val textSp = 12f

    // ---------- 画笔 ----------
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    /** 按钮左侧活跃段：淡淡的品版黄（10% 透明度），延伸到按钮中心 */
    private val activeTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x1AFFD400  // 10% 透明度品牌黄
    }
    /** 拖拽按钮：灰色实心底 + 黄色描边（与首页"悬浮提词"按钮同款风格） */
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF3A3B42.toInt()
        style = Paint.Style.FILL
    }
    private val thumbStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD400.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val thumbTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD400.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSp, resources.displayMetrics)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    /** 轨道内的最小/最大范围值（灰字，靠左右两端） */
    private val rangeMinPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)
        textAlign = Paint.Align.LEFT
    }
    private val rangeMaxPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)
        textAlign = Paint.Align.RIGHT
    }
    /** 范围值与轨道边缘的间距 */
    private val rangePadX = 6f * density
    private val trackRect = RectF()
    private val activeTrackRect = RectF()
    private val thumbRect = RectF()

    /** 暗色/亮色主题（默认暗色：悬浮窗面板恒为暗色，App 内设置页由调用方按主题传入） */
    fun setDarkTheme(dark: Boolean) {
        applyThemeColors(dark)
        invalidate()
    }

    private fun applyThemeColors(dark: Boolean) {
        if (dark) {
            trackPaint.color = 0xFF2A2B31.toInt()
            rangeMinPaint.color = 0x8CFFFFFF.toInt()
            rangeMaxPaint.color = 0x8CFFFFFF.toInt()
            // 暗色：深灰实心 + 品牌黄描边黄字
            thumbPaint.color = 0xFF3A3B42.toInt()
            thumbStrokePaint.color = 0xFFFFD400.toInt()
            thumbTextPaint.color = 0xFFFFD400.toInt()
        } else {
            // 亮色：中性暖灰轨道（不带紫调）+ 深琥珀描边与文字（与亮色主题"悬浮提词"按钮同款语言）
            trackPaint.color = 0xFFE3E1DA.toInt()
            rangeMinPaint.color = 0x8C49454F.toInt()
            rangeMaxPaint.color = 0x8C49454F.toInt()
            // 亮色：白色实心 + 深琥珀描边与文字（与亮色主题"悬浮提词"按钮同款语言）
            thumbPaint.color = 0xFFFFFFFF.toInt()
            thumbStrokePaint.color = 0xFF7A6000.toInt()
            thumbTextPaint.color = 0xFF7A6000.toInt()
        }
    }

    init {
        applyThemeColors(true)
    }

    /** 设置取值范围与步进（外部配置变化时调用） */
    fun configure(min: Float, max: Float, steps: Int) {
        this.min = min
        this.max = max
        this.steps = steps
        value = snap(value)
        invalidate()
    }

    /** 外部刷新当前值（不触发回调，避免循环） */
    fun setValue(v: Float) {
        val snapped = snap(v)
        if (snapped != value) {
            value = snapped
            invalidate()
        }
    }

    fun getValue(): Float = value

    private fun snap(raw: Float): Float {
        val clamped = raw.coerceIn(min, max)
        if (steps <= 0) return clamped
        val step = (max - min) / steps
        return (min + Math.round((clamped - min) / step) * step).coerceIn(min, max)
    }

    private val thumbH: Float get() = trackH - thumbInset * 2f

    private fun thumbHalfW(): Float {
        val text = format?.invoke(value) ?: ""
        val textW = thumbTextPaint.measureText(text)
        return maxOf(thumbMinW, textW + thumbPadH * 2) / 2f
    }

    /** 按钮中心 x 的可移动范围（保证按钮整体留在轨道内部） */
    private fun thumbCenterLeft(): Float = paddingLeft + thumbHalfW()
    private fun thumbCenterRight(): Float = width - paddingRight - thumbHalfW()

    private fun valueToX(v: Float): Float =
        thumbCenterLeft() + (v - min) / (max - min) * (thumbCenterRight() - thumbCenterLeft())

    private fun xToValue(x: Float): Float {
        val t = ((x - thumbCenterLeft()) / (thumbCenterRight() - thumbCenterLeft())).coerceIn(0f, 1f)
        return min + t * (max - min)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = (paddingTop + trackH + paddingBottom).toInt()
        setMeasuredDimension(
            android.view.View.resolveSize(suggestedMinimumWidth, widthMeasureSpec), h
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val trackTop = paddingTop.toFloat()
        val trackBottom = trackTop + trackH
        val r = trackH / 2f
        val thumbX = valueToX(value)
        val halfW = thumbHalfW()
        val thumbH = thumbH
        val thumbTop = trackTop + thumbInset
        thumbRect.set(thumbX - halfW, thumbTop, thumbX + halfW, thumbTop + thumbH)
        // 轨道：深灰底 + 按钮左侧的活跃段
        trackRect.set(paddingLeft.toFloat(), trackTop, (width - paddingRight).toFloat(), trackBottom)
        canvas.drawRoundRect(trackRect, r, r, trackPaint)
        if (thumbX > paddingLeft) {
            // 活跃段右端画到按钮中心位置
            activeTrackRect.set(paddingLeft.toFloat(), trackTop, thumbX, trackBottom)
            canvas.drawRoundRect(activeTrackRect, r, r, activeTrackPaint)
        }
        // 轨道内左右两端的范围值（按钮为实心，直接盖在上层，无需隐藏逻辑）
        val rangeTextY = trackTop + trackH / 2f -
            (rangeMinPaint.descent() + rangeMinPaint.ascent()) / 2f
        val minText = format?.invoke(min) ?: ""
        val maxText = format?.invoke(max) ?: ""
        val trackLeft = paddingLeft.toFloat()
        val trackRight = (width - paddingRight).toFloat()
        canvas.drawText(minText, trackLeft + rangePadX, rangeTextY, rangeMinPaint)
        canvas.drawText(maxText, trackRight - rangePadX, rangeTextY, rangeMaxPaint)
        // 拖拽按钮（嵌在轨道内部，灰色实心 + 黄描边胶囊）
        val tr = thumbH / 2f
        canvas.drawRoundRect(thumbRect, tr, tr, thumbPaint)
        canvas.drawRoundRect(thumbRect, tr, tr, thumbStrokePaint)
        // 数值显示在按钮内部
        val textY = thumbTop + thumbH / 2f - (thumbTextPaint.descent() + thumbTextPaint.ascent()) / 2f
        canvas.drawText(format?.invoke(value) ?: "", thumbX, textY, thumbTextPaint)
    }

    private fun updateFromTouch(x: Float) {
        val newValue = snap(xToValue(x))
        if (newValue != value) {
            value = newValue
            invalidate()
            onValueChanged?.invoke(value)
        }
    }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                (parent as? android.view.ViewGroup)?.requestDisallowInterceptTouchEvent(true)
                onDraggingStarted?.invoke()
                updateFromTouch(event.x)
            }
            android.view.MotionEvent.ACTION_MOVE -> updateFromTouch(event.x)
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                onDraggingFinished?.invoke()
                if (event.actionMasked == android.view.MotionEvent.ACTION_UP) performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

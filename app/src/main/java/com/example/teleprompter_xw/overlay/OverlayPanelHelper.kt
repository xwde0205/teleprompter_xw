package com.example.teleprompter_xw.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.teleprompter_xw.ui.OverlayPalette
import kotlin.math.roundToInt

/** 构建悬浮面板通用标题栏（标题 + 右侧 ✕ 关闭按钮） */
internal fun buildOverlayPanelHeader(
    context: Context,
    title: String,
    palette: OverlayPalette,
    density: Float,
    onClose: () -> Unit
): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    addView(
        TextView(context).apply {
            text = title
            setTextColor(palette.textPrimary)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
        },
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    )
    addView(TextView(context).apply {
        text = "✕"
        setTextColor(palette.textPrimary)
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(
            (10 * density).toInt(), (4 * density).toInt(),
            (10 * density).toInt(), (4 * density).toInt()
        )
        setOnClickListener { onClose() }
    })
}

/** 独立浮窗通用圆角背景 */
internal fun overlayPanelBackground(palette: OverlayPalette, density: Float): GradientDrawable =
    GradientDrawable().apply {
        cornerRadius = 20f * density
        setColor(palette.panelBg)
        setStroke((1 * density).toInt().coerceAtLeast(1), palette.panelStroke)
    }

/** 浮窗列表项按压/选中态背景 */
internal fun overlayListItemBackground(
    palette: OverlayPalette,
    density: Float,
    isCurrent: Boolean
): StateListDrawable = StateListDrawable().apply {
    fun shape(color: Int) = GradientDrawable().apply {
        cornerRadius = 10f * density
        setColor(color)
    }
    addState(intArrayOf(android.R.attr.state_pressed), shape(palette.itemPressed))
    addState(intArrayOf(), shape(if (isCurrent) palette.currentItemBg else 0x00000000))
}

/** 独立浮窗通用顶栏拖拽：按住标题栏可整体拖动面板，内部按钮（如 ✕）点击不受影响 */
internal fun attachPanelHeaderDrag(
    context: Context,
    windowManager: WindowManager,
    header: View,
    panel: View,
    onMoved: () -> Unit = {}
) {
    var dragDownRawX = 0f
    var dragDownRawY = 0f
    var dragStartX = 0
    var dragStartY = 0
    header.setOnTouchListener { _, event ->
        val params = panel.layoutParams as? WindowManager.LayoutParams
            ?: return@setOnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragDownRawX = event.rawX
                dragDownRawY = event.rawY
                dragStartX = params.x
                dragStartY = params.y
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val metrics = context.resources.displayMetrics
                params.x = (dragStartX + (event.rawX - dragDownRawX)).roundToInt()
                    .coerceIn(0, (metrics.widthPixels - panel.width).coerceAtLeast(0))
                params.y = (dragStartY + (event.rawY - dragDownRawY)).roundToInt()
                    .coerceIn(0, (metrics.heightPixels - panel.height).coerceAtLeast(0))
                onMoved()
                windowManager.updateViewLayout(panel, params)
                true
            }
            else -> false
        }
    }
}

/** 可拖拽的工具栏容器：按住任意位置滑动即拦截为拖动，静止点击仍触发子按钮 */
internal class DragLinearLayout(context: Context) : LinearLayout(context) {

    private val slop = 8f * resources.displayMetrics.density
    private var downRawX = 0f
    private var downRawY = 0f
    private var dragging = false
    private var startParamX = 0
    private var startParamY = 0

    var paramsProvider: (() -> WindowManager.LayoutParams?)? = null
    var onMove: ((Int, Int) -> Unit)? = null

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                val p = paramsProvider?.invoke()
                startParamX = p?.x ?: 0
                startParamY = p?.y ?: 0
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!dragging && dx * dx + dy * dy > slop * slop) {
                    dragging = true
                }
                return dragging
            }
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                val p = paramsProvider?.invoke()
                startParamX = p?.x ?: 0
                startParamY = p?.y ?: 0
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!dragging && dx * dx + dy * dy > slop * slop) {
                    dragging = true
                }
                if (dragging) {
                    onMove?.invoke(
                        startParamX + dx.toInt(),
                        startParamY + dy.toInt()
                    )
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }
}

/** 播放三角形图标（配合黄色圆圈背景构成开始按钮） */
internal class TriangleView(context: Context, triangleColor: Int) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = triangleColor
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f
        path.rewind()
        path.moveTo(cx - r * 0.55f, cy - r * 0.8f)
        path.lineTo(cx - r * 0.55f, cy + r * 0.8f)
        path.lineTo(cx + r * 0.85f, cy)
        path.close()
        canvas.drawPath(path, paint)
    }
}

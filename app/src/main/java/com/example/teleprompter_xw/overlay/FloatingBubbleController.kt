package com.example.teleprompter_xw.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import com.example.teleprompter_xw.R
import com.example.teleprompter_xw.ui.OverlayPalette
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 贴边最小化悬浮球控制器：负责创建、拖动吸附到屏幕左右边缘，以及点击恢复主提词窗。
 */
internal class FloatingBubbleController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onRestore: () -> Unit
) {
    private var bubbleView: View? = null

    val isShowing: Boolean get() = bubbleView != null

    fun show(overlayParams: WindowManager.LayoutParams?, palette: OverlayPalette) {
        if (bubbleView != null) return
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        val bubbleSize = (48 * density).toInt()
        val centerX = if (overlayParams != null) {
            overlayParams.x + overlayParams.width / 2
        } else {
            metrics.widthPixels / 2
        }
        val snapLeft = centerX < metrics.widthPixels / 2
        val startX = if (snapLeft) {
            (8 * density).toInt()
        } else {
            (metrics.widthPixels - bubbleSize - (8 * density).toInt())
        }
        val startY = if (overlayParams != null) {
            (overlayParams.y + overlayParams.height / 2 - bubbleSize / 2)
                .coerceIn(0, (metrics.heightPixels - bubbleSize).coerceAtLeast(0))
        } else {
            (metrics.heightPixels * 0.4f).toInt()
        }

        val bubbleParams = WindowManager.LayoutParams(
            bubbleSize,
            bubbleSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
        }

        val bubble = TextView(context).apply {
            text = context.getString(R.string.bubble_badge)
            setTextColor(palette.accent)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.toolbarBg)
                setStroke((2 * density).toInt().coerceAtLeast(1), palette.accent)
            }
            contentDescription = context.getString(R.string.restore_overlay)
        }

        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startBX = 0
        var startBY = 0
        var dragged = false
        bubble.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startBX = bubbleParams.x
                    startBY = bubbleParams.y
                    dragged = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!dragged && (abs(dx) > slop || abs(dy) > slop)) {
                        dragged = true
                    }
                    if (dragged) {
                        val m = context.resources.displayMetrics
                        bubbleParams.x = (startBX + dx).roundToInt()
                            .coerceIn(0, (m.widthPixels - bubbleSize).coerceAtLeast(0))
                        bubbleParams.y = (startBY + dy).roundToInt()
                            .coerceIn(0, (m.heightPixels - bubbleSize).coerceAtLeast(0))
                        windowManager.updateViewLayout(bubble, bubbleParams)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragged) {
                        val m = context.resources.displayMetrics
                        val margin = (8 * density).toInt()
                        val toLeft = bubbleParams.x + bubbleSize / 2 < m.widthPixels / 2
                        bubbleParams.x = if (toLeft) {
                            margin
                        } else {
                            (m.widthPixels - bubbleSize - margin).coerceAtLeast(0)
                        }
                        windowManager.updateViewLayout(bubble, bubbleParams)
                    } else if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        onRestore()
                    }
                }
            }
            true
        }

        bubbleView = bubble
        windowManager.addView(bubble, bubbleParams)
    }

    fun remove() {
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
    }
}

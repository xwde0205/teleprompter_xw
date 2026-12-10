package com.example.teleprompter_xw.overlay

import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.min

/**
 * 悬浮窗实时拖拽缩放控制器。
 *
 * 原理：
 * 1. DOWN 时将外层 windowRoot 一次性预扩到当前方向最大可用边界，并通过 gravity 锚定对角（固定角）；
 * 2. MOVE 时仅更新内层 rotateBox 的布局尺寸与 translationX/Y，零 WMS 事务、零 Surface 重分配；
 * 3. UP/CANCEL 时恢复 TOP|START 语义并 removeView + addView 重建窗口以规避 HWUI 拉伸缓存问题。
 */
internal class OverlayResizeController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val overlayViewProvider: () -> FrameLayout?,
    private val rotateBoxProvider: () -> FrameLayout?,
    private val overlayParamsProvider: () -> WindowManager.LayoutParams?,
    private val rotationProvider: () -> Float,
    private val syncRotateBoxSize: () -> Unit,
    private val onResizeFinished: (width: Int, height: Int) -> Unit
) {

    private var fixedX = 0f
    private var fixedY = 0f
    private var grabDx = 0f
    private var grabDy = 0f
    private var resizing = false
    private var pendingW = 0
    private var pendingH = 0

    fun attach(handle: View) {
        handle.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> onDown(view, ev)
                MotionEvent.ACTION_MOVE -> onMove(ev)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onUp()
            }
            true
        }
    }

    private fun onDown(handle: View, ev: MotionEvent) {
        // 阻止工具栏拦截拖拽事件，把本次触摸留给缩放手柄
        (handle.parent as? ViewGroup)?.requestDisallowInterceptTouchEvent(true)
        // 先自愈历史参数污染（超界值曾被 WMS 静默 clamp，与真实几何脱节）
        normalizeWindowParams()
        val p = overlayParamsProvider() ?: return
        val metrics = context.resources.displayMetrics
        val rot = rotationProvider()

        val realLeft = p.x.toFloat()
        val realTop = (containingTop() + p.y).toFloat()
        val w0 = p.width
        val h0 = p.height

        // 活动角（手柄侧）与固定角（对角）的真实屏幕坐标，及锚定固定角的 gravity
        val ax: Float
        val ay: Float
        when (rot) {
            90f -> { ax = realLeft; ay = realTop + h0 }
            180f -> { ax = realLeft; ay = realTop }
            270f -> { ax = realLeft + w0; ay = realTop }
            else -> { ax = realLeft + w0; ay = realTop + h0 }
        }
        val gr: Int
        when (rot) {
            90f -> { fixedX = realLeft + w0; fixedY = realTop; gr = Gravity.TOP or Gravity.END }
            180f -> { fixedX = realLeft + w0; fixedY = realTop + h0; gr = Gravity.BOTTOM or Gravity.END }
            270f -> { fixedX = realLeft; fixedY = realTop + h0; gr = Gravity.BOTTOM or Gravity.START }
            else -> { fixedX = realLeft; fixedY = realTop; gr = Gravity.TOP or Gravity.START }
        }

        // 记录手指与活动角的抓取偏移，拖动起点不跳变；固定角整个拖动期间不动
        grabDx = ev.rawX - ax
        grabDy = ev.rawY - ay

        p.gravity = gr
        p.x = if ((gr and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT) {
            (metrics.widthPixels - fixedX).toInt()
        } else {
            realLeft.toInt()
        }
        if ((gr and Gravity.VERTICAL_GRAVITY_MASK) == Gravity.BOTTOM) {
            p.y = containingBottom() - fixedY.toInt()
        }

        resizing = true
        val (wMax, hMax) = resizeBounds()
        val root = overlayViewProvider()
        if (root != null && (wMax > p.width || hMax > p.height)) {
            p.width = wMax
            p.height = hMax
            windowManager.updateViewLayout(root, p)
        }
        // 初始保持拖拽起点视觉足迹，贴固定角侧，零跳变
        positionRotateBoxForDrag(w0, h0, p.width, p.height)
        pendingW = w0
        pendingH = h0
    }

    private fun onMove(ev: MotionEvent) {
        if (!resizing) return
        val (w, h) = clampTarget(ev.rawX - grabDx, ev.rawY - grabDy)
        if (w != pendingW || h != pendingH) {
            pendingW = w
            pendingH = h
            val p = overlayParamsProvider() ?: return
            positionRotateBoxForDrag(w, h, p.width, p.height)
        }
    }

    private fun onUp() {
        if (!resizing) return
        resizing = false
        val p = overlayParamsProvider() ?: return
        p.width = pendingW
        p.height = pendingH
        restoreTopStartGravity()
        rotateBoxProvider()?.let { box ->
            (box.layoutParams as? FrameLayout.LayoutParams)?.gravity = Gravity.CENTER
            box.translationX = 0f
            box.translationY = 0f
        }
        syncRotateBoxSize()
        // removeView + addView 重建 ViewRootImpl + Surface，避免缩小后 HWUI 仍按预扩尺寸渲染导致拉伸
        val root = overlayViewProvider()
        if (root != null) {
            windowManager.removeView(root)
            windowManager.addView(root, p)
        }
        onResizeFinished(p.width, p.height)
    }

    private fun containingTop(): Int = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.windowInsets
                .getInsets(WindowInsets.Type.statusBars()).top
        } else 0
    } catch (_: Exception) {
        0
    }

    private fun containingBottom(): Int {
        val metrics = context.resources.displayMetrics
        val nav = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                windowManager.currentWindowMetrics.windowInsets
                    .getInsets(WindowInsets.Type.navigationBars()).bottom
            } else 0
        } catch (_: Exception) {
            0
        }
        return metrics.heightPixels - nav
    }

    private fun windowLeft(p: WindowManager.LayoutParams): Float =
        when (p.gravity and Gravity.HORIZONTAL_GRAVITY_MASK) {
            Gravity.RIGHT -> (context.resources.displayMetrics.widthPixels - p.x - p.width).toFloat()
            else -> p.x.toFloat()
        }

    private fun windowTop(p: WindowManager.LayoutParams): Float =
        when (p.gravity and Gravity.VERTICAL_GRAVITY_MASK) {
            Gravity.BOTTOM -> (containingBottom() - p.y - p.height).toFloat()
            else -> (containingTop() + p.y).toFloat()
        }

    private fun normalizeWindowParams() {
        val p = overlayParamsProvider() ?: return
        val metrics = context.resources.displayMetrics
        val l = windowLeft(p)
        val t = windowTop(p)
        val maxL = (metrics.widthPixels - p.width).coerceAtLeast(0)
        val maxT = (containingBottom() - containingTop() - p.height).coerceAtLeast(0)
        val nl = l.toInt().coerceIn(0, maxL)
        val nt = t.toInt().coerceIn(0, maxT) - containingTop()
        if (p.gravity != (Gravity.TOP or Gravity.START) || nl != p.x || nt != p.y) {
            p.gravity = Gravity.TOP or Gravity.START
            p.x = nl
            p.y = nt
            overlayViewProvider()?.let { windowManager.updateViewLayout(it, p) }
        }
    }

    private fun restoreTopStartGravity() {
        val p = overlayParamsProvider() ?: return
        if (p.gravity == (Gravity.TOP or Gravity.START)) return
        val rot = rotationProvider()
        val l = when (rot) {
            90f, 180f -> fixedX - p.width
            else -> fixedX
        }
        val t = when (rot) {
            180f, 270f -> fixedY - p.height
            else -> fixedY
        }
        p.gravity = Gravity.TOP or Gravity.START
        p.x = l.toInt()
        p.y = (t - containingTop()).toInt()
    }

    private fun resizeBounds(): Pair<Int, Int> {
        val metrics = context.resources.displayMetrics
        val minW = (metrics.widthPixels * 0.45f).toInt()
        val maxW = metrics.widthPixels
        val minH = (metrics.heightPixels * 0.25f).toInt()
        val maxH = metrics.heightPixels
        val rot = rotationProvider()

        val wMax = when (rot) {
            90f, 180f -> min(maxW, fixedX.toInt())
            else -> min(maxW, (metrics.widthPixels - fixedX).toInt())
        }.coerceAtLeast(minW)
        val hMax = when (rot) {
            180f, 270f -> min(maxH, (fixedY - containingTop()).toInt())
            else -> min(maxH, (containingBottom() - fixedY).toInt())
        }.coerceAtLeast(minH)
        return wMax to hMax
    }

    private fun clampTarget(nx: Float, ny: Float): Pair<Int, Int> {
        val metrics = context.resources.displayMetrics
        val minW = (metrics.widthPixels * 0.45f).toInt()
        val minH = (metrics.heightPixels * 0.25f).toInt()
        val (wMax, hMax) = resizeBounds()
        val w = abs(nx - fixedX).toInt().coerceIn(minW, wMax)
        val h = abs(ny - fixedY).toInt().coerceIn(minH, hMax)
        return w to h
    }

    private fun positionRotateBoxForDrag(visW: Int, visH: Int, rootW: Int, rootH: Int) {
        val box = rotateBoxProvider() ?: return
        val lp = box.layoutParams as? FrameLayout.LayoutParams ?: return
        val rot = rotationProvider()
        val (lw, lh) = if (rot == 90f || rot == 270f) visH to visW else visW to visH
        lp.gravity = Gravity.TOP or Gravity.START
        lp.width = lw
        lp.height = lh
        val targetCenterX = when (rot) {
            90f, 180f -> rootW - visW / 2f
            else -> visW / 2f
        }
        val targetCenterY = when (rot) {
            180f, 270f -> rootH - visH / 2f
            else -> visH / 2f
        }
        box.translationX = targetCenterX - lw / 2f
        box.translationY = targetCenterY - lh / 2f
        box.requestLayout()
    }
}

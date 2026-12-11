package com.example.teleprompter_xw.ui

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.example.teleprompter_xw.R
import com.example.teleprompter_xw.data.OverlayConfig
import com.example.teleprompter_xw.overlay.RemoteKeyAccessibilityService
import kotlin.math.roundToInt

/**
 * 提词器设置核心内容视图（App 内设置页与悬浮窗设置面板共用同一份实现）。
 *
 * 包含「滚动控制」与「显示排版」两页（滚动控制在前）：
 * - 第 1 页：口播语速/开始倒计时/滚动速度滑杆 + 速度实时预览 + 蓝牙遥控开关
 * - 第 2 页：字号/行距/背景不透明度/读行位置滑杆 + 文字颜色 + 加粗/居中/边缘渐变/水平镜像开关
 */
class OverlaySettingsContentView(
    context: Context,
    private var isLightUi: Boolean,
    initialConfig: OverlayConfig,
    private val previewTextProvider: () -> String = { context.getString(R.string.speed_preview_sample) },
    private val onConfigChange: ((OverlayConfig) -> OverlayConfig) -> Unit,
    private val onTabChanged: ((Int) -> Unit)? = null,
    private val onPreviewVisibilityChanged: (() -> Unit)? = null
) : LinearLayout(context) {

    companion object {
        private const val SPEED_PREVIEW_HEIGHT_DP = 96
        private const val SPEED_PREVIEW_HIDE_DELAY_MS = 3000L
    }

    private val density = resources.displayMetrics.density
    private val hideHandler = Handler(Looper.getMainLooper())
    private val palette = OverlayPalette(isLightUi)
    private var currentConfig: OverlayConfig = initialConfig
    private var activeTab = 0
    private var suppressCallbacks = false

    private val uiAccent: Int get() = palette.accent
    private val uiTextPrimary: Int get() = palette.textPrimary
    private val uiTextSecondary: Int get() = palette.textSecondary
    private val uiPanelStroke: Int get() = palette.panelStroke
    private val uiIconBtnBg: Int get() = palette.iconBtnBg
    private val uiCurrentItemBg: Int get() = palette.currentItemBg
    private val uiSwitchThumbOff: Int get() = palette.switchThumbOff

    private lateinit var tabDisplayBtn: TextView
    private lateinit var tabControlBtn: TextView
    private val displayPage: LinearLayout
    private val controlPage: LinearLayout
    private val speedPreview: FrameLayout
    private val previewView: SpeedPreviewView
    private val sliderBindings = mutableListOf<Pair<OverlaySettingSpec, BubbleSliderView>>()
    private val swatchViews = mutableListOf<View>()
    private val switchBindings = mutableListOf<Pair<Switch, (OverlayConfig) -> Boolean>>()

    private val hidePreviewRunnable = Runnable {
        speedPreview.visibility = View.GONE
    }

    init {
        orientation = VERTICAL

        speedPreview = FrameLayout(context).apply {
            visibility = View.GONE
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = 10f * density
                setColor(0xFF1F1F1F.toInt())
            }
        }
        previewView = SpeedPreviewView(context)
        speedPreview.addView(
            previewView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (SPEED_PREVIEW_HEIGHT_DP * density).toInt()
            )
        )

        val tabBar = buildTabBar()
        addView(
            tabBar,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (4 * density).toInt()
            }
        )

        displayPage = buildDisplayPage(initialConfig)
        controlPage = buildControlPage(initialConfig)
        addView(displayPage, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(controlPage, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        selectTab(0, notify = false)
    }

    fun bind(config: OverlayConfig) {
        currentConfig = config
        suppressCallbacks = true
        try {
            sliderBindings.forEach { (spec, slider) ->
                slider.setValue(spec.valueOf(config))
            }
            refreshSwatches(config.textColor)
            switchBindings.forEach { (sw, getter) ->
                val checked = getter(config)
                if (sw.isChecked != checked) sw.isChecked = checked
            }
        } finally {
            suppressCallbacks = false
        }
    }

    fun release() {
        hideHandler.removeCallbacks(hidePreviewRunnable)
    }

    private fun buildTabBar(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding((3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 12f * density
                setColor(uiIconBtnBg)
            }
            fun tabView(labelRes: Int, index: Int): TextView = TextView(context).apply {
                text = context.getString(labelRes)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(0, (7 * density).toInt(), 0, (7 * density).toInt())
                setOnClickListener { if (activeTab != index) selectTab(index, notify = true) }
            }
            tabControlBtn = tabView(R.string.settings_tab_control, 0)
            tabDisplayBtn = tabView(R.string.settings_tab_display, 1)
            addView(tabControlBtn, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(tabDisplayBtn, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun styleTab(btn: TextView, selected: Boolean) {
        btn.setTextColor(if (selected) uiAccent else uiTextSecondary)
        btn.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        btn.background = if (selected) {
            GradientDrawable().apply {
                cornerRadius = 10f * density
                setColor(uiCurrentItemBg)
                setStroke((1 * density).toInt().coerceAtLeast(1), uiAccent)
            }
        } else null
    }

    private fun selectTab(index: Int, notify: Boolean) {
        activeTab = index
        // 页签顺序：0 = 滚动控制，1 = 显示排版（速度预览挂在控制页，切走时隐藏）
        controlPage.visibility = if (index == 0) View.VISIBLE else View.GONE
        displayPage.visibility = if (index == 1) View.VISIBLE else View.GONE
        if (index == 1) speedPreview.visibility = View.GONE
        styleTab(tabControlBtn, index == 0)
        styleTab(tabDisplayBtn, index == 1)
        if (notify) onTabChanged?.invoke(index)
    }

    private fun buildDisplayPage(c: OverlayConfig): LinearLayout {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            addSpecGrid(this, OverlaySettingSpecs.displaySpecs, c)

            OverlaySettingSpecs.textColorPresets.forEach { preset ->
                swatchViews += View(context).apply {
                    tag = preset
                    layoutParams = LayoutParams((26 * density).toInt(), (26 * density).toInt()).apply {
                        marginEnd = (12 * density).toInt()
                    }
                    setOnClickListener {
                        refreshSwatches(preset)
                        onConfigChange { it.copy(textColor = preset) }
                    }
                }
            }
            refreshSwatches(c.textColor)

            val colorRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = context.getString(R.string.label_text_color)
                    setTextColor(uiTextPrimary)
                    textSize = 13f
                }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                swatchViews.forEach { addView(it) }
            }
            addView(
                colorRow,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (14 * density).toInt()
                }
            )

            addSwitchRow(this, R.string.label_text_bold, { it.textBold }) { checked ->
                onConfigChange { it.copy(textBold = checked) }
            }
            addSwitchRow(this, R.string.label_text_centered, { it.textCentered }) { checked ->
                onConfigChange { it.copy(textCentered = checked) }
            }
            addSwitchRow(this, R.string.label_edge_fade, { it.edgeFade }) { checked ->
                onConfigChange { it.copy(edgeFade = checked) }
            }
            addSwitchRow(this, R.string.label_mirror_horizontal, { it.mirrorHorizontal }) { checked ->
                onConfigChange { it.copy(mirrorHorizontal = checked) }
            }
        }
    }

    private fun buildControlPage(c: OverlayConfig): LinearLayout {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            addSpecGrid(this, OverlaySettingSpecs.controlSpecs, c)
            addView(
                speedPreview,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (10 * density).toInt()
                }
            )
            addSwitchRow(this, R.string.label_remote_control, { it.remoteControlEnabled }) { checked ->
                if (checked) {
                    if (!RemoteKeyAccessibilityService.isAccessibilityEnabled(context)) {
                        // 音量键型遥控依赖无障碍按键监听（部分机型不把音量键转发给后台 MediaSession）
                        Toast.makeText(context, R.string.remote_accessibility_needed_toast, Toast.LENGTH_LONG).show()
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } else if (RemoteKeyAccessibilityService.isConnected()) {
                        Toast.makeText(context, R.string.remote_accessibility_on_toast, Toast.LENGTH_SHORT).show()
                    }
                }
                onConfigChange { it.copy(remoteControlEnabled = checked) }
            }
        }
    }

    private fun addSpecGrid(target: LinearLayout, specs: List<OverlaySettingSpec>, c: OverlayConfig) {
        val rows = specs.map { spec -> settingRow(spec, c) }
        var i = 0
        while (i < rows.size) {
            val n = minOf(2, rows.size - i)
            if (n == 1) {
                target.addView(
                    rows[i],
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = (14 * density).toInt()
                    }
                )
                i += 1
                continue
            }
            val line = LinearLayout(context).apply {
                orientation = HORIZONTAL
                for (j in 0 until n) {
                    addView(
                        rows[i + j],
                        LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (j == 0) rightMargin = (14 * density).toInt()
                        }
                    )
                }
            }
            target.addView(
                line,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (14 * density).toInt()
                }
            )
            i += 2
        }
    }

    private fun settingRow(spec: OverlaySettingSpec, c: OverlayConfig): LinearLayout {
        val slider = BubbleSliderView(context).apply {
            setDarkTheme(!isLightUi)
            configure(spec.range.start, spec.range.endInclusive, spec.steps)
            setValue(spec.valueOf(c))
            format = spec.format
            onValueChanged = { v ->
                if (!suppressCallbacks) {
                    if (spec.isSpeed) showSpeedPreview(v.roundToInt())
                    onConfigChange { spec.update(it, v) }
                }
            }
            onDraggingStarted = {
                if (spec.isSpeed) showSpeedPreview(currentConfig.defaultSpeed.roundToInt())
            }
            onDraggingFinished = {
                if (spec.isSpeed) {
                    hideHandler.removeCallbacks(hidePreviewRunnable)
                    hideHandler.postDelayed(hidePreviewRunnable, SPEED_PREVIEW_HIDE_DELAY_MS)
                }
            }
        }
        sliderBindings += spec to slider

        // 速度滑杆两侧放 ± 微调按钮：单击一次 ±1 档，拍摄时快速微调比拖滑杆更顺手
        val sliderHost: View = if (spec.isSpeed) {
            fun stepBtn(label: String, descRes: Int, delta: Float): TextView = TextView(context).apply {
                text = label
                contentDescription = context.getString(descRes)
                setTextColor(uiAccent)
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    cornerRadius = 12f * density
                    setColor(uiIconBtnBg)
                    setStroke((1 * density).toInt().coerceAtLeast(1), uiPanelStroke)
                }
                setOnClickListener {
                    val next = (slider.getValue() + delta)
                        .coerceIn(spec.range.start, spec.range.endInclusive)
                    slider.setValue(next)
                    showSpeedPreview(next.roundToInt())
                    if (!suppressCallbacks) onConfigChange { spec.update(it, next) }
                }
            }
            LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    stepBtn("−", R.string.speed_step_desc_minus, -1f),
                    LayoutParams((40 * density).toInt(), (36 * density).toInt()).apply {
                        marginEnd = (8 * density).toInt()
                    }
                )
                addView(slider, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(
                    stepBtn("+", R.string.speed_step_desc_plus, 1f),
                    LayoutParams((40 * density).toInt(), (36 * density).toInt()).apply {
                        marginStart = (8 * density).toInt()
                    }
                )
            }
        } else {
            slider
        }

        return LinearLayout(context).apply {
            orientation = VERTICAL
            addView(
                TextView(context).apply {
                    text = spec.label(context)
                    setTextColor(uiTextPrimary)
                    textSize = 13f
                },
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            addView(
                sliderHost,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
    }

    private fun showSpeedPreview(level: Int) {
        previewView.update(
            level.toFloat(),
            currentConfig.fontSizeSp,
            currentConfig.lineSpacingFactor,
            previewTextProvider()
        )
        val wasHidden = speedPreview.visibility != View.VISIBLE
        speedPreview.visibility = View.VISIBLE
        if (wasHidden) onPreviewVisibilityChanged?.invoke()
        hideHandler.removeCallbacks(hidePreviewRunnable)
        hideHandler.postDelayed(hidePreviewRunnable, SPEED_PREVIEW_HIDE_DELAY_MS)
    }

    private fun refreshSwatches(selectedColor: Int) {
        swatchViews.forEach { v ->
            val preset = v.tag as? Int ?: return@forEach
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(preset)
                setStroke(
                    (if (preset == selectedColor) 3 else 1).coerceAtLeast(1),
                    if (preset == selectedColor) uiTextPrimary else uiPanelStroke
                )
            }
        }
    }

    private fun addSwitchRow(
        target: LinearLayout,
        labelRes: Int,
        getter: (OverlayConfig) -> Boolean,
        onToggle: (Boolean) -> Unit
    ) {
        val sw = Switch(context).apply {
            isChecked = getter(currentConfig)
            val accent = uiAccent
            val trackFill = palette.switchTrackOnFill
            fun track(fill: Int, stroke: Int): GradientDrawable = GradientDrawable().apply {
                cornerRadius = 14f * density
                setColor(fill)
                setStroke((1.5f * density).toInt().coerceAtLeast(1), stroke)
                setSize((46 * density).toInt(), (28 * density).toInt())
            }
            trackDrawable = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_checked), track(trackFill, accent))
                addState(
                    intArrayOf(),
                    track(palette.switchTrackOff, 0x00000000)
                )
            }
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(accent, uiSwitchThumbOff)
            )
            setOnCheckedChangeListener { _, checked ->
                if (!suppressCallbacks) onToggle(checked)
            }
        }
        switchBindings += sw to getter

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                TextView(context).apply {
                    text = context.getString(labelRes)
                    setTextColor(uiTextPrimary)
                    textSize = 13f
                },
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(sw)
        }
        target.addView(
            row,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (14 * density).toInt()
            }
        )
    }
}

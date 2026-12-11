package com.example.teleprompter_xw.ui

import android.content.Context
import com.example.teleprompter_xw.R
import com.example.teleprompter_xw.data.OverlayConfig
import kotlin.math.roundToInt

enum class SettingCategory { DISPLAY, CONTROL }

/**
 * 设置项唯一来源：App 内设置页（Compose）与悬浮窗设置面板（View）共用同一份滑杆定义。
 * 增删设置项、调整范围/格式只改这里，两处界面自动保持一致，不重复代码。
 */
data class OverlaySettingSpec(
    val labelRes: Int,
    val category: SettingCategory,
    /** 滑杆取值范围 */
    val range: ClosedFloatingPointRange<Float>,
    /** 刻度档位数 */
    val steps: Int,
    val valueOf: (OverlayConfig) -> Float,
    val format: (Float) -> String,
    val update: (OverlayConfig, Float) -> OverlayConfig,
    /** 单位（显示在说明文字后的括号里，如 sp / %）；null 表示无单位 */
    val unit: String? = null,
    /** 本地化单位资源 ID（优先于 unit） */
    val unitRes: Int? = null,
    /** 拖动时是否触发速度实时预览（悬浮窗面板） */
    val isSpeed: Boolean = false
) {
    /** 说明文字：label + 可选单位括号，如 "提词字号 (sp)" */
    fun label(context: Context): String {
        val resolvedUnit = unitRes?.let { context.getString(it) } ?: unit
        return context.getString(labelRes) + (resolvedUnit?.let { " ($it)" } ?: "")
    }
    /** 浮点值 → SeekBar 进度 */
    fun progressOf(value: Float): Int =
        ((value - range.start) / (range.endInclusive - range.start) * steps).roundToInt()

    /** SeekBar 进度 → 浮点值 */
    fun valueOfProgress(progress: Int): Float =
        range.start + progress / steps.toFloat() * (range.endInclusive - range.start)
}

object OverlaySettingSpecs {

    /** 五个设置滑杆：字号 / 行距 / 背景不透明度 / 读行标记位置 / 速度 */
    val all: List<OverlaySettingSpec> = listOf(
        OverlaySettingSpec(
            labelRes = R.string.label_font_size,
            category = SettingCategory.DISPLAY,
            range = 14f..44f,
            steps = 30,
            valueOf = { it.fontSizeSp },
            format = { "${it.roundToInt()}" },
            update = { c, v -> c.copy(fontSizeSp = v) },
            unit = "sp"
        ),
        OverlaySettingSpec(
            labelRes = R.string.label_line_spacing,
            category = SettingCategory.DISPLAY,
            range = 0f..1f,
            steps = 100,
            valueOf = { it.lineSpacingFactor },
            format = { "+${(it * 100).roundToInt()}" },
            update = { c, v -> c.copy(lineSpacingFactor = v) },
            unit = "%"
        ),
        OverlaySettingSpec(
            labelRes = R.string.label_bg_opacity,
            category = SettingCategory.DISPLAY,
            range = 0f..0.95f,
            steps = 95,
            valueOf = { it.backgroundOpacity },
            format = { "${(it * 100).roundToInt()}" },
            update = { c, v -> c.copy(backgroundOpacity = v) },
            unit = "%"
        ),
        OverlaySettingSpec(
            labelRes = R.string.label_marker_pos,
            category = SettingCategory.DISPLAY,
            range = 0.05f..0.6f,
            steps = 55,
            valueOf = { it.markerFraction },
            format = { "${(it * 100).roundToInt()}" },
            update = { c, v -> c.copy(markerFraction = v) },
            unit = "%"
        ),
        OverlaySettingSpec(
            labelRes = R.string.label_speech_rate,
            category = SettingCategory.CONTROL,
            range = 80f..400f,
            steps = 320,
            valueOf = { it.speechRate },
            format = { "${it.roundToInt()}" },
            update = { c, v -> c.copy(speechRate = v) },
            unitRes = R.string.unit_cpm
        ),
        OverlaySettingSpec(
            labelRes = R.string.label_start_countdown,
            category = SettingCategory.CONTROL,
            range = 0f..15f,
            steps = 15,
            valueOf = { it.startCountdownSec },
            format = { "${it.roundToInt()}" },
            update = { c, v -> c.copy(startCountdownSec = v) },
            unit = "s"
        ),
        OverlaySettingSpec(
            labelRes = R.string.label_speed,
            category = SettingCategory.CONTROL,
            range = 0f..200f,
            steps = 200,
            valueOf = { it.defaultSpeed },
            format = { "${it.roundToInt()}" },
            update = { c, v -> c.copy(defaultSpeed = v) },
            isSpeed = true
        )
    )

    val displaySpecs: List<OverlaySettingSpec> = all.filter { it.category == SettingCategory.DISPLAY }
    val controlSpecs: List<OverlaySettingSpec> = all.filter { it.category == SettingCategory.CONTROL }

    /** 文稿文字颜色预设色板（App 内设置页与悬浮窗面板共用同一组） */
    val textColorPresets = intArrayOf(
        0xFFFFFFFF.toInt(), // 白
        0xFF1C1C1E.toInt(), // 黑
        0xFFFFD400.toInt(), // 品牌黄
        0xFFA5E87F.toInt(), // 浅绿
        0xFF7FDFFF.toInt(), // 浅蓝
        0xFFFFA8D8.toInt(), // 粉
        0xFFFFC87F.toInt()  // 橙
    )
}

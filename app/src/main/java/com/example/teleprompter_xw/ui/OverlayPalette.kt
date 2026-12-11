package com.example.teleprompter_xw.ui

import android.graphics.Color

/**
 * 悬浮窗与内嵌设置面板共用的亮/暗主题调色板，避免多处重复定义颜色常量。
 */
internal class OverlayPalette(val isLightUi: Boolean) {
    val accent: Int get() = if (isLightUi) 0xFF7A6000.toInt() else 0xFFFFD400.toInt()
    val textPrimary: Int get() = if (isLightUi) 0xFF1C1C1E.toInt() else Color.WHITE
    val textSecondary: Int get() = if (isLightUi) 0xFF5F6368.toInt() else 0xFF9E9E9E.toInt()
    val panelBg: Int get() = if (isLightUi) 0xF2FFFFFF.toInt() else 0xF2151515.toInt()
    val toolbarBg: Int get() = if (isLightUi) 0xEEFFFFFF.toInt() else 0xEE121217.toInt()
    val panelStroke: Int get() = if (isLightUi) 0x24141414.toInt() else 0x24FFFFFF.toInt()
    val iconBtnBg: Int get() = if (isLightUi) 0xFFE9E9E4.toInt() else 0xFF32333B.toInt()
    val iconBtnPressed: Int get() = if (isLightUi) 0xFFD9D6CE.toInt() else 0xFF4A4C55.toInt()
    val itemPressed: Int get() = if (isLightUi) 0xFFE4E4DF.toInt() else 0xFF3A3A3A.toInt()
    val currentItemBg: Int get() = if (isLightUi) 0xFFFFF3C2.toInt() else 0xFF2E2A10.toInt()
    val switchTrackOff: Int get() = if (isLightUi) 0xFFE4E4DF.toInt() else 0xFF3A3B42.toInt()
    val switchTrackOnFill: Int get() = if (isLightUi) 0xFFFFFFFF.toInt() else 0xFF3A3B42.toInt()
    val switchThumbOff: Int get() = if (isLightUi) 0xFF9E9E9E.toInt() else 0xFF8E8E93.toInt()
}

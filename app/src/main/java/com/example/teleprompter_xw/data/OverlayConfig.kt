package com.example.teleprompter_xw.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 悬浮提词窗外观配置 */
data class OverlayConfig(
    val fontSizeSp: Float = 20f,        // 提词字号
    val lineSpacingFactor: Float = 0.35f, // 行距附加量（相对字号）
    val backgroundOpacity: Float = 0.35f, // 背景不透明度 0~1
    val markerFraction: Float = 0.22f,  // 读行标记在视区高度的位置
    val defaultSpeed: Float = 100f,     // 新开提词窗的初始速度档位（0–200，默认 100）
    val startCountdownSec: Float = 3f,  // 开始滚动前的倒计时秒数（0–10，0 表示不倒计时直接开始）
    val textColor: Int = 0xFFFFFFFF.toInt(), // 文稿文字颜色（ARGB，默认白色）
    val textBold: Boolean = false,      // 文稿文字是否加粗
    val speechRate: Float = 220f        // 口播语速（字/分钟，80–400，默认 220），用于估算时长
)

private val Context.overlayDataStore by preferencesDataStore(name = "overlay_settings")

class OverlayConfigRepository(private val context: Context) {

    private object Keys {
        val FONT_SIZE = floatPreferencesKey("font_size_sp")
        val LINE_SPACING = floatPreferencesKey("line_spacing_factor")
        val BG_OPACITY = floatPreferencesKey("bg_opacity")
        val MARKER = floatPreferencesKey("marker_fraction")
        val SPEED = floatPreferencesKey("default_speed")
        val COUNTDOWN = floatPreferencesKey("start_countdown_sec")
        val TEXT_COLOR = intPreferencesKey("text_color")
        val TEXT_BOLD = booleanPreferencesKey("text_bold")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
    }

    val configFlow: Flow<OverlayConfig> = context.overlayDataStore.data.map { prefs ->
        OverlayConfig(
            fontSizeSp = prefs[Keys.FONT_SIZE] ?: 20f,
            lineSpacingFactor = prefs[Keys.LINE_SPACING] ?: 0.35f,
            backgroundOpacity = prefs[Keys.BG_OPACITY] ?: 0.35f,
            markerFraction = prefs[Keys.MARKER] ?: 0.22f,
            // 速度刻度 0–200，默认 100；不做旧刻度迁移钳制（旧逻辑会把 >20 的值钳回 20）
            defaultSpeed = (prefs[Keys.SPEED] ?: 100f).coerceIn(0f, 200f),
            startCountdownSec = (prefs[Keys.COUNTDOWN] ?: 3f).coerceIn(0f, 10f),
            textColor = prefs[Keys.TEXT_COLOR] ?: 0xFFFFFFFF.toInt(),
            textBold = prefs[Keys.TEXT_BOLD] ?: false,
            speechRate = (prefs[Keys.SPEECH_RATE] ?: 220f).coerceIn(80f, 400f)
        )
    }

    suspend fun save(config: OverlayConfig) {
        context.overlayDataStore.edit { prefs ->
            prefs[Keys.FONT_SIZE] = config.fontSizeSp
            prefs[Keys.LINE_SPACING] = config.lineSpacingFactor
            prefs[Keys.BG_OPACITY] = config.backgroundOpacity
            prefs[Keys.MARKER] = config.markerFraction
            prefs[Keys.SPEED] = config.defaultSpeed
            prefs[Keys.COUNTDOWN] = config.startCountdownSec
            prefs[Keys.TEXT_COLOR] = config.textColor
            prefs[Keys.TEXT_BOLD] = config.textBold
            prefs[Keys.SPEECH_RATE] = config.speechRate
        }
    }
}

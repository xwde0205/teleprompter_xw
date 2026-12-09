package com.example.teleprompter_xw.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 悬浮提词窗外观配置 */
data class OverlayConfig(
    val fontSizeSp: Float = 20f,        // 提词字号
    val lineSpacingFactor: Float = 0.35f, // 行距附加量（相对字号）
    val backgroundOpacity: Float = 0.35f, // 背景不透明度 0~1
    val markerFraction: Float = 0.22f,  // 读行标记在视区高度的位置
    val defaultSpeed: Float = 10f       // 新开提词窗的初始速度档位（0–20，默认 10）
)

private val Context.overlayDataStore by preferencesDataStore(name = "overlay_settings")

class OverlayConfigRepository(private val context: Context) {

    private object Keys {
        val FONT_SIZE = floatPreferencesKey("font_size_sp")
        val LINE_SPACING = floatPreferencesKey("line_spacing_factor")
        val BG_OPACITY = floatPreferencesKey("bg_opacity")
        val MARKER = floatPreferencesKey("marker_fraction")
        val SPEED = floatPreferencesKey("default_speed")
    }

    val configFlow: Flow<OverlayConfig> = context.overlayDataStore.data.map { prefs ->
        OverlayConfig(
            fontSizeSp = prefs[Keys.FONT_SIZE] ?: 20f,
            lineSpacingFactor = prefs[Keys.LINE_SPACING] ?: 0.35f,
            backgroundOpacity = prefs[Keys.BG_OPACITY] ?: 0.35f,
            markerFraction = prefs[Keys.MARKER] ?: 0.22f,
            defaultSpeed = run {
            val raw = prefs[Keys.SPEED]
            when {
                // 未存过 → 默认档位
                raw == null -> 10f
                // 旧刻度（0–2 倍率）迁移到新刻度 0–20
                raw <= 2.001f -> (raw * 10f).coerceIn(0f, 20f)
                else -> raw.coerceIn(0f, 20f)
            }
        }
        )
    }

    suspend fun save(config: OverlayConfig) {
        context.overlayDataStore.edit { prefs ->
            prefs[Keys.FONT_SIZE] = config.fontSizeSp
            prefs[Keys.LINE_SPACING] = config.lineSpacingFactor
            prefs[Keys.BG_OPACITY] = config.backgroundOpacity
            prefs[Keys.MARKER] = config.markerFraction
            prefs[Keys.SPEED] = config.defaultSpeed
        }
    }
}

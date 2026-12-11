package com.example.teleprompter_xw.overlay

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

/**
 * 无障碍按键监听：部分机型不把硬件音量键转发给后台 MediaSession，
 * 蓝牙「音量键型」遥控（自拍器/相机遥控）按音量+ 时系统只会调音量。
 *
 * 本服务通过 FLAG_REQUEST_FILTER_KEY_EVENTS 全局观察按键：
 * - 仅当 [captureEnabled]（悬浮窗可见 + 遥控开关开启）时，回调悬浮窗服务
 *   同步联动播放/暂停；
 * - 一律返回 false 不消费按键——音量+/− 照常传给前台应用：
 *   悬浮窗叠在系统相机上时，蓝牙遥控「开始拍摄」的同时提词器同步开始滚动，
 *   其余时候音量调节也完全正常。
 *
 * 媒体键（播放/暂停/快进快退）仍由 OverlayRemoteController 的 MediaSession 处理。
 * 注意：captureEnabled 时 MediaSession 的 VolumeProvider 会跳过音量键，
 * 避免与这里的观察回调重复触发。
 */
class RemoteKeyAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        private var instance: RemoteKeyAccessibilityService? = null

        /** 悬浮窗服务更新：true 时拦截音量键 */
        @Volatile
        var captureEnabled = false

        /** 由 TeleprompterOverlayService 注册：keyCode = VOLUME_UP / VOLUME_DOWN */
        var onVolumeKey: ((Int) -> Unit)? = null

        /** 无障碍服务是否已连接（用户在系统设置里开启后置位） */
        fun isConnected(): Boolean = instance != null

        /** 用户是否已在系统无障碍设置里启用本服务 */
        fun isAccessibilityEnabled(context: Context): Boolean {
            val expected = ComponentName(context, RemoteKeyAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any {
                it.equals(expected.flattenToString(), ignoreCase = true) ||
                    it.equals(expected.flattenToShortString(), ignoreCase = true)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!captureEnabled) return false
        // 只观察不消费：音量键继续传给前台应用（相机快门/音量条照常），
        // 提词器同步联动；ACTION_UP 不回调，避免重复触发
        if (event.action != KeyEvent.ACTION_DOWN) return false
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> onVolumeKey?.invoke(event.keyCode)
            KeyEvent.KEYCODE_VOLUME_DOWN -> onVolumeKey?.invoke(event.keyCode)
        }
        return false
    }
}

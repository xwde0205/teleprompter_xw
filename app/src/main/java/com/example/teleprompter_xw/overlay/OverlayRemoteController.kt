package com.example.teleprompter_xw.overlay

import android.content.Context
import android.content.Intent
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.core.content.IntentCompat

/**
 * 蓝牙遥控 / 音量键 / 媒体键控制器：通过 MediaSession 响应播放/暂停、调速与回到开头。
 *
 * 关键：播放状态必须与提词窗实际启停同步（setPlaying），否则本会话始终是
 * STATE_PAUSED，系统会把蓝牙遥控的播放键与音量键优先路由给其他 App
 * （如相机类应用），导致遥控失灵。
 */
internal class OverlayRemoteController(
    private val context: Context,
    private val onTogglePlayback: () -> Unit,
    private val onAdjustSpeed: (delta: Float) -> Unit,
    private val onResetToStart: () -> Unit
) {
    private var mediaSession: MediaSession? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isPlaying = false

    fun sync(enabled: Boolean) {
        if (!enabled) {
            release()
            return
        }
        if (mediaSession != null) return
        val session = MediaSession(context, "TeleprompterRemote").apply {
            setPlaybackState(buildPlaybackState(isPlaying))
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = onTogglePlayback()
                override fun onPause() = onTogglePlayback()
                override fun onSkipToNext() = onAdjustSpeed(15f)
                override fun onSkipToPrevious() = onAdjustSpeed(-15f)

                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val ev = IntentCompat.getParcelableExtra(
                        mediaButtonIntent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java
                    )
                    if (ev != null && ev.action == KeyEvent.ACTION_DOWN) {
                        when (ev.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                            KeyEvent.KEYCODE_HEADSETHOOK,
                            KeyEvent.KEYCODE_MEDIA_PLAY,
                            KeyEvent.KEYCODE_MEDIA_PAUSE,
                            KeyEvent.KEYCODE_SPACE,
                            KeyEvent.KEYCODE_ENTER -> {
                                onTogglePlayback()
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_NEXT,
                            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                onAdjustSpeed(15f)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                                onAdjustSpeed(-15f)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_STOP -> {
                                onResetToStart()
                                return true
                            }
                        }
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }
            }, mainHandler)
            // 蓝牙自拍器/相机遥控通常发送音量+，映射为播放/暂停；音量- 回到开头。
            // 无障碍监听开启时音量键已由 RemoteKeyAccessibilityService 同步联动，这里跳过防止重复触发
            setPlaybackToRemote(object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 100, 50) {
                override fun onAdjustVolume(direction: Int) {
                    if (RemoteKeyAccessibilityService.captureEnabled) return
                    mainHandler.post {
                        if (direction > 0) {
                            onTogglePlayback()
                        } else if (direction < 0) {
                            onResetToStart()
                        }
                    }
                }
            })
            isActive = true
        }
        mediaSession = session
    }

    /** 提词窗启停后同步到 MediaSession：STATE_PLAYING 才能拿到「优先媒体会话」资格 */
    fun setPlaying(playing: Boolean) {
        if (isPlaying == playing) return
        isPlaying = playing
        mediaSession?.setPlaybackState(buildPlaybackState(playing))
    }

    private fun buildPlaybackState(playing: Boolean): PlaybackState =
        PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_PLAY or
                    PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS
            )
            .setState(
                if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                0L, 1f
            )
            .build()

    fun release() {
        mediaSession?.apply {
            isActive = false
            release()
        }
        mediaSession = null
        isPlaying = false
    }
}

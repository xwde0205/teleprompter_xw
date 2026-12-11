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
 */
internal class OverlayRemoteController(
    private val context: Context,
    private val onTogglePlayback: () -> Unit,
    private val onAdjustSpeed: (delta: Float) -> Unit,
    private val onResetToStart: () -> Unit
) {
    private var mediaSession: MediaSession? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun sync(enabled: Boolean) {
        if (!enabled) {
            release()
            return
        }
        if (mediaSession != null) return
        val session = MediaSession(context, "TeleprompterRemote").apply {
            setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_PLAY or
                            PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or
                            PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    )
                    .setState(PlaybackState.STATE_PAUSED, 0L, 1f)
                    .build()
            )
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
                            KeyEvent.KEYCODE_SPACE,
                            KeyEvent.KEYCODE_ENTER -> {
                                onTogglePlayback()
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                onAdjustSpeed(15f)
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                onAdjustSpeed(-15f)
                                return true
                            }
                        }
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }
            }, mainHandler)
            // 蓝牙自拍器通常发送音量+，映射为播放/暂停；音量- 回到开头
            setPlaybackToRemote(object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 100, 50) {
                override fun onAdjustVolume(direction: Int) {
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

    fun release() {
        mediaSession?.apply {
            isActive = false
            release()
        }
        mediaSession = null
    }
}

// Modified 2026-12-29: Moved to org.teamenao.player.
package org.teamenao.player

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo

internal const val GAME_AUDIO = "后台播放游戏音乐"

class KrMusicService : GameMusicService()

class OnsMusicService : GameMusicService()

class TyrMusicService : GameMusicService()

// Each service shares its player's process, never the download service's lifecycle.
abstract class GameMusicService : Service() {
    override fun onBind(intent: Intent) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channel = "game_music"
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(channel, GAME_AUDIO, NotificationManager.IMPORTANCE_LOW)
        )
        val notification =
            Notification.Builder(this, channel)
                .setSmallIcon(R.drawable.game_menu)
                .setContentTitle("茶杯屋 · 游戏音频")
                .setContentText("已允许后台播放，退出游戏后停止")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .build()
        try {
            startForeground(7310, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (e: RuntimeException) {
            trace("音频", "播放服务不可用 ${e.javaClass.simpleName}")
            stopSelf()
        }
        return START_NOT_STICKY
    }
}

internal class GameAudio(private val host: Activity) {
    private val engine = (host as? QualityHost)?.qualityEngine
    private val service =
        when (host) {
            is PlayerActivity -> KrMusicService::class.java
            is com.yuri.onscripter.ONScripter -> OnsMusicService::class.java
            is com.ies_net.artemis.CompatActivity -> null
            is com.ies_net.artemis.ArtemisActivity -> TyrMusicService::class.java
            else -> null
        }
    private val enabled = host.intent.getBooleanExtra("backgroundAudio", false)
    private var started = false
    private var paused = false

    private external fun adjust(kr: Boolean, active: Boolean): Boolean

    private fun sound(active: Boolean) {
        if (service == null || engine == "ONS" || host.isFinishing || host.isDestroyed) return
        try {
            System.loadLibrary("gameaudio")
            if (!adjust(engine == "KR2", active)) host.trace("音频", "$engine 未找到音频接口")
        } catch (e: UnsatisfiedLinkError) {
            host.trace("音频", "$engine 音频模块不可用")
        }
    }

    fun resume() {
        if (service == null) return
        if (paused && !enabled) sound(true)
        paused = false
        if (enabled && !started) {
            try {
                host.startForegroundService(Intent(host, service))
                started = true
            } catch (e: RuntimeException) {
                host.trace("音频", "无法启动播放服务 ${e.javaClass.simpleName}")
            }
        }
    }

    fun pause() {
        if (paused || host.isFinishing) return
        paused = true
        if (!enabled) sound(false)
    }

    fun stopped() {
        // NativeActivity may pause the sound device itself after onPause.
        if (paused && enabled && engine == "TYR") sound(true)
    }

    fun destroy() {
        if (started) host.stopService(Intent(host, service))
        started = false
    }
}

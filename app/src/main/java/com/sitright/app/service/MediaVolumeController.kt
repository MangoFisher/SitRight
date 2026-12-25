package com.sitright.app.service

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.util.Log
import kotlin.math.roundToInt

/**
 * 统一管理本应用对媒体音量（STREAM_MUSIC）的临时修改：
 *  - muted：时长锁全屏遮罩显示期间把媒体流静音（音量设为 0）
 *  - ducked：语音播报期间把媒体流压到原值的约 5%
 *
 * 两者可能同时发生（例如进入时长锁的同时播报提示），因此共用一份“原音量”：
 * 任意状态激活时只保存一次原值，等所有状态都解除后才恢复，避免互相覆盖导致音量恢复错误。
 * 状态会持久化；进程在静音 / 压低期间被杀时，下次启动先恢复原音量，避免设备一直没声。
 */
class MediaVolumeController(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 被我们改动前的媒体音量原值；null 表示当前没有处于静音 / 压低状态。 */
    private var savedVolume: Int? = null
    private var muted: Boolean = false
    private var ducked: Boolean = false

    init {
        recoverStale()
    }

    fun setMuted(value: Boolean) {
        if (muted == value) return
        muted = value
        apply()
    }

    fun duck() {
        if (ducked) return
        ducked = true
        apply()
    }

    fun unduck() {
        if (!ducked) return
        ducked = false
        apply()
    }

    private fun apply() {
        // 所有临时状态都解除：恢复原音量并清掉持久化标记
        if (!muted && !ducked) {
            val saved = savedVolume
            savedVolume = null
            if (saved != null) setStreamVolume(saved)
            prefs.edit()
                .putBoolean(KEY_MUTE_ACTIVE, false)
                .putBoolean(KEY_DUCK_ACTIVE, false)
                .remove(KEY_SAVED_VOLUME)
                .apply()
            return
        }

        val original = savedVolume ?: currentVolume() ?: return
        savedVolume = original
        val target = if (muted) {
            0
        } else {
            (original * DUCK_FACTOR).roundToInt().coerceIn(0, maxVolume())
        }
        prefs.edit()
            .putBoolean(KEY_MUTE_ACTIVE, muted)
            .putBoolean(KEY_DUCK_ACTIVE, ducked)
            .putInt(KEY_SAVED_VOLUME, original)
            .apply()
        setStreamVolume(target)
        Log.i(TAG, "media volume: original=$original target=$target muted=$muted ducked=$ducked")
    }

    private fun currentVolume(): Int? =
        runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull()

    private fun maxVolume(): Int =
        runCatching { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(15)

    private fun setStreamVolume(volume: Int) {
        runCatching {
            audioManager.setStreamVolume(
                AudioManager.STREAM_MUSIC,
                volume.coerceIn(0, maxVolume()),
                0,
            )
        }.onFailure {
            // 勿扰模式等策略可能禁止改音量；失败时保持原状，不影响遮罩与语音播报
            Log.w(TAG, "setStreamVolume($volume) failed: ${it.javaClass.simpleName}")
        }
    }

    /** 上次进程在静音 / 压低期间被杀（或崩溃）时，启动就把媒体音量恢复回去。 */
    private fun recoverStale() {
        runCatching {
            val stale = prefs.getBoolean(KEY_MUTE_ACTIVE, false) ||
                prefs.getBoolean(KEY_DUCK_ACTIVE, false)
            if (stale) {
                val saved = prefs.getInt(KEY_SAVED_VOLUME, -1)
                if (saved >= 0) {
                    setStreamVolume(saved)
                    Log.w(TAG, "recovered stale media volume -> $saved")
                }
            }
            savedVolume = null
            muted = false
            ducked = false
            prefs.edit()
                .putBoolean(KEY_MUTE_ACTIVE, false)
                .putBoolean(KEY_DUCK_ACTIVE, false)
                .remove(KEY_SAVED_VOLUME)
                .apply()
        }
    }

    companion object {
        private const val TAG = "SitRightVolume"
        // 沿用 VoicePrompter 原先的 prefs 名称与 key，兼容升级前遗留的压低状态
        private const val PREFS_NAME = "sitright_voice"
        private const val KEY_MUTE_ACTIVE = "mute_active"
        private const val KEY_DUCK_ACTIVE = "duck_active"
        private const val KEY_SAVED_VOLUME = "duck_saved_volume"
        /** 语音播报期间媒体音量压到原值的 5% */
        private const val DUCK_FACTOR = 0.05f
    }
}

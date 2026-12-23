package com.sitright.app.service

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 语音提醒：基于系统 TextToSpeech（华为/HarmonyOS 自带中文语音引擎），播报期间申请
 * AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK 让正在播放的视频 / 音频自动压低，播报结束（或超时兜底）后释放焦点恢复原音量。
 * 初始化是异步的：初始化完成前的第一条播报会先缓存，就绪后自动补播。
 * 引擎不可用 / 缺少中文语音包时静默降级，不影响遮罩提醒。
 */
class VoicePrompter(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tts: TextToSpeech? = null
    private var ready: Boolean = false
    private var languageOk: Boolean = false
    private var pendingText: String? = null
    private var seq: Int = 0

    private var hasAudioFocus: Boolean = false
    private var currentUtteranceId: String? = null

    /** 播报期间被我们手动压低的媒体音量原值；null 表示当前没有处于“压低”状态。 */
    private var duckedSavedVolume: Int? = null
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * TTS 实际输出走「闹钟」音频流（STREAM_ALARM）：
     * 播报期间我们会把 STREAM_MUSIC 压到 5% 来压低视频，如果 TTS 也走媒体流，自己也会被压没声；
     * 闹钟流独立于媒体音量、系统默认音量较高且静音模式/勿扰下仍可发声，适合做提醒播报。
     */
    private val speechAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** 申请焦点仍用媒体用法：请求其他正在播放的音频躲避（duck）。 */
    private val focusAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(focusAttributes)
            .setWillPauseWhenDucked(false)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                // 失去焦点时只更新状态，等待下一次播报再重新申请
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
                ) {
                    hasAudioFocus = false
                }
            }
            .build()
    }

    private val focusTimeoutRunnable = Runnable {
        // 兜底：TTS 引擎没回调 onDone / onError 时也要释放焦点，并把卡住的播报停掉
        Log.w(TAG, "TTS utterance timeout, releasing audio focus")
        runCatching { tts?.stop() }
        currentUtteranceId = null
        releaseDuckFocus()
    }

    private var configuredLanguage: String? = null

    /** 跟随系统语言选择 TTS 语言：中文系统用简体中文，其余（含英文及其他语言兜底）用英文。 */
    private fun applyPreferredLanguage(engine: TextToSpeech): Boolean {
        val candidates = if (Locale.getDefault().language == "zh") {
            listOf(Locale.SIMPLIFIED_CHINESE, Locale.CHINA)
        } else {
            listOf(Locale.US, Locale.ENGLISH)
        }
        for (locale in candidates) {
            val result = runCatching { engine.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) return true
        }
        return false
    }

    fun init() {
        if (tts != null) return
        recoverStaleDuck()
        try {
            tts = TextToSpeech(appContext) { status ->
                if (status != TextToSpeech.SUCCESS) {
                    Log.w(TAG, "TTS init failed: status=$status")
                    return@TextToSpeech
                }
                val engine = tts ?: return@TextToSpeech
                languageOk = applyPreferredLanguage(engine)
                configuredLanguage = Locale.getDefault().language
                runCatching { engine.setAudioAttributes(speechAttributes) }
                runCatching { engine.setSpeechRate(1.0f) }
                runCatching { engine.setPitch(1.05f) }
                runCatching {
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit

                        override fun onDone(utteranceId: String?) {
                            finishIfCurrent(utteranceId)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            Log.w(TAG, "TTS utterance error: $utteranceId")
                            finishIfCurrent(utteranceId)
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            finishIfCurrent(utteranceId)
                        }
                    })
                }
                ready = true
                Log.i(TAG, "TTS ready, languageOk=$languageOk")
                val queued = pendingText
                pendingText = null
                if (queued != null) speakNow(queued)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "TTS create failed: ${t.javaClass.simpleName}")
            tts = null
        }
    }

    /** 播报一句中文提醒；新的播报会打断上一句未说完的，并重新计时释放焦点。 */
    fun speak(text: String) {
        if (text.isBlank()) return
        if (!ready) {
            pendingText = text
            return
        }
        val engine = tts
        if (engine != null && configuredLanguage != Locale.getDefault().language) {
            languageOk = applyPreferredLanguage(engine)
            configuredLanguage = Locale.getDefault().language
        }
        speakNow(text)
    }

    private fun speakNow(text: String) {
        if (!languageOk) {
            Log.w(TAG, "TTS language not available, skip: $text")
            return
        }
        val engine = tts ?: return
        val id = "sitright_${++seq}"
        currentUtteranceId = id
        acquireDuckFocus()
        duckMediaVolume()
        mainHandler.removeCallbacks(focusTimeoutRunnable)
        mainHandler.postDelayed(focusTimeoutRunnable, timeoutFor(text))
        runCatching {
            // 闹钟流音量通常偏高，用 KEY_PARAM_VOLUME 压到 85%，清晰但不至于吓人
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, SPEECH_VOLUME)
            }
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, id)
            Log.i(TAG, "TTS speak: $text (result=$result, duckFocus=$hasAudioFocus, duckVolume=${duckedSavedVolume != null})")
            if (result != TextToSpeech.SUCCESS) {
                currentUtteranceId = null
                releaseDuckFocus()
            }
        }.onFailure {
            currentUtteranceId = null
            releaseDuckFocus()
        }
    }

    /**
     * 把媒体音量压到原值的约 5%（向上取整、至少 0；例如原音量 8/15 → 0~1），
     * 配合 Audio Focus ducking 保证语音清晰；原值持久化，播报结束或进程重启时恢复。
     */
    private fun duckMediaVolume() {
        runCatching {
            // 已经处于压低状态（连续播报）时不覆盖最初保存的音量
            val saved = duckedSavedVolume ?: audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).also { original ->
                duckedSavedVolume = original
                prefs.edit()
                    .putBoolean(KEY_DUCK_ACTIVE, true)
                    .putInt(KEY_SAVED_VOLUME, original)
                    .apply()
            }
            val target = (saved * DUCK_FACTOR).roundToInt().coerceIn(0, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
            if (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) != target) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            }
            Log.i(TAG, "duck media volume: $saved -> $target")
        }
    }

    /** 恢复被压低的媒体音量（若处于压低状态）。 */
    private fun restoreMediaVolume() {
        val saved = duckedSavedVolume
        if (saved != null) {
            runCatching {
                audioManager.setStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    saved.coerceIn(0, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)),
                    0,
                )
                Log.i(TAG, "restore media volume -> $saved")
            }
            duckedSavedVolume = null
        }
        runCatching {
            prefs.edit().putBoolean(KEY_DUCK_ACTIVE, false).remove(KEY_SAVED_VOLUME).apply()
        }
    }

    /** 上次进程在播报压低期间被杀（或崩溃）时，启动就把媒体音量恢复回去。 */
    private fun recoverStaleDuck() {
        runCatching {
            if (prefs.getBoolean(KEY_DUCK_ACTIVE, false)) {
                val saved = prefs.getInt(KEY_SAVED_VOLUME, -1)
                if (saved >= 0) {
                    audioManager.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        saved.coerceIn(0, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)),
                        0,
                    )
                    Log.w(TAG, "recovered stale ducked media volume -> $saved")
                }
                duckedSavedVolume = null
                prefs.edit().putBoolean(KEY_DUCK_ACTIVE, false).remove(KEY_SAVED_VOLUME).apply()
            }
        }
    }

    /** 只有“当前这句”的结束回调才释放焦点；被新播报打断的旧句子（id 不匹配）不释放。 */
    private fun finishIfCurrent(utteranceId: String?) {
        if (utteranceId == null || utteranceId == currentUtteranceId) {
            currentUtteranceId = null
            mainHandler.post { releaseDuckFocus() }
        }
    }

    /** 按文本长度估算硬超时（毫秒）：基础 2.5 秒 + 每字 0.35 秒，限制在 3–12 秒。 */
    private fun timeoutFor(text: String): Long =
        (2_500L + text.length * 350L).coerceIn(3_000L, 12_000L)

    private fun acquireDuckFocus() {
        if (hasAudioFocus) return
        runCatching {
            val result = audioManager.requestAudioFocus(focusRequest)
            hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            Log.i(TAG, "request duck focus result=$result")
        }.onFailure {
            hasAudioFocus = false
        }
    }

    private fun releaseDuckFocus() {
        mainHandler.removeCallbacks(focusTimeoutRunnable)
        restoreMediaVolume()
        if (!hasAudioFocus) return
        hasAudioFocus = false
        runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
        Log.i(TAG, "abandon duck focus")
    }

    fun stop() {
        currentUtteranceId = null
        runCatching { tts?.stop() }
        pendingText = null
        releaseDuckFocus()
    }

    fun shutdown() {
        pendingText = null
        currentUtteranceId = null
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        releaseDuckFocus()
        tts = null
        ready = false
    }

    companion object {
        private const val TAG = "SitRightVoice"
        private const val PREFS_NAME = "sitright_voice"
        private const val KEY_DUCK_ACTIVE = "duck_active"
        private const val KEY_SAVED_VOLUME = "duck_saved_volume"
        /** 播报期间媒体音量压到原值的 5% */
        private const val DUCK_FACTOR = 0.05f
        /** 闹钟流播报音量比例（0–1） */
        private const val SPEECH_VOLUME = 0.85f
    }
}
package com.sitright.app.data

import android.content.Context
import android.content.SharedPreferences
import com.sitright.app.model.GuardConfig
import com.sitright.app.model.PersistedState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 配置与守护状态存储。使用 SharedPreferences 同步读写（服务 tick 需要同步读取），
 * 通过 StateFlow 暴露给 Compose 界面。
 */
class SettingsRepository private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        // 跨天兜底：守护服务未运行（已停止 / 被系统杀掉 / 关机）跨过零点时，进程一启动就把昨天的
        // 当日数据（已观看、已加时、解除今日限制）清零，保证首页一打开就显示今天的 0，
        // 而不必等重新开启守护后的第一个引擎 tick。服务运行中的跨天由 GuardEngine 自行处理。
        val storedDay = prefs.getString(KEY_DAY_KEY, "") ?: ""
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (storedDay != today) {
            prefs.edit()
                .putString(KEY_DAY_KEY, today)
                .putLong(KEY_USED_MS, 0L)
                .putLong(KEY_EXTRA_MS, 0L)
                .putBoolean(KEY_DAILY_UNLOCKED, false)
                .apply()
        }
    }

    private val _config = MutableStateFlow(readConfig())
    val config: StateFlow<GuardConfig> = _config.asStateFlow()

    private val _guardEnabled = MutableStateFlow(prefs.getBoolean(KEY_GUARD_ENABLED, false))
    val guardEnabled: StateFlow<Boolean> = _guardEnabled.asStateFlow()

    /** 当前使用的孩子档案 id；-1 表示未选择（此时退回旧版校准 / 绝对阈值）。 */
    private val _activeProfileId = MutableStateFlow(prefs.getLong(KEY_ACTIVE_PROFILE, -1L))
    val activeProfileId: StateFlow<Long> = _activeProfileId.asStateFlow()

    fun setActiveProfile(profileId: Long) {
        prefs.edit().putLong(KEY_ACTIVE_PROFILE, profileId).apply()
        _activeProfileId.value = profileId
    }

    // ---------- 配置读写 ----------

    fun currentConfig(): GuardConfig = _config.value

    private fun readConfig(): GuardConfig {
        val d = GuardConfig()
        return GuardConfig(
            managedPackages = prefs.getStringSet(KEY_MANAGED, emptySet())?.toSet() ?: emptySet(),
            distanceThresholdCm = prefs.getInt(KEY_DISTANCE_CM, d.distanceThresholdCm),
            tiltThresholdDeg = prefs.getInt(KEY_TILT_DEG, d.tiltThresholdDeg),
            pitchThresholdDeg = prefs.getInt(KEY_PITCH_DEG, d.pitchThresholdDeg),
            confirmMs = prefs.getLong(KEY_CONFIRM_MS, d.confirmMs),
            cooldownMs = prefs.getLong(KEY_COOLDOWN_MS, d.cooldownMs),
            recoverMs = prefs.getLong(KEY_RECOVER_MS, d.recoverMs),
            reminderLimit = prefs.getInt(KEY_REMINDER_LIMIT, d.reminderLimit),
            forcedRestMs = prefs.getLong(KEY_FORCED_REST_MS, d.forcedRestMs),
            leaveResetMs = prefs.getLong(KEY_LEAVE_RESET_MS, d.leaveResetMs),
            // 界面（首页「时长限制」页）已移除“启用每日时长限制”开关，固定开启（忽略历史持久化的关闭值）
            dailyLimitEnabled = true,
            dailyLimitMs = prefs.getLong(KEY_DAILY_LIMIT_MS, d.dailyLimitMs),
            expiryWarningEnabled = prefs.getBoolean(KEY_EXPIRY_WARN, d.expiryWarningEnabled),
            voiceEnabled = prefs.getBoolean(KEY_VOICE_ENABLED, d.voiceEnabled),
        )
    }

    fun updateConfig(transform: (GuardConfig) -> GuardConfig) {
        val old = _config.value
        val new = transform(old)
        val e = prefs.edit()
        if (new.managedPackages != old.managedPackages) {
            e.putStringSet(KEY_MANAGED, new.managedPackages)
        }
        e.putInt(KEY_DISTANCE_CM, new.distanceThresholdCm)
        e.putInt(KEY_TILT_DEG, new.tiltThresholdDeg)
        e.putInt(KEY_PITCH_DEG, new.pitchThresholdDeg)
        e.putLong(KEY_CONFIRM_MS, new.confirmMs)
        e.putLong(KEY_COOLDOWN_MS, new.cooldownMs)
        e.putLong(KEY_RECOVER_MS, new.recoverMs)
        e.putInt(KEY_REMINDER_LIMIT, new.reminderLimit)
        e.putLong(KEY_FORCED_REST_MS, new.forcedRestMs)
        e.putLong(KEY_LEAVE_RESET_MS, new.leaveResetMs)
        e.putBoolean(KEY_DAILY_ENABLED, new.dailyLimitEnabled)
        e.putLong(KEY_DAILY_LIMIT_MS, new.dailyLimitMs)
        e.putBoolean(KEY_EXPIRY_WARN, new.expiryWarningEnabled)
        e.putBoolean(KEY_VOICE_ENABLED, new.voiceEnabled)
        e.apply()
        _config.value = new
    }

    fun setGuardEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GUARD_ENABLED, enabled).apply()
        _guardEnabled.value = enabled
    }

    // ---------- 校准 ----------

    /** orientationKey: "portrait" / "landscape"。返回 null 表示未校准。 */
    fun calibrationRatio(orientationKey: String): Float? {
        val v = prefs.getFloat(KEY_CALIB_PREFIX + orientationKey, 0f)
        if (v <= 0f) return null
        // 旧版竖屏校准值按画面宽度归一化，统一换算为按画面长边归一化的口径
        return if (orientationKey == "portrait") v * 0.75f else v
    }

    fun setCalibration(orientationKey: String, ratio: Float) {
        prefs.edit().putFloat(KEY_CALIB_PREFIX + orientationKey, ratio).apply()
    }

    fun clearCalibration() {
        prefs.edit().remove(KEY_CALIB_PREFIX + "portrait").remove(KEY_CALIB_PREFIX + "landscape").apply()
    }

    // ---------- 引擎持久化状态 ----------

    fun loadEngineState(): PersistedState = PersistedState(
        dayKey = prefs.getString(KEY_DAY_KEY, "") ?: "",
        usedMsToday = prefs.getLong(KEY_USED_MS, 0L),
        extraMsToday = prefs.getLong(KEY_EXTRA_MS, 0L),
        dailyUnlocked = prefs.getBoolean(KEY_DAILY_UNLOCKED, false),
        forcedRestEndWall = prefs.getLong(KEY_REST_END_WALL, 0L),
        sessionCount = prefs.getInt(KEY_SESSION_COUNT, 0),
    )

    fun saveEngineState(state: PersistedState) {
        prefs.edit()
            .putString(KEY_DAY_KEY, state.dayKey)
            .putLong(KEY_USED_MS, state.usedMsToday)
            .putLong(KEY_EXTRA_MS, state.extraMsToday)
            .putBoolean(KEY_DAILY_UNLOCKED, state.dailyUnlocked)
            .putLong(KEY_REST_END_WALL, state.forcedRestEndWall)
            .putInt(KEY_SESSION_COUNT, state.sessionCount)
            .apply()
        publishUsedMs(state.usedMsToday)
        publishExtraMs(state.extraMsToday)
        publishDailyUnlocked(state.dailyUnlocked)
    }

    /** 供界面展示的当日已用时长。 */
    private val _usedMsToday = MutableStateFlow(prefs.getLong(KEY_USED_MS, 0L))
    val usedMsToday: StateFlow<Long> = _usedMsToday.asStateFlow()

    /** 供界面展示的当日已加时时长。 */
    private val _extraMsToday = MutableStateFlow(prefs.getLong(KEY_EXTRA_MS, 0L))
    val extraMsToday: StateFlow<Long> = _extraMsToday.asStateFlow()

    /** 今日时长限制是否已被家长“解除今日限制”（当天剩余时间不再锁，次日零点恢复）。 */
    private val _dailyUnlocked = MutableStateFlow(prefs.getBoolean(KEY_DAILY_UNLOCKED, false))
    val dailyUnlocked: StateFlow<Boolean> = _dailyUnlocked.asStateFlow()

    fun publishUsedMs(usedMs: Long) {
        if (_usedMsToday.value != usedMs) _usedMsToday.value = usedMs
    }

    fun publishExtraMs(extraMs: Long) {
        if (_extraMsToday.value != extraMs) _extraMsToday.value = extraMs
    }

    fun publishDailyUnlocked(unlocked: Boolean) {
        if (_dailyUnlocked.value != unlocked) _dailyUnlocked.value = unlocked
    }

    /** 守护未运行时，直接清零持久化的今日已观看时长与当日加时额度，并恢复今日时长限制。 */
    fun resetPersistedUsedMs() {
        prefs.edit()
            .putLong(KEY_USED_MS, 0L)
            .putLong(KEY_EXTRA_MS, 0L)
            .putBoolean(KEY_DAILY_UNLOCKED, false)
            .apply()
        _usedMsToday.value = 0L
        _extraMsToday.value = 0L
        _dailyUnlocked.value = false
    }

    companion object {
        private const val PREFS_NAME = "sitright_settings"
        private const val KEY_MANAGED = "managed_packages"
        private const val KEY_DISTANCE_CM = "distance_threshold_cm"
        private const val KEY_TILT_DEG = "tilt_threshold_deg"
        private const val KEY_PITCH_DEG = "pitch_threshold_deg"
        private const val KEY_CONFIRM_MS = "confirm_ms"
        private const val KEY_COOLDOWN_MS = "cooldown_ms"
        private const val KEY_RECOVER_MS = "recover_ms"
        private const val KEY_REMINDER_LIMIT = "reminder_limit"
        private const val KEY_FORCED_REST_MS = "forced_rest_ms"
        private const val KEY_LEAVE_RESET_MS = "leave_reset_ms"
        private const val KEY_DAILY_ENABLED = "daily_limit_enabled"
        private const val KEY_DAILY_LIMIT_MS = "daily_limit_ms"
        private const val KEY_EXPIRY_WARN = "expiry_warning_enabled"
        private const val KEY_VOICE_ENABLED = "voice_enabled"
        private const val KEY_GUARD_ENABLED = "guard_enabled"
        private const val KEY_ACTIVE_PROFILE = "active_profile_id"
        private const val KEY_CALIB_PREFIX = "calib_"
        private const val KEY_DAY_KEY = "day_key"
        private const val KEY_USED_MS = "used_ms"
        private const val KEY_EXTRA_MS = "extra_ms"
        private const val KEY_DAILY_UNLOCKED = "daily_unlocked"
        private const val KEY_REST_END_WALL = "rest_end_wall"
        private const val KEY_SESSION_COUNT = "session_count"

        @Volatile
        private var instance: SettingsRepository? = null

        fun get(context: Context): SettingsRepository =
            instance ?: synchronized(this) {
                instance ?: SettingsRepository(context).also { instance = it }
            }
    }
}
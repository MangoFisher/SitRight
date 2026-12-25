package com.sitright.app

import com.sitright.app.engine.GuardEngine
import com.sitright.app.engine.TickInput
import com.sitright.app.engine.TickOutput
import com.sitright.app.model.EngineMode
import com.sitright.app.model.GuardConfig
import com.sitright.app.model.OverlayKind
import com.sitright.app.model.PersistedState
import com.sitright.app.model.RecordType
import com.sitright.app.model.ViolationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale

class GuardEngineTest {

    private lateinit var previousLocale: Locale

    @Before
    fun useChineseLocale() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(previousLocale)
    }


    private val baseWall = 1_700_000_000_000L
    private val today = "2026-12-21"

    private val baseConfig = GuardConfig(
        managedPackages = setOf("com.video"),
        confirmMs = 5_000L,
        cooldownMs = 30_000L,
        recoverMs = 3_000L,
        reminderLimit = 3,
        forcedRestMs = 5 * 60_000L,
        leaveResetMs = 2 * 60_000L,
        dailyLimitEnabled = true,
        dailyLimitMs = 60 * 60_000L,
        expiryWarningEnabled = true,
    )

    private fun GuardEngine.step(
        elapsed: Long,
        config: GuardConfig = baseConfig,
        inManaged: Boolean = true,
        violation: ViolationType? = null,
        hasFace: Boolean = true,
        guardEnabled: Boolean = true,
        dayKey: String = today,
        nowWall: Long = baseWall + elapsed,
    ): TickOutput = tick(
        TickInput(
            nowElapsed = elapsed,
            nowWall = nowWall,
            todayKey = dayKey,
            guardEnabled = guardEnabled,
            inManaged = inManaged,
            violation = violation,
            hasFace = hasFace,
            config = config,
        )
    )

    // ---------- 时长 ----------

    @Test
    fun `time accumulates and locks at daily limit`() {
        val cfg = baseConfig.copy(dailyLimitMs = 10_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg)
        var last: TickOutput? = null
        for (t in 250L..10_000L step 250L) {
            last = engine.step(t, cfg)
        }
        assertEquals(EngineMode.TIME_LOCK, last!!.mode)
        assertEquals(OverlayKind.TIME_LOCK, last.overlay.kind)
        assertFalse(last.cameraNeeded)
        assertEquals(0L, last.remainingMsToday)
        assertTrue(last.events.any { it.type == RecordType.TIME_LOCKED })

        // 锁定后不再累计
        val after = engine.step(20_000L, cfg)
        assertEquals(EngineMode.TIME_LOCK, after.mode)
        assertEquals(10_000L, after.usedMsToday)
    }

    @Test
    fun `expiry warning fires only once at 1 minute remaining`() {
        val engine = GuardEngine(PersistedState(dayKey = today))
        val banners = mutableListOf<Pair<Long, String>>()
        var t = 0L
        while (t <= 60 * 60_000L) {
            val out = engine.step(t)
            out.banner?.let { banners += t to it }
            t += 1_000L
        }
        // 不再有剩余 5 分钟的提示，只保留剩余 1 分钟一次
        assertEquals(1, banners.size)
        assertEquals("还剩 1 分钟", banners[0].second)
        assertEquals(59 * 60_000L, banners[0].first)
    }

    @Test
    fun `default config uses new rule defaults and 20 minute daily limit`() {
        val d = GuardConfig()
        assertEquals(5_000L, d.confirmMs)
        assertEquals(10_000L, d.cooldownMs)
        assertEquals(5_000L, d.recoverMs)
        assertEquals(5, d.reminderLimit)
        assertEquals(60_000L, d.forcedRestMs)
        assertEquals(10 * 60_000L, d.leaveResetMs)
        assertEquals(20 * 60_000L, d.dailyLimitMs)
    }

    @Test
    fun `add extra time exits time lock`() {
        val cfg = baseConfig.copy(dailyLimitMs = 20 * 60_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg)
        var t = 0L
        while (t <= 20 * 60_000L) {
            engine.step(t, cfg)
            t += 1_000L
        }
        assertEquals(EngineMode.TIME_LOCK, engine.step(t, cfg).mode)

        engine.addExtraTime(15)
        val out = engine.step(t + 1_000L, cfg)
        assertEquals(EngineMode.MONITORING, out.mode)
        assertNotNull(out.remainingMsToday)
        assertTrue(out.remainingMsToday!! in 14 * 60_000L..15 * 60_000L)
    }

    @Test
    fun `adding more minutes than daily limit grants the full extra time`() {
        // 上限 15 分钟，看满 15 分钟锁定；加时 30 分钟应得到完整 30 分钟，而不是被上限截成 15 分钟
        val cfg = baseConfig.copy(dailyLimitMs = 15 * 60_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg)
        var t = 0L
        while (t <= 15 * 60_000L) {
            engine.step(t, cfg)
            t += 1_000L
        }
        val locked = engine.step(t, cfg)
        assertEquals(EngineMode.TIME_LOCK, locked.mode)

        engine.addExtraTime(30)
        val out = engine.step(t + 1_000L, cfg)
        assertEquals(EngineMode.MONITORING, out.mode)
        assertTrue(out.remainingMsToday!! in 29 * 60_000L..30 * 60_000L)
        assertEquals(30 * 60_000L, engine.snapshot().extraMsToday)
        assertTrue(engine.snapshot().usedMsToday >= 15 * 60_000L)
    }

    @Test
    fun `extra time accumulates and survives restart`() {
        val cfg = baseConfig.copy(dailyLimitMs = 15 * 60_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg)
        var t = 0L
        while (t <= 15 * 60_000L) {
            engine.step(t, cfg)
            t += 1_000L
        }
        assertEquals(EngineMode.TIME_LOCK, engine.step(t, cfg).mode)

        engine.addExtraTime(5)
        engine.addExtraTime(10)
        val snap = engine.snapshot()
        assertEquals(15 * 60_000L, snap.extraMsToday)

        val restarted = GuardEngine(snap)
        val out = restarted.step(500L, cfg, nowWall = baseWall + t + 2_000L)
        assertEquals(EngineMode.MONITORING, out.mode)
        assertTrue(out.remainingMsToday!! in 14 * 60_000L..15 * 60_000L)
    }

    @Test
    fun `extra time resets on day rollover`() {
        val cfg = baseConfig.copy(dailyLimitMs = 15 * 60_000L)
        val engine = GuardEngine(PersistedState(dayKey = today, usedMsToday = 15 * 60_000L, extraMsToday = 30 * 60_000L))
        val nextDay = engine.step(1_000L, cfg, dayKey = "2026-12-22", nowWall = baseWall + 24 * 3600_000L)
        assertEquals(EngineMode.MONITORING, nextDay.mode)
        assertTrue(nextDay.remainingMsToday!! in 14 * 60_000L..15 * 60_000L)
        assertEquals(0L, engine.snapshot().extraMsToday)
    }

    @Test
    fun `one minute warning fires again before the extended deadline`() {
        val cfg = baseConfig.copy(dailyLimitMs = 5 * 60_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg)
        var t = 0L
        // 走到第 5 分钟锁定（期间 4 分钟时已触发过一次“还剩 1 分钟”）
        while (t <= 5 * 60_000L) {
            engine.step(t, cfg)
            t += 1_000L
        }
        assertEquals(EngineMode.TIME_LOCK, engine.step(t, cfg).mode)
        engine.addExtraTime(2) // 新截止 = 7 分钟
        var bannerAt: Long? = null
        var tt = t + 1_000L
        while (tt <= 7 * 60_000L) {
            val out = engine.step(tt, cfg)
            if (out.banner == "还剩 1 分钟") { bannerAt = tt; break }
            tt += 1_000L
        }
        assertTrue(bannerAt != null && bannerAt in 359_000L..362_000L)
    }

    @Test
    fun `reset today used time also clears extra time`() {
        val cfg = baseConfig.copy(dailyLimitMs = 5 * 60_000L)
        val engine = GuardEngine(PersistedState(dayKey = today, usedMsToday = 5 * 60_000L, extraMsToday = 30 * 60_000L))
        engine.resetTodayUsedTime()
        val out = engine.step(1_000L, cfg)
        assertEquals(0L, engine.snapshot().extraMsToday)
        assertTrue(out.remainingMsToday!! in 4 * 60_000L..5 * 60_000L)
    }

    @Test
    fun `unlock today exits lock until next day`() {
        val cfg = baseConfig.copy(dailyLimitMs = 5_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg)
        for (t in 250L..5_000L step 250L) engine.step(t, cfg)
        assertEquals(EngineMode.TIME_LOCK, engine.step(5_500L, cfg).mode)

        engine.unlockToday()
        val out = engine.step(6_000L, cfg)
        assertEquals(EngineMode.MONITORING, out.mode)
        assertNull(out.remainingMsToday)
        // 继续观看也不会再锁
        val later = engine.step(60_000L, cfg)
        assertEquals(EngineMode.MONITORING, later.mode)

        // 次日清零并恢复限制
        val nextDay = engine.step(61_000L, cfg, dayKey = "2026-12-22", nowWall = baseWall + 24 * 3600_000L)
        assertEquals(EngineMode.MONITORING, nextDay.mode)
        assertNotNull(nextDay.remainingMsToday)
        assertTrue(nextDay.usedMsToday <= 1_000L)
    }

    @Test
    fun `reset today used time clears time and exits lock but keeps session count`() {
        val cfg = baseConfig.copy(dailyLimitMs = 5_000L, confirmMs = 1_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg, violation = ViolationType.TOO_CLOSE)
        engine.step(1_000L, cfg, violation = ViolationType.TOO_CLOSE) // 一次提醒
        for (t in 1_250L..5_000L step 250L) engine.step(t, cfg)
        val locked = engine.step(5_250L, cfg)
        assertEquals(EngineMode.TIME_LOCK, locked.mode)
        assertEquals(1, engine.snapshot().sessionCount)

        engine.resetTodayUsedTime()
        val out = engine.step(5_500L, cfg)
        assertEquals(EngineMode.MONITORING, out.mode)
        assertTrue(out.usedMsToday <= 250L)
        assertTrue(out.remainingMsToday!! in 4_750L..5_000L)
        // 提醒次数不受重置时长影响
        assertEquals(1, engine.snapshot().sessionCount)
    }

    @Test
    fun `reset today used time restores daily limit after unlock today`() {
        val cfg = baseConfig.copy(dailyLimitMs = 5 * 60_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg)
        for (t in 1_000L..300_000L step 1_000L) engine.step(t, cfg)
        assertEquals(EngineMode.TIME_LOCK, engine.step(300_500L, cfg).mode)

        // 家长选择“解除今日限制”
        engine.unlockToday()
        val unlocked = engine.step(301_000L, cfg)
        assertEquals(EngineMode.MONITORING, unlocked.mode)
        assertNull(unlocked.remainingMsToday)

        // 之后“重置今日已观看时长”应同时恢复今日限额
        engine.resetTodayUsedTime()
        val restored = engine.step(302_000L, cfg)
        assertNotNull(restored.remainingMsToday)
        assertTrue(restored.remainingMsToday!! in 4 * 60_000L..5 * 60_000L)

        // 恢复限额后继续看满 5 分钟会再次锁定
        var t = 302_000L
        var last = restored
        while (t <= 302_000L + 5 * 60_000L + 1_000L) {
            last = engine.step(t, cfg)
            t += 1_000L
        }
        assertEquals(EngineMode.TIME_LOCK, last.mode)
    }

    @Test
    fun `disabled daily limit never locks`() {
        val cfg = baseConfig.copy(dailyLimitEnabled = false, dailyLimitMs = 1_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg)
        val out = engine.step(60_000L, cfg)
        assertEquals(EngineMode.MONITORING, out.mode)
        assertNull(out.remainingMsToday)
    }

    // ---------- 违规提醒 ----------

    @Test
    fun `violation must persist for confirm duration before reminding`() {
        val engine = GuardEngine(PersistedState(dayKey = today))
        var out = engine.step(0, violation = ViolationType.TOO_CLOSE)
        assertEquals(EngineMode.MONITORING, out.mode)
        assertEquals(OverlayKind.NONE, out.overlay.kind)

        out = engine.step(4_750L, violation = ViolationType.TOO_CLOSE)
        assertEquals(EngineMode.MONITORING, out.mode)

        out = engine.step(5_000L, violation = ViolationType.TOO_CLOSE)
        assertEquals(EngineMode.REMINDING, out.mode)
        assertEquals(OverlayKind.SOFT_REMINDER, out.overlay.kind)
        assertEquals(ViolationType.TOO_CLOSE, out.overlay.softType)
        assertTrue(out.events.any { it.type == RecordType.REMINDER })
        assertTrue(out.cameraNeeded)
    }

    @Test
    fun `interrupted violation resets confirmation`() {
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, violation = ViolationType.TOO_CLOSE)
        engine.step(3_000L, violation = ViolationType.TOO_CLOSE)
        engine.step(3_250L, violation = null)
        engine.step(3_500L, violation = ViolationType.TOO_CLOSE)
        val out = engine.step(8_000L, violation = ViolationType.TOO_CLOSE)
        assertEquals(EngineMode.MONITORING, out.mode)
        val out2 = engine.step(8_500L, violation = ViolationType.TOO_CLOSE)
        assertEquals(EngineMode.REMINDING, out2.mode)
    }

    @Test
    fun `soft reminder hides after recovery duration`() {
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, violation = ViolationType.BAD_POSTURE)
        val reminding = engine.step(5_000L, violation = ViolationType.BAD_POSTURE)
        assertEquals(EngineMode.REMINDING, reminding.mode)

        // 姿势仍违规：遮罩保持
        val still = engine.step(7_000L, violation = ViolationType.BAD_POSTURE)
        assertEquals(EngineMode.REMINDING, still.mode)
        assertEquals(OverlayKind.SOFT_REMINDER, still.overlay.kind)

        // 恢复 3 秒后遮罩消失
        engine.step(7_250L, violation = null)
        val waiting = engine.step(10_000L, violation = null)
        assertEquals(EngineMode.REMINDING, waiting.mode)
        val recovered = engine.step(10_250L, violation = null)
        assertEquals(EngineMode.MONITORING, recovered.mode)
        assertEquals(OverlayKind.NONE, recovered.overlay.kind)
    }

    @Test
    fun `cooldown prevents counting right after reminder`() {
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, violation = ViolationType.TOO_CLOSE)
        engine.step(5_000L, violation = ViolationType.TOO_CLOSE) // 第 1 次提醒
        engine.step(5_250L, violation = null) // 开始恢复计时
        assertEquals(EngineMode.MONITORING, engine.step(8_250L, violation = null).mode)

        // 冷却期内（提醒发生于 5000，冷却到 35000）再次违规不应计数
        engine.step(10_000L, violation = ViolationType.TOO_CLOSE)
        val during = engine.step(20_000L, violation = ViolationType.TOO_CLOSE)
        assertEquals(EngineMode.MONITORING, during.mode)
        assertEquals(1, engine.snapshot().sessionCount)

        // 冷却结束（35000）后重新确认 5 秒
        engine.step(35_000L, violation = ViolationType.TOO_CLOSE)
        val second = engine.step(40_000L, violation = ViolationType.TOO_CLOSE)
        assertEquals(EngineMode.REMINDING, second.mode)
        assertEquals(2, engine.snapshot().sessionCount)
    }

    @Test
    fun `reaching reminder limit enters forced rest without timing`() {
        val cfg = baseConfig.copy(
            confirmMs = 1_000L,
            cooldownMs = 0L,
            recoverMs = 1_000L,
            reminderLimit = 3,
            forcedRestMs = 5_000L,
            dailyLimitEnabled = false,
        )
        val engine = GuardEngine(PersistedState(dayKey = today))
        var t = 0L
        engine.step(t, cfg)
        var forced: TickOutput? = null
        var count = 0
        while (forced == null && t < 60_000L) {
            t += 250L
            val out = engine.step(t, cfg, violation = ViolationType.BAD_POSTURE)
            if (out.mode == EngineMode.REMINDING) {
                count++
                // 恢复
                engine.step(t + 250L, cfg, violation = null)
                engine.step(t + 1_500L, cfg, violation = null)
                t += 1_500L
            }
            if (out.mode == EngineMode.FORCED_REST) {
                count++
                forced = out
            }
        }
        assertNotNull(forced)
        assertEquals(3, count)
        assertEquals(OverlayKind.FORCED_REST, forced!!.overlay.kind)
        assertFalse(forced.cameraNeeded)
        assertTrue(forced.events.any { it.type == RecordType.FORCED_REST_START })
        val usedAtRestStart = forced.usedMsToday

        // 休息期间：不累计时长、不开摄像头、显示倒计时
        val mid = engine.step(t + 2_000L, cfg)
        assertEquals(EngineMode.FORCED_REST, mid.mode)
        assertEquals(usedAtRestStart, mid.usedMsToday)
        assertFalse(mid.cameraNeeded)
        assertEquals(OverlayKind.FORCED_REST, mid.overlay.kind)
        assertTrue(mid.overlay.restRemainingMs in 2_500L..3_000L)

        // 休息结束：次数清零，恢复监测
        val end = engine.step(t + 5_250L, cfg)
        assertEquals(EngineMode.MONITORING, end.mode)
        assertEquals(0, engine.snapshot().sessionCount)
        assertTrue(end.events.any { it.type == RecordType.FORCED_REST_END })
        assertTrue(end.cameraNeeded)
    }

    @Test
    fun `forced rest survives engine restart via wall clock`() {
        val cfg = baseConfig.copy(
            confirmMs = 1_000L,
            cooldownMs = 0L,
            recoverMs = 500L,
            reminderLimit = 1,
            forcedRestMs = 10_000L,
        )
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg, violation = ViolationType.TOO_CLOSE)
        val forced = engine.step(1_000L, cfg, violation = ViolationType.TOO_CLOSE)
        assertEquals(EngineMode.FORCED_REST, forced.mode)
        val snap = engine.snapshot()
        assertEquals(baseWall + 1_000L + 10_000L, snap.forcedRestEndWall)
        assertEquals(1, snap.sessionCount)

        // 模拟进程重启后新引擎从持久化状态恢复
        val restarted = GuardEngine(snap)
        val stillResting = restarted.step(500L, cfg, nowWall = baseWall + 5_000L)
        assertEquals(EngineMode.FORCED_REST, stillResting.mode)
        assertTrue(stillResting.overlay.restRemainingMs in 5_000L..6_000L)

        val ended = restarted.step(1_000L, cfg, nowWall = baseWall + 11_500L)
        assertEquals(EngineMode.MONITORING, ended.mode)
        assertEquals(0, restarted.snapshot().sessionCount)
        assertEquals(0L, restarted.snapshot().forcedRestEndWall)
    }

    // ---------- 离开 / 暂停 / 无人脸 ----------

    @Test
    fun `leaving managed app hides overlay and resets count after timeout`() {
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, violation = ViolationType.TOO_CLOSE)
        engine.step(5_000L, violation = ViolationType.TOO_CLOSE)
        assertEquals(1, engine.snapshot().sessionCount)

        val left = engine.step(6_000L, inManaged = false)
        assertEquals(OverlayKind.NONE, left.overlay.kind)
        assertFalse(left.cameraNeeded)
        assertEquals(1, engine.snapshot().sessionCount)

        // 离开超过 2 分钟：计数清零
        engine.step(6_000L + 121_000L, inManaged = false)
        val back = engine.step(6_000L + 122_000L, inManaged = true)
        assertEquals(0, engine.snapshot().sessionCount)
        assertEquals(EngineMode.MONITORING, back.mode)

        // 离开时间不足：保留计数
        engine.step(200_000L, violation = ViolationType.TOO_CLOSE)
        engine.step(205_000L, violation = ViolationType.TOO_CLOSE)
        assertEquals(1, engine.snapshot().sessionCount)
        engine.step(206_000L, inManaged = false)
        engine.step(230_000L, inManaged = true)
        assertEquals(1, engine.snapshot().sessionCount)
    }

    @Test
    fun `leaving managed app during forced rest pauses rest but keeps it running`() {
        val cfg = baseConfig.copy(confirmMs = 1_000L, cooldownMs = 0L, reminderLimit = 1, forcedRestMs = 10_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg, violation = ViolationType.TOO_CLOSE)
        assertEquals(EngineMode.FORCED_REST, engine.step(1_000L, cfg, violation = ViolationType.TOO_CLOSE).mode)

        val away = engine.step(3_000L, cfg, inManaged = false)
        assertEquals(EngineMode.FORCED_REST, away.mode)
        assertEquals(OverlayKind.NONE, away.overlay.kind)

        // 倒计时按真实时间继续走，超过结束时间回来后已结束
        val back = engine.step(12_000L, cfg, inManaged = true)
        assertEquals(EngineMode.MONITORING, back.mode)
        assertEquals(0, engine.snapshot().sessionCount)
    }

    @Test
    fun `no face is not a violation and logs after 30 seconds`() {
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, violation = null, hasFace = false)
        val mid = engine.step(29_000L, violation = null, hasFace = false)
        assertEquals(EngineMode.MONITORING, mid.mode)
        assertTrue(mid.events.none { it.type == RecordType.NO_FACE })
        val late = engine.step(30_000L, violation = null, hasFace = false)
        assertEquals(1, late.events.count { it.type == RecordType.NO_FACE })
        val later = engine.step(40_000L, violation = null, hasFace = false)
        assertTrue(later.events.none { it.type == RecordType.NO_FACE })
    }

    @Test
    fun `guard disabled goes idle and hides overlays`() {
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, violation = ViolationType.TOO_CLOSE)
        engine.step(5_000L, violation = ViolationType.TOO_CLOSE)
        val out = engine.step(6_000L, guardEnabled = false)
        assertEquals(EngineMode.IDLE, out.mode)
        assertEquals(OverlayKind.NONE, out.overlay.kind)
        assertFalse(out.cameraNeeded)
    }

    @Test
    fun `time lock takes precedence over soft reminder`() {
        val cfg = baseConfig.copy(dailyLimitMs = 5_000L, confirmMs = 1_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg, violation = ViolationType.TOO_CLOSE)
        var out = engine.step(1_000L, cfg, violation = ViolationType.TOO_CLOSE)
        assertEquals(EngineMode.REMINDING, out.mode)
        // 持续违规 + 时长到达上限 → 时长锁优先
        for (t in 1_250L..5_000L step 250L) {
            out = engine.step(t, cfg, violation = ViolationType.TOO_CLOSE)
        }
        assertEquals(EngineMode.TIME_LOCK, out.mode)
        assertEquals(OverlayKind.TIME_LOCK, out.overlay.kind)
        assertFalse(out.cameraNeeded)
    }

    @Test
    fun `time lock hides overlay when leaving managed app but keeps state`() {
        val cfg = baseConfig.copy(dailyLimitMs = 2_000L)
        val engine = GuardEngine(PersistedState(dayKey = today))
        engine.step(0, cfg)
        for (t in 250L..2_000L step 250L) engine.step(t, cfg)
        assertEquals(EngineMode.TIME_LOCK, engine.step(2_250L, cfg).mode)

        val away = engine.step(2_500L, cfg, inManaged = false)
        assertEquals(EngineMode.TIME_LOCK, away.mode)
        assertEquals(OverlayKind.NONE, away.overlay.kind)

        val back = engine.step(10_000L, cfg, inManaged = true)
        assertEquals(EngineMode.TIME_LOCK, back.mode)
        assertEquals(OverlayKind.TIME_LOCK, back.overlay.kind)
    }
}
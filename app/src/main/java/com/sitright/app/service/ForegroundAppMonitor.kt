package com.sitright.app.service

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * 通过 UsageStatsManager 轮询识别当前前台应用（需“使用情况访问”权限）。
 */
class ForegroundAppMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val usm = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    private var lastQueryEnd = 0L
    private var lastForeground: String? = null

    fun hasPermission(): Boolean {
        return try {
            val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName,
            )
            if (mode == AppOpsManager.MODE_ALLOWED) return true
            // 部分 ROM 的 AppOps 返回值不可靠，用实际查询兜底
            val now = System.currentTimeMillis()
            !usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 60_000, now).isNullOrEmpty()
        } catch (_: Throwable) {
            false
        }
    }

    fun reset() {
        lastQueryEnd = 0L
        lastForeground = null
    }

    /** 返回最近一个处于前台（ACTIVITY_RESUMED）的包名；未知返回 null。 */
    fun foregroundPackage(nowWall: Long = System.currentTimeMillis()): String? {
        val now = nowWall
        if (lastQueryEnd == 0L) {
            lastQueryEnd = now - 60_000L
        }
        val begin = (lastQueryEnd - 1_000L).coerceAtLeast(0L)
        try {
            val events = usm.queryEvents(begin, now)
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && !e.packageName.isNullOrEmpty()) {
                    lastForeground = e.packageName
                }
            }
        } catch (_: Throwable) {
            // 忽略查询失败，沿用上一次结果
        }
        lastQueryEnd = now
        if (lastForeground == null) {
            try {
                val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 24 * 3600_000L, now)
                lastForeground = stats?.maxByOrNull { it.lastTimeUsed }?.packageName
            } catch (_: Throwable) {
                // ignore
            }
        }
        return lastForeground
    }
}
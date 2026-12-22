package com.sitright.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.sitright.app.model.Baseline
import com.sitright.app.model.ChildProfile

/**
 * 孩子档案与个人几何基准（SQLite）。
 * 只存统计量（中位数与 MAD），不存任何图像或人脸特征。
 */
class ProfileStore private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private var cachedKey: String? = null
    private var cachedBaseline: Baseline? = null

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE profiles (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE baselines (
                profile_id INTEGER NOT NULL,
                orientation TEXT NOT NULL,
                ratio REAL NOT NULL,
                roll REAL NOT NULL,
                pitch REAL NOT NULL,
                yaw REAL NOT NULL,
                center_x REAL NOT NULL,
                center_y REAL NOT NULL,
                ratio_mad REAL NOT NULL,
                roll_mad REAL NOT NULL,
                pitch_mad REAL NOT NULL,
                yaw_mad REAL NOT NULL,
                center_x_mad REAL NOT NULL,
                center_y_mad REAL NOT NULL,
                hold_seconds REAL NOT NULL,
                enrolled_at INTEGER NOT NULL,
                PRIMARY KEY (profile_id, orientation)
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // v2：人脸引擎由 ML Kit 换成 MediaPipe Face Landmarker，ratio 口径与角度定义变化，
            // 旧基准不再可比，清空基准要求重新录入（档案本身保留）。
            db.execSQL("DELETE FROM baselines")
        }
        if (oldVersion < 3) {
            // v3：ratio 由“人脸宽 / 旋转后画面宽”改为“人脸宽 / 画面长边”，横竖屏统一口径。
            // 横屏画面宽即长边，数值不变；竖屏渲染宽为短边，按 3/4 换算。
            db.execSQL("UPDATE baselines SET ratio = ratio * 0.75, ratio_mad = ratio_mad * 0.75 WHERE orientation = 'portrait'")
        }
    }

    fun listProfiles(): List<ChildProfile> {
        val out = ArrayList<ChildProfile>()
        readableDatabase.query("profiles", arrayOf("id", "name", "created_at"), null, null, null, null, "id ASC")
            .use { c ->
                while (c.moveToNext()) {
                    out += ChildProfile(c.getLong(0), c.getString(1), c.getLong(2))
                }
            }
        return out
    }

    fun createProfile(name: String): ChildProfile {
        val now = System.currentTimeMillis()
        val id = writableDatabase.insert("profiles", null, ContentValues().apply {
            put("name", name)
            put("created_at", now)
        })
        return ChildProfile(id, name, now)
    }

    fun deleteProfile(profileId: Long) {
        writableDatabase.delete("baselines", "profile_id = ?", arrayOf(profileId.toString()))
        writableDatabase.delete("profiles", "id = ?", arrayOf(profileId.toString()))
        cachedKey = null
        cachedBaseline = null
    }

    fun getBaseline(profileId: Long, orientation: String): Baseline? {
        if (profileId <= 0L) return null
        val key = "$profileId/$orientation"
        if (key == cachedKey) return cachedBaseline
        var result: Baseline? = null
        readableDatabase.query(
            "baselines",
            arrayOf(
                "ratio", "roll", "pitch", "yaw", "center_x", "center_y",
                "ratio_mad", "roll_mad", "pitch_mad", "yaw_mad", "center_x_mad", "center_y_mad",
                "hold_seconds", "enrolled_at",
            ),
            "profile_id = ? AND orientation = ?",
            arrayOf(profileId.toString(), orientation),
            null, null, null, "1",
        ).use { c ->
            if (c.moveToFirst()) {
                result = Baseline(
                    ratio = c.getFloat(0),
                    rollDeg = c.getFloat(1),
                    pitchDeg = c.getFloat(2),
                    yawDeg = c.getFloat(3),
                    centerXRatio = c.getFloat(4),
                    centerYRatio = c.getFloat(5),
                    ratioMad = c.getFloat(6),
                    rollMad = c.getFloat(7),
                    pitchMad = c.getFloat(8),
                    yawMad = c.getFloat(9),
                    centerXMad = c.getFloat(10),
                    centerYMad = c.getFloat(11),
                    holdSeconds = c.getFloat(12),
                    enrolledAtWall = c.getLong(13),
                )
            }
        }
        cachedKey = key
        cachedBaseline = result
        return result
    }

    fun saveBaseline(profileId: Long, orientation: String, b: Baseline) {
        val values = ContentValues().apply {
            put("profile_id", profileId)
            put("orientation", orientation)
            put("ratio", b.ratio)
            put("roll", b.rollDeg)
            put("pitch", b.pitchDeg)
            put("yaw", b.yawDeg)
            put("center_x", b.centerXRatio)
            put("center_y", b.centerYRatio)
            put("ratio_mad", b.ratioMad)
            put("roll_mad", b.rollMad)
            put("pitch_mad", b.pitchMad)
            put("yaw_mad", b.yawMad)
            put("center_x_mad", b.centerXMad)
            put("center_y_mad", b.centerYMad)
            put("hold_seconds", b.holdSeconds)
            put("enrolled_at", b.enrolledAtWall)
        }
        writableDatabase.insertWithOnConflict("baselines", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        cachedKey = null
        cachedBaseline = null
    }

    companion object {
        private const val DB_NAME = "profiles.db"
        private const val DB_VERSION = 3

        @Volatile
        private var instance: ProfileStore? = null

        fun get(context: Context): ProfileStore =
            instance ?: synchronized(this) {
                instance ?: ProfileStore(context).also { instance = it }
            }
    }
}
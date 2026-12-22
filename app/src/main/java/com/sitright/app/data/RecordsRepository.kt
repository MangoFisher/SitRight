package com.sitright.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.sitright.app.model.RecordEvent
import com.sitright.app.model.RecordType
import com.sitright.app.model.ViolationType

data class RecordRow(
    val id: Long,
    val timestampWall: Long,
    val type: RecordType,
    val violation: ViolationType?,
    val note: String?,
)

/** 提醒 / 加时 / 锁定的文本记录，仅存文本，不存任何图像。 */
class RecordsRepository private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_RECORDS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                type TEXT NOT NULL,
                violation TEXT,
                note TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_records_ts ON $TABLE_RECORDS(ts)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun insert(event: RecordEvent) {
        val ts = if (event.timestampWall > 0L) event.timestampWall else System.currentTimeMillis()
        val values = ContentValues().apply {
            put("ts", ts)
            put("type", event.type.name)
            put("violation", event.violation?.name)
            put("note", event.note)
        }
        writableDatabase.insert(TABLE_RECORDS, null, values)
        pruneOlderThan(30L * 24 * 60 * 60 * 1000)
    }

    fun queryRecent(limit: Int = 500): List<RecordRow> {
        val rows = ArrayList<RecordRow>()
        readableDatabase.query(
            TABLE_RECORDS,
            arrayOf("id", "ts", "type", "violation", "note"),
            null, null, null, null,
            "ts DESC",
            limit.toString(),
        ).use { c ->
            while (c.moveToNext()) {
                val typeName = c.getString(2)
                val violationName = if (c.isNull(3)) null else c.getString(3)
                rows += RecordRow(
                    id = c.getLong(0),
                    timestampWall = c.getLong(1),
                    type = runCatching { RecordType.valueOf(typeName) }.getOrDefault(RecordType.REMINDER),
                    violation = parseViolation(violationName),
                    note = if (c.isNull(4)) null else c.getString(4),
                )
            }
        }
        return rows
    }

    /** 兼容旧记录：LYING_LOW / HEAD_DOWN / HEAD_TILT 统一映射为 BAD_POSTURE。 */
    private fun parseViolation(name: String?): ViolationType? = when (name) {
        null -> null
        ViolationType.TOO_CLOSE.name -> ViolationType.TOO_CLOSE
        ViolationType.BAD_POSTURE.name -> ViolationType.BAD_POSTURE
        "LYING_LOW", "HEAD_DOWN", "HEAD_TILT" -> ViolationType.BAD_POSTURE
        else -> null
    }

    fun clearAll() {
        writableDatabase.delete(TABLE_RECORDS, null, null)
    }

    private fun pruneOlderThan(maxAgeMs: Long) {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        writableDatabase.delete(TABLE_RECORDS, "ts < ?", arrayOf(cutoff.toString()))
    }

    companion object {
        private const val DB_NAME = "records.db"
        private const val DB_VERSION = 1
        private const val TABLE_RECORDS = "records"

        @Volatile
        private var instance: RecordsRepository? = null

        fun get(context: Context): RecordsRepository =
            instance ?: synchronized(this) {
                instance ?: RecordsRepository(context).also { instance = it }
            }
    }
}
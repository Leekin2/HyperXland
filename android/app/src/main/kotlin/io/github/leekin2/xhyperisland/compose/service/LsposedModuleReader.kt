package io.github.leekin2.xhyperisland.compose.service

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import io.github.leekin2.xhyperisland.data.LsposedDbSchema
import io.github.leekin2.xhyperisland.data.OriginalHyperIslandPolicy
import io.github.leekin2.xhyperisland.utils.RootShell
import java.io.File

/**
 * Reads LSPosed's `modules_config.db` strictly read-only via root by streaming a snapshot of the database
 * (and its `-wal` journal when present) into our app's private cache directory, then inspecting it with
 * Android's built-in SQLite engine. Never writes to `/data/adb/lspd` and does not require a `sqlite3` binary.
 */
internal object LsposedModuleReader {
    private const val DB_PATH = "/data/adb/lspd/config/modules_config.db"
    private const val MAX_DB_BYTES = 8 * 1024 * 1024
    private const val MAX_WAL_BYTES = 8 * 1024 * 1024
    private const val ROOT_TIMEOUT_MS = 2_500L
    private const val EXIT_MISSING = 44
    private const val PER_USER_RANGE = 100_000

    internal data class SnapshotBytes(
        val db: ByteArray,
        val wal: ByteArray,
    )

    /**
     * Returns whether [modulePkg] is enabled in LSPosed and scoped to [targetPkg] for the current user,
     * or null when root is unavailable, timed out, or the database could not be read/understood.
     */
    fun isModuleActiveForTarget(
        context: Context,
        modulePkg: String = OriginalHyperIslandPolicy.PACKAGE_NAME,
        targetPkg: String = OriginalHyperIslandPolicy.SYSTEM_UI_PACKAGE,
    ): Boolean? {
        val result = RootShell.run(
            command = readSnapshotCommand(),
            timeoutMs = ROOT_TIMEOUT_MS,
            maxStdoutBytes = MAX_DB_BYTES + MAX_WAL_BYTES + 128,
        ) ?: return null
        if (result.exitCode != 0) return null
        val snapshot = parseSnapshotPayload(result.stdout) ?: return null
        val userId = Process.myUid() / PER_USER_RANGE
        return inspectSnapshot(context, snapshot, modulePkg, targetPkg, userId)
    }

    internal fun readSnapshotCommand(): String =
        "DB=''; " +
            "for p in '/proc/1/root$DB_PATH' '$DB_PATH'; do " +
            "[ -r \"\$p\" ] && { DB=\"\$p\"; break; }; " +
            "done; " +
            "[ -n \"\$DB\" ] || exit $EXIT_MISSING; " +
            "s1=\$(wc -c < \"\$DB\" | tr -d ' \\t\\r\\n'); " +
            "if [ -r \"\$DB-wal\" ]; then s2=\$(wc -c < \"\$DB-wal\" | tr -d ' \\t\\r\\n'); else s2=0; fi; " +
            "[ \"\$s1\" -gt 0 ] && [ \"\$s1\" -le $MAX_DB_BYTES ] && [ \"\$s2\" -le $MAX_WAL_BYTES ] || exit 45; " +
            "printf '%s:%s\\n' \"\$s1\" \"\$s2\"; " +
            "head -c \"\$s1\" \"\$DB\"; " +
            "if [ \"\$s2\" -gt 0 ]; then head -c \"\$s2\" \"\$DB-wal\"; fi"

    internal fun parseSnapshotPayload(raw: ByteArray): SnapshotBytes? {
        val newlineIndex = raw.indexOf('\n'.code.toByte())
        if (newlineIndex <= 0 || newlineIndex > 64) return null
        val header = String(raw, 0, newlineIndex, Charsets.US_ASCII).trim()
        val parts = header.split(':')
        if (parts.size != 2) return null
        val dbSize = parts[0].toIntOrNull() ?: return null
        val walSize = parts[1].toIntOrNull() ?: return null
        if (dbSize <= 0 || dbSize > MAX_DB_BYTES || walSize < 0 || walSize > MAX_WAL_BYTES) return null
        val payloadStart = newlineIndex + 1
        if (raw.size < payloadStart + dbSize + walSize) return null
        val dbBytes = raw.copyOfRange(payloadStart, payloadStart + dbSize)
        val walBytes = if (walSize > 0) {
            raw.copyOfRange(payloadStart + dbSize, payloadStart + dbSize + walSize)
        } else {
            ByteArray(0)
        }
        return SnapshotBytes(db = dbBytes, wal = walBytes)
    }

    private fun inspectSnapshot(
        context: Context,
        snapshot: SnapshotBytes,
        modulePkg: String,
        targetPkg: String,
        userId: Int,
    ): Boolean? {
        val tempDir = File(context.cacheDir, "lsposed-ro-${System.nanoTime()}")
        if (!tempDir.mkdirs()) return null
        return try {
            val dbFile = File(tempDir, "modules_config.db")
            dbFile.writeBytes(snapshot.db)
            if (snapshot.wal.isNotEmpty()) {
                File(tempDir, "modules_config.db-wal").writeBytes(snapshot.wal)
            }
            // Only our private throwaway copy in cacheDir is opened; OPEN_READWRITE allows SQLite to
            // build the WAL index for the copied -wal journal without touching /data/adb/lspd.
            val flags = if (snapshot.wal.isNotEmpty()) {
                SQLiteDatabase.OPEN_READWRITE
            } else {
                SQLiteDatabase.OPEN_READONLY
            }
            SQLiteDatabase.openDatabase(dbFile.path, null, flags).use { db ->
                queryModuleActive(db, modulePkg, targetPkg, userId)
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private fun queryModuleActive(
        db: SQLiteDatabase,
        modulePkg: String,
        targetPkg: String,
        userId: Int,
    ): Boolean? {
        val tables = tableNames(db)
        val schema = OriginalHyperIslandPolicy.detectSchema(
            tables = tables,
            moduleColumns = if ("modules" in tables) columnNames(db, "modules") else emptySet(),
            moduleStateColumns = if ("modules_state" in tables) columnNames(db, "modules_state") else emptySet(),
            scopeColumns = if ("scope" in tables) columnNames(db, "scope") else emptySet(),
        )
        return when (schema) {
            LsposedDbSchema.V2 -> queryV2(db, modulePkg, targetPkg, userId)
            LsposedDbSchema.V1 -> queryV1(db, modulePkg, targetPkg, userId)
            LsposedDbSchema.UNKNOWN -> null
        }
    }

    private fun queryV2(
        db: SQLiteDatabase,
        modulePkg: String,
        targetPkg: String,
        userId: Int,
    ): Boolean {
        val enabled = db.rawQuery(
            "SELECT enabled FROM modules_state WHERE module_pkg_name = ? AND user_id = ? LIMIT 1",
            arrayOf(modulePkg, userId.toString()),
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) != 0 else false
        }
        if (!enabled) return false
        val scoped = db.rawQuery(
            "SELECT 1 FROM scope WHERE module_pkg_name = ? AND app_pkg_name = ? AND user_id = ? LIMIT 1",
            arrayOf(modulePkg, targetPkg, userId.toString()),
        ).use { cursor ->
            cursor.moveToFirst()
        }
        return OriginalHyperIslandPolicy.isActiveInLsposed(enabled, scoped)
    }

    private fun queryV1(
        db: SQLiteDatabase,
        modulePkg: String,
        targetPkg: String,
        userId: Int,
    ): Boolean {
        val row = db.rawQuery(
            "SELECT mid, enabled FROM modules WHERE module_pkg_name = ? LIMIT 1",
            arrayOf(modulePkg),
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) to (cursor.getInt(1) != 0) else null
        } ?: return false
        val (mid, enabled) = row
        if (!enabled) return false
        val scoped = db.rawQuery(
            "SELECT 1 FROM scope WHERE mid = ? AND app_pkg_name = ? AND user_id = ? LIMIT 1",
            arrayOf(mid.toString(), targetPkg, userId.toString()),
        ).use { cursor ->
            cursor.moveToFirst()
        }
        return OriginalHyperIslandPolicy.isActiveInLsposed(enabled, scoped)
    }

    private fun tableNames(db: SQLiteDatabase): Set<String> =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cursor ->
            buildSet {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }

    private fun columnNames(db: SQLiteDatabase, table: String): Set<String> =
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            buildSet {
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0) add(cursor.getString(nameIdx))
                }
            }
        }
}

package com.dinam.app.data

import androidx.core.content.edit
import android.content.Context
import android.net.Uri
import androidx.room.Room
import com.dinam.app.BuildConfig
import com.dinam.app.nowMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backup and data (RELEASE_1.1.0 §14). A backup is one zip file: `manifest.json` (format, version, database version,
 * app version, date), `dinam.db` (a copy of the database) and `settings.json`. Import checks the file and upgrades
 * an older database copy before anything on the phone is replaced; then it replaces everything in one transaction.
 */
object BackupRepo {
    const val FORMAT = "dinam-backup"
    /** The app's name was Dayflow before 1.1.0: its backups still import (format and database entry names). */
    private val OLD_FORMATS = setOf("dayflow-backup")
    private val DB_ENTRIES = setOf(DB_FILE, "dayflow.db")
    const val VERSION = 1
    private const val DB_VERSION = 8

    /** What a backup file holds, shown before it replaces anything. */
    data class Info(val exportedAt: Long, val appVersion: String, val routines: Int, val habits: Int, val tasks: Int, val meds: Int, val days: Int)

    sealed interface Check { data class Ok(val info: Info) : Check; data object Bad : Check; data object Newer : Check }

    private fun importDir(ctx: Context) = File(ctx.cacheDir, "import").apply { mkdirs() }

    /** Writes everything to [uri] (a file the person chose). */
    suspend fun export(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        // a consistent, compacted snapshot (keeps user_version, so import knows the schema); works for any database, even in memory
        val file = File(importDir(ctx), "export-snapshot.db").apply { delete() }
        try {
            Repo.db.openHelper.writableDatabase.execSQL("VACUUM INTO ?", arrayOf<Any>(file.path))
            val manifest = JSONObject().put("format", FORMAT).put("version", VERSION).put("db", DB_VERSION)
                .put("app", BuildConfig.VERSION_NAME).put("exportedAt", nowMs())
            val stream = ctx.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("can't write to $uri")
            stream.use { out ->
                ZipOutputStream(out).use { z ->
                    z.putNextEntry(ZipEntry("manifest.json")); z.write(manifest.toString(2).toByteArray()); z.closeEntry()
                    z.putNextEntry(ZipEntry(DB_FILE)); file.inputStream().use { it.copyTo(z) }; z.closeEntry()
                    z.putNextEntry(ZipEntry("settings.json")); z.write(SettingsRepo.store.toJson().toString(2).toByteArray()); z.closeEntry()
                }
            }
        } catch (e: Exception) {
            // no half-written or empty backup left behind for someone to restore later (TC-BKP-023); the caller says
            // "Couldn't export"
            runCatching { android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri) }
            throw e
        } finally { file.delete() }
        SettingsRepo.store.lastExport(nowMs())
    }

    /**
     * Reads and checks a backup file without changing anything: right format, a database this app can open (an older
     * one is upgraded in the copy). On success the checked copy waits in the cache for [import].
     */
    suspend fun inspect(ctx: Context, uri: Uri): Check = withContext(Dispatchers.IO) {
        val dir = importDir(ctx); dir.listFiles()?.forEach { it.delete() }
        var manifest: JSONObject? = null
        try {
            (ctx.contentResolver.openInputStream(uri) ?: return@withContext Check.Bad).use { inp -> ZipInputStream(inp).use { z ->
                generateSequence { z.nextEntry }.forEach { e ->
                    when (e.name) {
                        "manifest.json" -> manifest = JSONObject(z.readBytes().decodeToString())
                        in DB_ENTRIES -> File(dir, "backup.db").outputStream().use { z.copyTo(it) }
                        "settings.json" -> File(dir, "settings.json").writeBytes(z.readBytes())
                    }
                }
            } }
        } catch (e: Exception) { com.dinam.app.logError("backup file unreadable", e); return@withContext Check.Bad }
        val m = manifest ?: return@withContext Check.Bad
        if (m.optString("format").let { it != FORMAT && it !in OLD_FORMATS } || !File(dir, "backup.db").exists()) return@withContext Check.Bad
        if (m.optInt("version") > VERSION || m.optInt("db") > DB_VERSION) return@withContext Check.Newer
        // open the copy with the app's own migrations: an older backup is upgraded here, a damaged one fails here
        val path = File(dir, "backup.db").path
        try {
            val room = Room.databaseBuilder(ctx, Db::class.java, path).addMigrations(*ALL_MIGRATIONS).openHelperFactory(KeepDamagedFactory()).build()
            try {
                val d = room.dao()
                val info = Info(m.optLong("exportedAt"), m.optString("app"), d.routinesOnce().size, d.habitsOnce().count { it.id != WATER_ID },
                    d.tasksOnce().size, d.medsOnce().size, (d.logsOnce().map { it.date } + d.runsOnce().map { it.date }).toSet().size)
                Check.Ok(info)
            } finally { room.close() }
        } catch (e: Exception) { com.dinam.app.logError("backup database can't be opened", e); Check.Bad }
    }

    /** Replaces everything on the phone with the backup [inspect] checked. */
    suspend fun import(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        val dir = importDir(ctx); val file = File(dir, "backup.db"); if (!file.exists()) return@withContext false
        // F-DAT-05: the data and the settings change together or not at all. The settings file is read first (a bad one
        // stops the import before anything changes) and kept in files/; the database copy marks itself "settings
        // pending" in the same transaction, and finishImport applies them. Stopped after the copy, the next start
        // finishes it; stopped before, the old data and settings are both kept
        val settings = File(dir, "settings.json").takeIf { it.exists() }?.readText()
        settings?.let { SettingsRepo.store.check(JSONObject(it)) }
        pendingSettings(ctx).delete(); settings?.let { pendingSettings(ctx).writeText(it) }
        val db = Repo.db.openHelper.writableDatabase
        // The backup is read through its own read-only connection, not ATTACH: on Android 12 and 13 an ATTACH turns off
        // write-ahead logging, which reopens every connection (and empties an in-memory database).
        android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { b ->
            fun names(q: android.database.Cursor) = q.use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            val tables = names(db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' " +
                "AND name NOT IN ('android_metadata', 'room_master_table')"))
            val inBackup = names(b.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null)).toSet()
            fun cols(c: android.database.Cursor) = c.use { buildList { while (it.moveToNext()) add(it.getString(1)) } }
            db.beginTransaction()
            try {
                tables.forEach { t ->
                    db.execSQL("DELETE FROM `$t`")
                    if (t !in inBackup) return@forEach
                    // the columns both versions have (an older backup was upgraded in inspect, so normally all of them)
                    val shared = cols(db.query("PRAGMA table_info(`$t`)")).intersect(cols(b.rawQuery("PRAGMA table_info(`$t`)", null)).toSet()).toList()
                    if (shared.isEmpty()) return@forEach
                    b.rawQuery("SELECT ${shared.joinToString(",") { "`$it`" }} FROM `$t`", null).use { c ->
                        while (c.moveToNext()) {
                            val v = android.content.ContentValues()
                            shared.forEachIndexed { i, col ->
                                when (c.getType(i)) {
                                    android.database.Cursor.FIELD_TYPE_NULL -> v.putNull(col)
                                    android.database.Cursor.FIELD_TYPE_INTEGER -> v.put(col, c.getLong(i))
                                    android.database.Cursor.FIELD_TYPE_FLOAT -> v.put(col, c.getDouble(i))
                                    android.database.Cursor.FIELD_TYPE_BLOB -> v.put(col, c.getBlob(i))
                                    else -> v.put(col, c.getString(i))
                                }
                            }
                            db.insert("`$t`", android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE, v)
                        }
                    }
                }
                db.insert("notified", android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
                    android.content.ContentValues().apply { put("nkey", IMPORT_PENDING); put("ts", nowMs()) })
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        // these writes went round Room's own transactions: tell the screens' queries the tables changed
        Repo.db.invalidationTracker.refreshVersionsAsync()
        finishImport(ctx)
        // the replaced rows' space goes back (R8); only tidying, so a full phone doesn't fail the import (TC-BKP-026)
        runCatching { db.execSQL("VACUUM") }.onFailure { com.dinam.app.logError("vacuum after import", it) }
        dir.listFiles()?.forEach { it.delete() }
        Repo.touch(); true
    }

    /**
     * The second half of an import: the settings that came with the data, once the data is in. Runs right after the
     * copy, and at every start in case Android stopped Dinam in between (F-DAT-05). Does nothing when no import is
     * pending; a settings file left from an import that never finished its copy is thrown away.
     */
    suspend fun finishImport(ctx: Context) = withContext(Dispatchers.IO) {
        val pending = pendingSettings(ctx)
        if (Repo.dao.notified().none { it.key == IMPORT_PENDING }) { pending.delete(); return@withContext }
        pending.takeIf { it.exists() }?.let { SettingsRepo.store.fromJson(JSONObject(it.readText())) }
        SettingsRepo.store.welcome(true, SettingsRepo.current().welcomeAnswers)   // a restored phone doesn't need the welcome again
        Repo.dao.delNotified(IMPORT_PENDING); pending.delete()
    }
    private const val IMPORT_PENDING = "import:settings-pending"
    private fun pendingSettings(ctx: Context) = File(ctx.filesDir, "import-settings.json")

    /**
     * The raw database files (main file and write-ahead log), zipped to [uri]. Used when the database can't be opened
     * (A6): nothing is read through Room, so it works even when an upgrade failed.
     */
    suspend fun exportRawFiles(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val main = ctx.getDatabasePath(DB_FILE)
        val stream = ctx.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("can't write to $uri")
        stream.use { out ->
            ZipOutputStream(out).use { z ->
                listOf(main, File(main.path + "-wal"), File(main.path + "-shm")).filter { it.exists() }.forEach { f ->
                    z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
                }
                z.putNextEntry(ZipEntry("settings.json")); z.write(SettingsRepo.store.toJson().toString(2).toByteArray()); z.closeEntry()
            }
        }
    }

    /** Tasks and days of history on the phone (Backup and data). */
    suspend fun counts(): Pair<Int, Int> = Repo.dao.taskCount() to Repo.dao.historyDays()

    /** Check my data: counts everything and removes rows that point at something deleted. Returns how many were fixed. */
    suspend fun check(): Int {
        val dao = Repo.dao; var fixed = 0
        val routines = dao.routinesOnce().map { it.id }.toSet(); val habits = dao.habitsOnce().map { it.id }.toSet()
        val tasks = dao.tasksOnce().map { it.id }.toSet(); val meds = dao.medsOnce().map { it.id }.toSet()
        val runs = dao.runsOnce().map { it.id }.toSet(); val kinds = dao.kindsOnce().map { it.id }.toSet()
        dao.stepsOnce().filter { it.momentId !in routines }.forEach { dao.delStep(it.id); fixed++ }
        dao.itemsOnce().filter { it.taskId !in tasks }.forEach { dao.delItem(it.id); fixed++ }
        // a deleted habit's logs stay for its past days (plan history); only logs of habits never known go
        val known = habits + dao.versionsOnce().filter { it.kind == H_HABIT }.map { it.itemId }
        dao.logsOnce().filter { it.habitId !in known }.forEach { dao.delLog(it.date, it.habitId); fixed++ }
        dao.medTimesOnce().filter { it.medId !in meds }.forEach { dao.delTimesOf(it.medId); fixed++ }
        // a DAO call: off the main thread (A8)
        dao.missedOnce().filter { it.runId !in runs }.map { it.runId }.distinct().forEach { dao.delMissedOf(it); fixed++ }
        dao.kindChangesOnce().filter { it.kindId !in kinds }.forEach { dao.delKindChange(it.date); fixed++ }
        // a deleted routine's skips stay while plan history keeps it on its past days, so those scores don't change (B5)
        val knownRoutines = routines + dao.versionsOnce().filter { it.kind == H_ROUTINE }.map { it.itemId }
        dao.skipsOnce().filter { it.momentId !in knownRoutines }.forEach { dao.delSkip(it.momentId, it.date); fixed++ }
        dao.activeOnce()?.let { if (it.momentId !in routines) { dao.clearActive(); fixed++ } }
        dao.pausedOnce().filter { it.momentId !in routines }.forEach { dao.delActiveRow(it.id); fixed++ }
        Repo.touch(); return fixed
    }

    /** Android phone backup switch, read by [com.dinam.app.DinamBackupAgent] (which runs without the app's DataStore). */
    fun androidBackupOn(ctx: Context) = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE).getBoolean("android_backup", true)
    fun setAndroidBackup(ctx: Context, on: Boolean) = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE).edit { putBoolean("android_backup", on) }
}

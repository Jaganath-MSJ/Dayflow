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
        file.delete()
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
            val room = Room.databaseBuilder(ctx, Db::class.java, path).addMigrations(*ALL_MIGRATIONS).build()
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
        val db = Repo.db.openHelper.writableDatabase
        db.execSQL("ATTACH DATABASE ? AS b", arrayOf(file.path))
        try {
            val tables = mutableListOf<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' " +
                "AND name NOT IN ('android_metadata', 'room_master_table')").use {
                while (it.moveToNext()) tables += it.getString(0) }
            fun cols(schema: String,
                t: String) = db.query("PRAGMA $schema.table_info(`$t`)").use { c -> buildList { while (c.moveToNext()) add(c.getString(1)) } }
            db.beginTransaction()
            try {
                tables.forEach { t ->
                    db.execSQL("DELETE FROM main.`$t`")
                    val shared = cols("main", t).intersect(cols("b", t).toSet())
                    if (shared.isNotEmpty()) { val c = shared.joinToString(",") { "`$it`" }
                        db.execSQL("INSERT INTO main.`$t` ($c) SELECT $c FROM b.`$t`") }
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        } finally { db.execSQL("DETACH DATABASE b") }
        db.execSQL("VACUUM")   // the replaced rows' space goes back (R8)
        // these writes went round Room's own transactions: tell the screens' queries the tables changed
        Repo.db.invalidationTracker.refreshVersionsAsync()
        File(dir, "settings.json").takeIf { it.exists() }?.let { SettingsRepo.store.fromJson(JSONObject(it.readText())) }
        SettingsRepo.store.welcome(true, SettingsRepo.current().welcomeAnswers)   // a restored phone doesn't need the welcome again
        dir.listFiles()?.forEach { it.delete() }
        Repo.touch(); true
    }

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
        Repo.touch(); return fixed
    }

    /** Android phone backup switch, read by [com.dinam.app.DinamBackupAgent] (which runs without the app's DataStore). */
    fun androidBackupOn(ctx: Context) = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE).getBoolean("android_backup", true)
    fun setAndroidBackup(ctx: Context, on: Boolean) = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE).edit { putBoolean("android_backup", on) }
}

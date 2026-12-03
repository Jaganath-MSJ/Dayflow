package com.dayflow.app

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import com.dayflow.app.data.BackupRepo

/**
 * Android phone backup (Auto Backup to the person's own Google account), with the in-app switch in Settings ›
 * Backup and data: when it's off, nothing is backed up. What is included is in res/xml/data_extraction_rules.xml.
 */
class DayflowBackupAgent : BackupAgent() {
    override fun onFullBackup(data: FullBackupDataOutput) {
        if (!BackupRepo.androidBackupOn(this)) return
        checkpoint()
        super.onFullBackup(data)
    }

    /**
     * Moves the newest writes from the write-ahead log (dayflow.db-wal, not backed up) into dayflow.db, so the backup
     * has them (C7). Its own connection: the agent may run without the app's Application, and SQLite allows several.
     */
    private fun checkpoint() {
        val f = getDatabasePath("dayflow.db"); if (!f.exists()) return
        try {
            android.database.sqlite.SQLiteDatabase.openDatabase(f.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            }
        } catch (e: Exception) { logError("backup checkpoint", e) }   // back up what's in the main file anyway
    }
    // key-value backup isn't used (fullBackupOnly)
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) {}
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) {}
}

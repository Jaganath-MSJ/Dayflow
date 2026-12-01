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
    override fun onFullBackup(data: FullBackupDataOutput) { if (BackupRepo.androidBackupOn(this)) super.onFullBackup(data) }
    // key-value backup isn't used (fullBackupOnly)
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) {}
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) {}
}

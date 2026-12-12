package com.dinam.app.data

import android.content.Context
import com.dinam.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Medicine doses: taken, snoozed and due. */
object MedicineRepo {
    private val dao get() = Repo.dao

    val meds get() = dao.meds()
    val medLogs get() = dao.medLogs()
    /** every dose time of every medicine (DB v6 rows) */
    val medTimes get() = dao.medTimes()

    /** Saves a medicine and replaces its dose times ("HH:mm", already checked). */
    suspend fun save(m: Medicine, times: List<String>) {
        Repo.tx { dao.putMed(m); dao.delTimesOf(m.id); times.distinct().forEach { dao.putMedTime(MedTime(m.id, it)) } }
        Repo.touch()   // re-plan reminders and the exact alarm now, not at the next 15-minute pass (B3)
    }
    /** Turns a medicine's reminders on or off. */
    suspend fun setEnabled(m: Medicine, on: Boolean) { dao.putMed(m.copy(enabled = on)); Repo.touch() }
    suspend fun delete(id: String) { Repo.tx { dao.delMed(id); dao.delTimesOf(id) }; Repo.touch() }
    /** MedLog rows are per dose: medId is "<medicineId>@<HH:mm>" so taking 09:00 doesn't hide 21:00. */
    fun doseKey(medId: String, time: String) = "$medId@$time"
    fun medNotifKey(medId: String, date: String, time: String) = "med:$medId:$date:$time"
    suspend fun doseTaken(medId: String, time: String, date: String = today()) =
        dao.medLog(date, doseKey(medId, time))?.takenAt != null
    suspend fun markTaken(medId: String, time: String) {
        val t = today(); val k = doseKey(medId, time)
        dao.putMedLog(MedLog(t, k, nowMs(), null)); dao.delSnooze(medNotifKey(medId, t, time))
        Repo.effects.cancelReminder(medNotifKey(medId, t, time)); Repo.touch()
    }
    suspend fun snooze(key: String, minutes: Int) {
        dao.delNotified(key); dao.putSnooze(Snooze(key, nowMs() + minutes * 60000L))
        Repo.effects.cancelReminder(key)   // also from the Today card, not only the notification's button (TC-TOD-045)
        Repo.touch()
        Repo.effects.wakeLater(key, minutes)
    }
}

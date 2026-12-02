package com.dayflow.app.data

import android.content.Context
import com.dayflow.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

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
    suspend fun delete(id: String) { Repo.tx { dao.delMed(id); dao.delTimesOf(id) }; Repo.touch() }
    /** MedLog rows are per dose: medId is "<medicineId>@<HH:mm>" so taking 09:00 doesn't hide 21:00. */
    fun doseKey(medId: String, time: String) = "$medId@$time"
    fun medNotifKey(medId: String, date: String, time: String) = "med:$medId:$date:$time"
    suspend fun doseTaken(medId: String, time: String, date: String = today()) =
        dao.medLog(date, doseKey(medId, time))?.takenAt != null
    suspend fun markTaken(medId: String, time: String) {
        val t = today(); val k = doseKey(medId, time)
        dao.putMedLog(MedLog(t, k, nowMs(), null)); dao.delSnooze(medNotifKey(medId, t, time))
        com.dayflow.app.notify.Notifier.cancel(Repo.app, medNotifKey(medId, t, time)); Repo.touch()
    }
    suspend fun snooze(key: String, minutes: Int) {
        dao.delNotified(key); dao.putSnooze(Snooze(key, nowMs() + minutes * 60000L)); Repo.touch()
        com.dayflow.app.notify.runAfter(Repo.app, key, minutes)  // periodic worker is 15 min; wake precisely for short snoozes
    }
    suspend fun medDue(): List<Pair<Medicine, String>> {
        val t = today(); val nm = nowMin(); val out = mutableListOf<Pair<Medicine, String>>()
        val now = nowMs(); val snoozed = dao.snoozes().filter { it.until > now }.map { it.key }.toSet()
        dao.medsOnce().filter { it.enabled }.forEach { m ->
            dao.timesOf(m.id).forEach { tm ->
                val x = tmin(tm) ?: return@forEach
                if (x <= nm && !doseTaken(m.id, tm) && medNotifKey(m.id, t, tm) !in snoozed) out.add(m to tm)
            }
        }
        return out
    }
}

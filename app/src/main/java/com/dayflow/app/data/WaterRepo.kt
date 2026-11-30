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

/** Water: the built-in "water" habit (glasses today) and when the next water reminder is due. */
object WaterRepo {
    private val dao get() = Repo.dao

    suspend fun water() = dao.habit("water")
    suspend fun addWater(delta: Int) {
        val h = water() ?: return
        HabitRepo.setLog(today(), "water", (HabitRepo.logVal(today(), "water") + delta).coerceIn(0, h.goal))
    }
    suspend fun setWater(n: Int) { val h = water() ?: return; HabitRepo.setLog(today(), "water", n.coerceIn(0, h.goal)) }
    suspend fun nextWater(): Int? {
        val h = water() ?: return null
        if (HabitRepo.logVal(today(), "water") >= h.goal) return null
        val pp = SettingsRepo.current(); val st = tmin(pp.waterStart) ?: return null; val en = tmin(pp.waterEnd) ?: return null
        if (pp.waterInterval <= 0) return null
        val nm = nowMin()
        if (nm < st) return st
        val slot = st + ((nm - st) / pp.waterInterval + 1) * pp.waterInterval
        return if (slot <= en) slot else null
    }
}

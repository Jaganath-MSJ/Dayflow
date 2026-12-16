package com.dinam.app

import com.dinam.app.data.*
import com.dinam.app.rules.dowOf
import java.time.LocalDate

/**
 * Test-only fixture: reproduces exactly what early test builds wrote on first launch (the app no longer ships it).
 * [installOffset] is the install day relative to today (0 = installed today, -3 = three days ago).
 */
object TestData {
    /** [n] days after [base] days from today (by the app clock), and that routine's time in ms. */
    private fun day(base: Int, n: Int): LocalDate = LocalDate.parse(today()).plusDays((base + n).toLong())
    private fun LocalDate.ms(): Long = startOfDayMs(toString()) + (nowMs() - startOfDayMs(today()))

    /** A finished routine as the app stores it since DB v6: the run, plus one row per step left unticked. */
    private suspend fun run(momentId: String, d: String, ts: Long, done: Int, total: Int, unchecked: String) {
        val r = RoutineRun(uid(), momentId, d, ts, done, total, ""); Repo.dao.putRun(r)
        uncsv(unchecked).forEachIndexed { i, t -> Repo.dao.putMissed(RunMissed(r.id, i, t)) }
    }

    /** Medicine as stored since DB v6: the medicine plus its dose times as rows ("|"-separated here for brevity). */
    suspend fun putMed(id: String, name: String, times: String) =
        MedicineRepo.save(Medicine(id, name, "1", 10, false, true, nowMs()), uncsv(times))

    suspend fun legacySeed(installOffset: Int = 0) {
        val dao = Repo.dao
        val inst = day(installOffset, 0).toString(); val now = day(installOffset, 0).ms()
        listOf(
            Habit("water","Drink water","💧","#39D0D8",HabitType.Count,8 * V6_GLASS_ML,"ml","0|1|2|3|4|5|6",null,true,0),
            Habit("walk","Morning walk","🚶","#4ADE80",HabitType.Tick,1,"","0|1|2|3|4|5|6","06:45",true,1),
            Habit("meditate","Meditate 10 min","🧘","#5EA8FF",HabitType.Tick,1,"","0|1|2|3|4|5|6","07:15",true,2),
            Habit("gym","Gym workout","🏋️","#FF8A5C",HabitType.Tick,1,"","1|3|5|6","18:00",true,3),
            Habit("read","Read","📖","#8B7BFF",HabitType.Count,20,"pages","0|1|2|3|4|5|6","21:30",true,4),
            Habit("sleepby","Lights out by 11","🌙","#F472B6",HabitType.Tick,1,"","0|1|2|3|4|5|6","23:00",false,5)
        ).forEach { dao.putHabit(it) }
        for (i in 6 downTo 1) {
            val c = day(installOffset, -i); val d = c.toString(); val dw = dowOf(c)
            dao.putLog(HabitLog(d,"water",(5 + i % 4) * V6_GLASS_ML))
            dao.putLog(HabitLog(d,"walk",if (i % 5 == 0) 0 else 1))
            dao.putLog(HabitLog(d,"meditate",if (i % 3 == 0) 1 else 0))
            if (dw in listOf(1,3,5,6)) dao.putLog(HabitLog(d,"gym",if (i % 4 == 0) 0 else 1))
            dao.putLog(HabitLog(d,"read",8 + (i*2) % 13))
            val mins = 390 + (i*17) % 120
            dao.putSleep(SleepEntry(uid(), d, c.ms() - mins*60000L, c.ms(), mins))
            run("m-wake",d,c.ms(),5,5,"")
            run("m-home",d,c.ms(),4,5,"Log water")
            if (dw in 1..5) run("m-office",d,c.ms(),3,5,"ID card|Laptop + charger")
            if (i == 4 || i == 2) run("m-market",d,c.ms(),2,4,"Cloth bag|Wallet / UPI")
        }
        dao.putLog(HabitLog(inst,"water",3 * V6_GLASS_ML)); dao.putLog(HabitLog(inst,"walk",1)); dao.putLog(HabitLog(inst,"meditate",1))
        val ts = listOf(
            Task(uid(),"Prepare presentation",TaskKind.Checklist,inst,"10:30",null,Repeat.None,true,false,null,now-86400000,0),
            Task(uid(),"Pay electricity bill",TaskKind.Note,inst,"17:00",null,Repeat.None,true,false,null,now-86400000,1),
            Task(uid(),"Buy groceries",TaskKind.Checklist,null,null,"m-market",Repeat.None,false,false,null,now-7200000,2),
            Task(uid(),"Call mom",TaskKind.Note,null,"20:00",null,Repeat.Daily,true,false,null,now-3600000,3),
            Task(uid(),"Pick up vitamins",TaskKind.Note,null,null,"m-pharmacy",Repeat.None,false,false,null,now-3600000,4))
        ts.forEach { dao.putTask(it) }
        listOf("Draft slides" to true,"Rehearse once" to false,"Export PDF" to false).forEachIndexed { i, p ->
            dao.putItem(TaskItem(uid(), ts[0].id, p.first, p.second, i)) }
        listOf("Milk 1L","Eggs ×6","Vegetables","Fruits").forEachIndexed { i, s -> dao.putItem(TaskItem(uid(), ts[2].id, s, false, i)) }
        listOf(
            Routine("m-wake","wake",RoutineType.Routine,"I woke up","🌅","#FFB347",0,null,0),
            Routine("m-office","office",RoutineType.Routine,"Before office","🏢","#5EA8FF",0,null,1),
            Routine("m-home","home",RoutineType.Routine,"Back home","🏡","#4ADE80",0,null,2),
            Routine("m-sleep","sleep",RoutineType.Routine,"Going to sleep","🌙","#8B7BFF",0,null,3),
            Routine("m-market",null,RoutineType.Place,"Market","🛒","#F472B6",0,null,4),
            Routine("m-gym",null,RoutineType.Place,"Gym","🏋️","#FF8A5C",0,null,5),
            Routine("m-pharmacy",null,RoutineType.Place,"Pharmacy","💊","#39D0D8",0,null,6)
        ).forEach { dao.putRoutine(it) }
        dao.delStepsOf("m-wake"); dao.delStepsOf("m-office"); dao.delStepsOf("m-home"); dao.delStepsOf("m-sleep")
        mapOf(
            "m-wake" to listOf("Drink a glass of water","Brush & freshen up","5-minute stretch","Make the bed","Check today's plan"),
            "m-office" to listOf("ID card","Laptop + charger","Keys & wallet","Water bottle","Check today's meetings"),
            "m-home" to listOf("Wash up","Log water","Gym if scheduled","Family time","Prep tomorrow's bag"),
            "m-sleep" to listOf("Phone on charge","Set alarm","Review tomorrow","Lights off","Gratitude note"),
            "m-market" to listOf("Cloth bag","Shopping list","Wallet / UPI","Compare prices"),
            "m-gym" to listOf("Water bottle","Towel","Shoes check","Playlist"),
            "m-pharmacy" to listOf("Prescription slip","Wallet","Ask dosage")
        ).forEach { (k, l) -> l.forEachIndexed { i, s -> dao.putStep(RoutineStep(uid(), k, s, i)) } }
        dao.putMed(Medicine("med-example","Example medicine","1 tablet",10,true,false,now))
        listOf("09:00","21:00").forEach { dao.putMedTime(MedTime("med-example", it)) }
    }
}

/**
 * Waits up to 5 s for [cond]. The system posts and removes notifications asynchronously, so a check straight after
 * notify() or cancel() can see the old state.
 */
fun eventually(cond: () -> Boolean): Boolean {
    val end = System.currentTimeMillis() + 5_000
    while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(25) }
    return cond()
}

/** The day [n] days from today by the app clock ("yyyy-MM-dd"; negative = ago). */
fun dayFromToday(n: Int): String = LocalDate.parse(today()).plusDays(n.toLong()).toString()
/** Now by the app clock, moved [n] whole days (negative = ago), in ms. */
fun msFromNow(days: Int): Long = nowMs() + days * 86_400_000L

/**
 * How long a test waits for the app (a screen to appear, a tap's write to land). Generous: CI's emulator (GitHub, x86_64,
 * software rendering) is several times slower than a local one, and the first test of a run includes a cold start.
 * A wait ends as soon as its condition holds, so this only costs time when something is really wrong.
 */
const val UI_WAIT_MS = 20_000L

/**
 * The tests' clock: noon today, moving on in real time. The app day ends at 4 am, so tests that compare with the
 * calendar day would fail between midnight and 4 am (CI's emulator runs on UTC). Tests that need another time of day
 * set AppClock.now themselves and go back with [reset].
 */
object TestClock {
    private val started = System.currentTimeMillis()
    private val noon = LocalDate.now().atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val pinned: () -> Long = { noon + (System.currentTimeMillis() - started) }
    fun reset() { AppClock.now = pinned }
}

/** Today by the app clock (the tests' noon), as a date. */
fun appToday(): LocalDate = nowLocal().toLocalDate()

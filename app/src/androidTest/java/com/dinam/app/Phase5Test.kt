package com.dinam.app

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dinam.app.data.*
import com.dinam.app.rules.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Phase 5: the welcome plan applied per answer, day types, backup round trip, per-widget setup. */
@RunWith(AndroidJUnit4::class)
class Phase5Test {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll() }

    /** Applies the welcome plan for [answers] with every suggested routine ticked. */
    private suspend fun welcome(vararg answers: String, dayTypes: Boolean = false) {
        val plan = welcomePlan(answers.toList())
        WelcomeRepo.apply(answers.toList(), plan.routines.map { WelcomeRepo.Row(it.key, it.time, true) }, plan.habits, plan.medicine,
            trackSleepWork = true, name = " Asha ", wake = plan.wake, sleep = plan.sleep, dayTypes = dayTypes, reminders = false)
    }
    private suspend fun routineKeys() = dao.routinesOnce().mapNotNull { it.mkey }.toSet()
    private suspend fun habitNames() = dao.habitsOnce().filter { it.id != WATER_ID }.map { it.name }.toSet()

    @Test fun eachAnswerGetsItsPlan() = runBlocking {
        for (a in ANSWERS.keys) {
            Repo.resetAll(); welcome(a)
            val ans = ANSWERS.getValue(a)
            val keys = routineKeys()
            assertTrue("$a: wake and sleep", keys.containsAll(setOf("wake", "sleep")))
            assertTrue("$a: its routines", keys.containsAll(ans.routines))
            // unused sample routines this answer doesn't suggest are removed
            (setOf("office", "home") - ans.routines.toSet()).forEach { assertFalse("$a: sample $it removed", it in keys) }
            assertEquals("$a: habits", ans.habits.mapNotNull { HABIT_TEMPLATES[it]?.name }.toSet(), habitNames())
            assertNotNull("$a: water kept", dao.habit(WATER_ID))
            val p = SettingsRepo.current()
            assertTrue(p.welcomeDone); assertEquals(listOf(a), p.welcomeAnswers); assertEquals("Asha", p.name)
            assertEquals("%02d:%02d".format(ans.wake / 60, ans.wake % 60), p.wake)
        }
    }

    @Test fun mixedAnswersMergeInOrder() = runBlocking {
        welcome("study", "work")
        val keys = routineKeys()
        assertTrue(keys.containsAll(setOf("wake", "sleep", "college", "back", "office", "home")))
        assertEquals(setOf("Study", "Read", "Morning walk"), habitNames())   // first 3, no repeats
        assertEquals(ANSWERS.getValue("study").wake, tmin(SettingsRepo.current().wake))
        assertEquals(1, dao.routinesOnce().count { it.mkey == "office" })   // the sample is kept, not duplicated
    }

    @Test fun untickedRoutineIsNotCreatedAndUsedSamplesStay() = runBlocking {
        dao.putRoutine(dao.routine("m-home")!!.copy(runs = 3))   // used: must stay even though not offered
        WelcomeRepo.apply(listOf("study"), listOf(WelcomeRepo.Row("wake", 400, true), WelcomeRepo.Row("college", 500, false),
            WelcomeRepo.Row("sleep", 1400, true)), listOf("water", "study"), false, false, "", 400, 1400, false, false)
        val keys = routineKeys()
        assertFalse("college" in keys); assertTrue("home" in keys); assertFalse("office" in keys)
        assertEquals(400, dao.routine("m-wake")!!.usualTime)
    }

    @Test fun healthTurnsOffMedicineWhenSwitchedOff() = runBlocking {
        dao.putMed(Medicine("med1", "Vitamin D", "1 tablet", 10, false, true, 0))
        WelcomeRepo.apply(listOf("health"), emptyList(), listOf("water"), medicineOn = false, trackSleepWork = false,
            name = "", wake = 360, sleep = 1320, dayTypes = false, reminders = false)
        assertFalse(dao.medsOnce().single().enabled)
    }

    @Test fun welcomeWithDayTypesAppliesTheMainAnswersPreset() = runBlocking {
        welcome("study", dayTypes = true)
        val p = SettingsRepo.current()
        assertTrue(p.dayTypesOn)
        assertEquals(KIND_PRESETS.getValue("student").kinds.map { it.id }.toSet(), dao.kindsOnce().map { it.id }.toSet())
        assertEquals(KIND_PRESETS.getValue("student").usual, p.usualWeek)
        // College is paused on a holiday
        val college = dao.routinesOnce().first { it.mkey == "college" }
        assertFalse(routinePlanned(college, 1, "holiday")); assertTrue(routinePlanned(college, 1, "college"))
    }

    @Test fun dayTypesAddToggleDelete() = runBlocking {
        DayTypesRepo.applyPreset("office")
        val office = dao.routinesOnce().first { it.mkey == "office" }
        assertFalse(routinePlanned(office, 1, "holiday")); assertTrue(routinePlanned(office, 1, "office"))
        // sick keeps only wake and sleep
        assertFalse(routinePlanned(dao.routinesOnce().first { it.mkey == "home" }, 1, "sick"))
        assertTrue(routinePlanned(dao.routinesOnce().first { it.mkey == "wake" }, 1, "sick"))

        val gym = DayTypesRepo.add("Gym day", "🏋️", newPaused = false, copyFrom = "office")!!
        assertTrue(routinePlanned(dao.routine(office.id)!!, 1, gym))
        assertNull("no 7th kind", DayTypesRepo.add("Seventh", "☕", false, "all"))
        DayTypesRepo.delete("travel")
        val none = DayTypesRepo.add("Night shift", "🌙", newPaused = false, copyFrom = "none")!!
        assertFalse(routinePlanned(dao.routine(office.id)!!, 1, none))

        DayTypesRepo.toggle(office.id, routine = true, kind = gym)
        assertFalse(routinePlanned(dao.routine(office.id)!!, 1, gym))

        DayTypesRepo.delete("office")
        val week = SettingsRepo.current().usualWeek
        assertFalse("office" in week); assertTrue(week.all { it != null })
        assertTrue(dao.routinesOnce().none { parseKinds(it.kinds)?.contains("office") == true })

        DayTypesRepo.setUsual(3, "holiday"); assertEquals("holiday", SettingsRepo.current().usualWeek[3])
    }

    @Test fun exportEraseImportRoundTrip() = runBlocking {
        welcome("work")
        dao.putTask(Task("t1", "Pay rent", TaskKind.Note, today(), null, null, Repeat.None, false, false, null, System.currentTimeMillis(), 0))
        WaterRepo.addMl(500)
        SettingsRepo.store.glassMl(300)
        val before = Triple(routineKeys(), habitNames(), dao.tasksOnce().map { it.title })

        val file = File(ctx.cacheDir, "test-backup.zip").apply { delete() }
        BackupRepo.export(ctx, Uri.fromFile(file))
        assertTrue(file.length() > 0)

        Repo.resetAll()
        assertTrue(dao.tasksOnce().isEmpty())

        val check = BackupRepo.inspect(ctx, Uri.fromFile(file))
        assertTrue("inspect: $check", check is BackupRepo.Check.Ok)
        assertEquals(1, (check as BackupRepo.Check.Ok).info.tasks)
        assertTrue(BackupRepo.import(ctx))
        assertEquals(before, Triple(routineKeys(), habitNames(), dao.tasksOnce().map { it.title }))
        assertEquals(500, WaterRepo.ml())
        assertEquals(300, SettingsRepo.current().glassMl)
        assertTrue(SettingsRepo.current().welcomeDone)
    }

    /** A backup made before the rename (format "dayflow-backup", entry "dayflow.db") still imports. */
    @Test fun aDayflowBackupStillImports() = runBlocking {
        dao.putTask(Task("t1", "Pay rent", TaskKind.Note, today(), null, null, Repeat.None, false, false, null, System.currentTimeMillis(), 0))
        val new = File(ctx.cacheDir, "new.zip").apply { delete() }
        BackupRepo.export(ctx, Uri.fromFile(new))
        // rewrite it the way the old app wrote it
        val old = File(ctx.cacheDir, "dayflow.zip").apply { delete() }
        java.util.zip.ZipInputStream(new.inputStream()).use { zin -> java.util.zip.ZipOutputStream(old.outputStream()).use { zout ->
            generateSequence { zin.nextEntry }.forEach { e ->
                val bytes = zin.readBytes()
                val (name, data) = when (e.name) {
                    "manifest.json" -> e.name to org.json.JSONObject(bytes.decodeToString()).put("format", "dayflow-backup").toString().toByteArray()
                    "dinam.db" -> "dayflow.db" to bytes
                    else -> e.name to bytes
                }
                zout.putNextEntry(java.util.zip.ZipEntry(name)); zout.write(data); zout.closeEntry()
            }
        } }
        Repo.resetAll()
        val check = BackupRepo.inspect(ctx, Uri.fromFile(old))
        assertTrue("inspect: $check", check is BackupRepo.Check.Ok)
        assertTrue(BackupRepo.import(ctx))
        assertEquals(listOf("Pay rent"), dao.tasksOnce().map { it.title })
    }

    @Test fun aNonBackupFileIsRejected() = runBlocking {
        val file = File(ctx.cacheDir, "not-a-backup.zip").apply { writeText("hello") }
        assertEquals(BackupRepo.Check.Bad, BackupRepo.inspect(ctx, Uri.fromFile(file)))
    }

    @Test fun eachWidgetKeepsItsOwnSetup() = runBlocking {
        val s = SettingsRepo.store
        s.widgetSetup(11, WidgetSetup(show = setOf("tasks", "water"), rows = 6))
        s.widgetSetup(12, WidgetSetup(waterAdd = "500"))
        s.widgetSetup(13, WidgetSetup(routines = listOf("m-wake", "m-sleep")))
        assertEquals(WidgetSetup(show = setOf("tasks", "water"), rows = 6), s.widgetSetup(11))
        assertEquals("500", s.widgetSetup(12).waterAdd)
        assertEquals(listOf("m-wake", "m-sleep"), s.widgetSetup(13).routines)
        s.removeWidget(11); assertEquals(WidgetSetup(), s.widgetSetup(11))
    }

    @Test fun waterCountsOnTheRoutineDay() = runBlocking {
        WaterRepo.addMl(250)
        assertEquals(250, HabitRepo.logVal(routineDay(), WATER_ID))
        assertEquals(250, WaterRepo.ml())
    }
}

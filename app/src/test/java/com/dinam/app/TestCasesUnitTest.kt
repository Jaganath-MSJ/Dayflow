package com.dinam.app

import com.dinam.app.data.*
import com.dinam.app.notify.SUMMARY_NOTIF_ID
import com.dinam.app.notify.WATER_NOTIF_ID
import com.dinam.app.notify.isQuiet
import com.dinam.app.notify.msUntilAfterMidnight
import com.dinam.app.notify.nid
import com.dinam.app.rules.KindDef
import com.dinam.app.rules.KindSetup
import com.dinam.app.rules.Step
import com.dinam.app.rules.appDay
import com.dinam.app.rules.bestStreak
import com.dinam.app.rules.canEditDay
import com.dinam.app.rules.kindOf
import com.dinam.app.rules.lateBy
import com.dinam.app.rules.streak
import com.dinam.app.rules.taskDueOn
import com.dinam.app.rules.taskOnToday
import com.dinam.app.rules.waterSlots
import com.dinam.app.rules.waterWindow
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * Edge and boundary cases from the 1.1.0 test-case document (docs/TEST_CASES_1.1.0.md, Dec 2026), for the rules that run without a device.
 * Each test name starts with its test-case ID. A test marked @Ignore states the expected behaviour of an open
 * finding (F-…) and is switched on when that finding is fixed.
 */
class TestCasesUnitTest {

    // ── Water amounts (TC-WAT) ──

    @Test fun wat007_amountsUnderALitreInMlFromALitreInLitres() {
        assertEquals("0 ml", fmtMl(0)); assertEquals("999 ml", fmtMl(999))
        assertEquals("1 L", fmtMl(1000)); assertEquals("1.05 L", fmtMl(1050)); assertEquals("1.25 L", fmtMl(1250))
        assertEquals("1.5 L", fmtMl(1500)); assertEquals("2 L", fmtMl(2000)); assertEquals("10 L", fmtMl(10000))
        assertEquals("0.75", litres(750))
    }

    // ── Day score (TC-SCR) ──

    private val day = "2026-11-17"   // a Tuesday
    private fun habit(id: String, type: HabitType = HabitType.Tick, goal: Int = 1, days: String = ALL_DAYS) =
        Habit(id, id, "•", "#fff", type, goal, "", days, null, false, 0)
    private fun task(id: String, date: String? = null, repeat: Repeat = Repeat.None, createdAt: Long = startOfDayMs("2026-11-01")) =
        Task(id, id, TaskKind.Note, date, null, null, repeat, false, false, null, createdAt, 0)
    private fun score(habits: List<Habit> = emptyList(), logs: Map<String, Int> = emptyMap(), tasks: List<Task> = emptyList(),
                      doneTasks: Set<String> = emptySet(), d: String = day, dow: Int = 2, isToday: Boolean = true) =
        dayScore(d, dow, isToday, habits, { logs[it] ?: 0 }, tasks, doneTasks, emptyList(), emptySet())

    @Test fun scr003_aCountHabitEarnsItsShareAndOnlyAFullGoalCountsAsDone() {
        val s = score(listOf(habit("read", HabitType.Count, 20)), mapOf("read" to 10))
        assertEquals(0.5, s.credit, 1e-9); assertEquals(1, s.items); assertEquals(0, s.full); assertEquals(50, s.pct)
    }

    @Test fun scr006_oneMlShortOfTheGoalIsNot100Percent() {
        val s = score(listOf(habit("water", HabitType.Count, 2000)), mapOf("water" to 1999))
        assertEquals(99, s.pct); assertEquals(0, s.full)
        assertEquals(100, score(listOf(habit("water", HabitType.Count, 2000)), mapOf("water" to 2000)).pct)
    }

    @Test fun scr019_aCountHabitWithGoalZeroDoesNotDivideByZero() {
        assertEquals(100, score(listOf(habit("x", HabitType.Count, 0)), mapOf("x" to 1)).pct)
        assertEquals(0, score(listOf(habit("x", HabitType.Count, 0)), mapOf("x" to 0)).pct)
    }

    @Test fun scr007_aHabitNotPlannedThatWeekdayIsNotCounted() {
        val weekendOnly = habit("w", days = "0|6")   // Sunday and Saturday; the day is a Tuesday
        assertNull("nothing planned: no score, not 0%", score(listOf(weekendOnly)).pct)
    }

    @Test fun scr020_aTaskCreatedAfterAPastDayIsNotPartOfIt() {
        // a daily task created at 04:01 on 18 Nov is after the end of the app day 17 Nov (18 Nov 04:00)
        val later = task("t", repeat = Repeat.Daily, createdAt = startOfDayMs("2026-11-18") + (4 * 60 + 1) * 60_000L)
        assertNull(score(tasks = listOf(later), isToday = false).pct)
        val before = task("t", repeat = Repeat.Daily, createdAt = startOfDayMs("2026-11-18") + (3 * 60 + 59) * 60_000L)
        assertEquals("03:59 on 18 Nov still belongs to 17 Nov", 1, score(tasks = listOf(before), isToday = false).items)
    }

    @Test fun scr008_anOverdueTaskCountsOnTodayButNotOnAPastDay() {
        val overdue = task("t", date = "2026-11-10")
        assertEquals(1, score(tasks = listOf(overdue), isToday = true).items)
        assertNull(score(tasks = listOf(overdue), isToday = false).pct)
    }

    // ── Tasks due (TC-PLN) ──

    @Test fun pln069_whenATaskIsDue() {
        assertTrue("undated one-off: any day", taskDueOn(task("a"), "2026-12-10", 4))
        assertTrue("daily", taskDueOn(task("a", repeat = Repeat.Daily), "2026-12-12", 6))
        assertFalse("weekdays: not Saturday", taskDueOn(task("a", repeat = Repeat.Weekdays), "2026-12-12", 6))
        assertFalse("weekdays: not Sunday", taskDueOn(task("a", repeat = Repeat.Weekdays), "2026-12-13", 0))
        assertTrue("weekdays: Monday", taskDueOn(task("a", repeat = Repeat.Weekdays), "2026-12-14", 1))
        assertFalse("dated: only its date", taskDueOn(task("a", date = "2026-12-11"), "2026-12-10", 4))
    }

    @Test fun pln020_overdueOpenTasksStayOnTodayDoneOnesDoNot() {
        assertTrue(taskOnToday(task("a", date = "2026-12-01"), "2026-12-10", 4))
        assertFalse(taskOnToday(task("a", date = "2026-12-01").copy(done = true), "2026-12-10", 4))
        assertFalse("a future task isn't on Today", taskOnToday(task("a", date = "2026-12-11"), "2026-12-10", 4))
    }

    // ── Streaks (TC-HAB) ──

    private val t = LocalDate.of(2026, 11, 25)

    @Test fun hab025_aStreakStopsAtTheLookBackLimit() {
        assertEquals(370, streak(t, { true }, { true }))
        assertEquals("today still open: counts from yesterday", 370, streak(t, { true }, { it != t }))
    }

    @Test fun hab024_daysNotPlannedAreSkippedNotBroken() {
        val weekdays: (LocalDate) -> Boolean = { it.dayOfWeek.value <= 5 }
        // done every weekday; the weekend in between doesn't break the streak
        assertEquals(10, streak(LocalDate.of(2026, 12, 11), weekdays, { true }, maxDays = 14))
    }

    @Test fun hab024_aMissedPlannedDayEndsTheStreakAndNeverPlannedIsZero() {
        assertEquals(1, streak(t, { true }, { it == t || it == t.minusDays(2) }))
        assertEquals(0, streak(t, { false }, { true }))
        assertEquals(0, streak(t, { true }, { false }))
        val days = (9L downTo 0L).map { t.minusDays(it) }
        assertEquals("4 days before the miss, 5 after: the best is 5", 5, bestStreak(days, { true }, { it != t.minusDays(5) }))
    }

    // ── Quiet hours (TC-REM) ──

    private val p = Prefs(wake = "06:30", sleep = "23:00", quietSleep = true)

    @Test fun rem077_quietStartsOnTheSleepMinuteAndEndsOnTheWakeMinute() {
        assertFalse(isQuiet(p, 1379, false)); assertTrue(isQuiet(p, 1380, false))
        assertTrue(isQuiet(p, 389, false)); assertFalse(isQuiet(p, 390, false))
        assertTrue("midnight", isQuiet(p, 0, false))
    }

    @Test fun rem081_quietHoursOffNeverQuietEvenWhileSleeping() {
        assertFalse(isQuiet(p.copy(quietSleep = false, sleeping = true), 120, false))
    }

    // ── Water reminders (TC-REM) ──

    @Test fun rem025_noWaterReminderAtTheSleepTimeItself() {
        assertEquals(emptyList<Int>(), waterSlots(480, 1320, 120, 1200, false))   // next would be 22:00 = the end
        assertEquals(listOf(1310), waterSlots(480, 1320, 120, 1190, false))
    }

    @Test fun rem030_noWaterRemindersForAnEmptyWindowAZeroIntervalOrAMetGoal() {
        assertEquals(emptyList<Int>(), waterSlots(390, 390, 60, null, false))
        assertEquals(emptyList<Int>(), waterSlots(600, 500, 60, null, false))
        assertEquals(emptyList<Int>(), waterSlots(480, 1320, 0, null, false))
        assertEquals(emptyList<Int>(), waterSlots(480, 1320, 120, null, true))
        assertEquals("a glass after the window", emptyList<Int>(), waterSlots(480, 1320, 120, 1330, false))
    }

    @Test fun rem021_theWaterWindowFollowsTheRoutinesWhenUsed() {
        assertEquals(390 to 1380, waterWindow(390, 1380, false, null, null))
        assertEquals("I woke up not done: wake-up + 2 h", 510 to 1380, waterWindow(390, 1380, true, null, null))
        assertEquals(420 to 1260, waterWindow(390, 1380, true, 420, 1260))
    }

    // ── Notification ids (TC-NOT) ──

    @Test fun not037_waterAndSummariesReplaceTheirOwnNotification() {
        assertEquals(WATER_NOTIF_ID, nid("w:2026-12-10:600")); assertEquals(WATER_NOTIF_ID, nid("w:2026-12-10:720"))
        assertEquals(SUMMARY_NOTIF_ID, nid("wrap:2026-12-10")); assertEquals(SUMMARY_NOTIF_ID, nid("bed:2026-12-10"))
        val k = "h:h1:2026-12-10:10:00"; assertEquals(k.hashCode(), nid(k))
    }

    // ── Time zones and daylight saving (TC-SYS / TC-REM) ──

    private fun inZone(id: String, block: () -> Unit) {
        val old = TimeZone.getDefault()
        try { TimeZone.setDefault(TimeZone.getTimeZone(id)); block() } finally { TimeZone.setDefault(old) }
    }
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun rem013_theAfterMidnightPassCountsRealTimeOnAShortNight() = inZone("Europe/London") {
        // clocks go forward 01:00 → 02:00 on 28 Mar 2027: 00:30 → 00:01 next day is 22 h 31 min, not 23 h 31 min
        assertEquals(81_060_000L, msUntilAfterMidnight(LocalDateTime.of(2027, 3, 28, 0, 30)))
        assertEquals(120_000L, msUntilAfterMidnight(LocalDateTime.of(2026, 12, 10, 23, 59)))
    }

    @Test fun sys023_theAppDayEndsAt4am() = inZone("Asia/Kolkata") {
        assertEquals("2026-12-09", routineDay(ms("2026-12-10T03:59")))
        assertEquals("2026-12-10", routineDay(ms("2026-12-10T04:00")))
        assertEquals(LocalDate.of(2026, 12, 9), appDay(LocalDateTime.parse("2026-12-10T03:59")))
        assertEquals(LocalDate.of(2026, 12, 10), appDay(LocalDateTime.parse("2026-12-10T04:00")))
    }

    @Test fun fix002_onlyYesterdayCanBeFixed() {
        val now = LocalDateTime.parse("2026-12-10T03:30")   // still app day 9 Dec
        assertTrue(canEditDay(LocalDate.of(2026, 12, 8), now))
        assertFalse(canEditDay(LocalDate.of(2026, 12, 9), now))
        assertFalse(canEditDay(LocalDate.of(2026, 12, 7), now))
    }

    @Test fun fix017_theAppDayIsTheSameEverywhereOnADaylightSavingDay() = inZone("Europe/London") {
        assertEquals(appDay(LocalDateTime.parse("2027-03-28T04:30")).toString(), routineDay(ms("2027-03-28T04:30")))
        assertEquals(appDay(LocalDateTime.parse("2026-10-25T03:00")).toString(), routineDay(ms("2026-10-25T03:00")))
    }

    // ── Day types (TC-DTY) ──

    @Test fun dty008_dayTypesOffMeansNoKindAndAMissingKindIsIgnored() {
        val s = KindSetup(on = false, kinds = listOf(KindDef("office")), usual = List(7) { "office" })
        assertNull(kindOf(LocalDate.of(2026, 12, 10), s))
        val on = KindSetup(on = true, kinds = listOf(KindDef("office"), KindDef("home")), usual = List(7) { "office" },
            changes = mapOf(LocalDate.of(2026, 12, 10) to "holiday", LocalDate.of(2026, 12, 11) to "home"))
        assertEquals("a change to a deleted kind falls back to the usual week", "office", kindOf(LocalDate.of(2026, 12, 10), on))
        assertEquals("home", kindOf(LocalDate.of(2026, 12, 11), on))
        assertNull("usual week pointing at a deleted kind", kindOf(LocalDate.of(2026, 12, 10),
            KindSetup(on = true, kinds = listOf(KindDef("home")), usual = List(7) { "office" })))
    }

    // ── Plan history keys (TC-RTN / TC-PLN) ──

    @Test fun rtn034_renamingARoutineIsNotAPlanChangePausingIs() {
        val m = Routine("m1", null, RoutineType.Routine, "Gym", "🏋️", "#fff", 0, null, 1, usualTime = 1100)
        assertEquals(planKey(m), planKey(m.copy(name = "Gym 2", icon = "✨", color = "#000", runs = 9, lastRun = 5L, sortOrder = 4)))
        assertNotEquals(planKey(m), planKey(m.copy(showOnHome = false)))
        assertNotEquals(planKey(m), planKey(m.copy(usualTime = 1200)))
    }

    @Test fun pln077_aTaskTitleIsNotAPlanChangeItsDateIs() {
        val one = task("t", date = "2026-12-10")
        assertEquals(planKey(one), planKey(one.copy(title = "x", time = "10:00", done = true)))
        assertNotEquals(planKey(one), planKey(one.copy(date = "2026-12-11")))
        val daily = task("d", repeat = Repeat.Daily)
        assertEquals("a repeating task's date isn't part of its plan", planKey(daily), planKey(daily.copy(date = "2030-01-01")))
    }

    // ── Routine timing (TC-RUN) ──

    @Test fun run011_readyByOnTimeAndLate() {
        val steps = listOf(Step("a", 5), Step("b", 5))
        assertEquals(-5, lateBy(steps, 500, 515)); assertEquals(5, lateBy(steps, 510, 515))
        assertNull("no Ready by", lateBy(steps, 500, null)); assertNull("no minutes", lateBy(listOf(Step("a", null)), 500, 515))
        assertEquals("ticked and skipped steps don't count", -15, lateBy(listOf(Step("a", 5, checked = true), Step("b", 5, skipped = true)), 500, 515))
    }

    @Test fun run012_readyByAfterMidnightIsMinutesNotADayLate() {
        // started 23:50, 10 min of steps, ready by 00:05: done at 00:00, 5 min early
        assertEquals(-5, lateBy(listOf(Step("a", 5), Step("b", 5)), 1430, 5))
    }

    @Test fun run012b_theLateMomentAlsoWrapsAroundMidnight() {
        assertEquals(-5, com.dinam.app.rules.aroundMidnight(1435)); assertEquals(5, com.dinam.app.rules.aroundMidnight(-1435))
        assertEquals(720, com.dinam.app.rules.aroundMidnight(720)); assertEquals(-719, com.dinam.app.rules.aroundMidnight(721))
        assertEquals("late during the day stays late", 30, lateBy(listOf(Step("a", 10)), 500, 480))
    }

    // ── Welcome over a shortcut (TC-SHC-011) ──

    @Test fun shc011_theWelcomeStaysOnTopOfAPageAShortcutOpens() {
        val nav = com.dinam.app.ui.nav.Nav()
        nav.open(com.dinam.app.ui.nav.Route.Welcome)
        nav.selectTab(com.dinam.app.ui.nav.Route.Tab.Today); nav.openFromOutside(com.dinam.app.ui.nav.Route.TaskEdit(null))
        assertEquals(com.dinam.app.ui.nav.Route.Welcome, nav.top)
        assertTrue(com.dinam.app.ui.nav.Route.TaskEdit(null) in nav.backStack)
        nav.welcomeFinished()
        assertEquals("after the welcome, the page the shortcut opened", com.dinam.app.ui.nav.Route.TaskEdit(null), nav.top)
        assertEquals("on Today", com.dinam.app.ui.nav.Route.Tab.Today, nav.backStack.first())
    }

    @Test fun shc011c_aShortcutPageOpenedBeforeTheWelcomeLoadsComesBackAfterIt() {
        val nav = com.dinam.app.ui.nav.Nav()
        nav.selectTab(com.dinam.app.ui.nav.Route.Tab.Today); nav.openFromOutside(com.dinam.app.ui.nav.Route.TaskEdit(null))
        nav.open(com.dinam.app.ui.nav.Route.Welcome)   // the welcome is pushed once the data has loaded
        nav.welcomeFinished()
        assertEquals(com.dinam.app.ui.nav.Route.TaskEdit(null), nav.top)
        val again = com.dinam.app.ui.nav.Nav(); again.open(com.dinam.app.ui.nav.Route.Settings); again.open(com.dinam.app.ui.nav.Route.Welcome)
        again.welcomeFinished()
        assertEquals("showing the welcome again from Settings ends on Today", com.dinam.app.ui.nav.Route.Tab.Today, again.top)
    }

    @Test fun shc011b_withoutTheWelcomePagesOpenOnTopAsBefore() {
        val nav = com.dinam.app.ui.nav.Nav()
        nav.open(com.dinam.app.ui.nav.Route.Settings); nav.openFromOutside(com.dinam.app.ui.nav.Route.TaskEdit(null))
        assertEquals(com.dinam.app.ui.nav.Route.TaskEdit(null), nav.top)
        val w = com.dinam.app.ui.nav.Nav(); w.open(com.dinam.app.ui.nav.Route.Welcome); w.open(com.dinam.app.ui.nav.Route.MedEdit(null))
        assertEquals("the welcome's own pages go on top", com.dinam.app.ui.nav.Route.MedEdit(null), w.top)
    }

    // ── Personal data in logs (TC-SEC-013) ──

    @Test fun sec013_aJsonErrorsTextIsNotLogged() {
        val e = org.json.JSONException("Expected ':' at character 68 of {\"name\":{\"t\":\"s\",\"v\":\"PrivateName\"}")
        assertFalse(private(e).message!!.contains("PrivateName"))
        assertFalse("also as the cause of another error", private(IllegalStateException("x", e)).toString().contains("PrivateName"))
        val other = IllegalStateException("disk full"); assertSame("other errors are logged as they are", other, private(other))
    }

    // ── Damaged plan history (TC-DB-023) ──

    @Test fun db023_aDamagedHistoryRowShowsTheLiveItemInsteadOfCrashing() {
        val live = listOf(habit("h0", HabitType.Count, 20))
        val h = PlanHistory(listOf(PlanVersion(H_HABIT, "h0", "2026-12-09", "{bad")))
        assertEquals(live, h.habitsOn("2026-12-01", live))
        assertEquals(live[0], h.habitOn("2026-12-01", live[0], "h0"))
    }
}

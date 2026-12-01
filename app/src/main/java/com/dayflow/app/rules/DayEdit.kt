package com.dayflow.app.rules

import java.time.LocalDate
import java.time.LocalDateTime

/** The app day ends at 4 am: until then it is still the day before (a routine finished at 00:30 is last night's). */
const val DAY_ENDS_AT_HOUR = 4

/** The app day [now] belongs to. */
fun appDay(now: LocalDateTime): LocalDate = now.minusHours(DAY_ENDS_AT_HOUR.toLong()).toLocalDate()

/**
 * Fix yesterday (RELEASE_1.1.0 §7): only the day before the current app day can be changed, until the app day
 * ends at 4 am. So Monday can be fixed all of Tuesday and until Wednesday 3:59 am; from 4 am it's locked.
 * Saving a fix marks the day "Edited" (DayEdit row).
 */
fun canEditDay(day: LocalDate, now: LocalDateTime): Boolean = day == appDay(now).minusDays(1)

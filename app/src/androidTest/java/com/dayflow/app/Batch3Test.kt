package com.dayflow.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.dayflow.app.data.*
import com.dayflow.app.notify.Notifier
import com.dayflow.app.notify.WATER_NOTIF_ID
import com.dayflow.app.notify.runReminders
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith

/** #11: reminders disappear once the item is done anywhere; water reminders replace each other. Widget background setting. */
@RunWith(AndroidJUnit4::class)
class Batch3Test {
    @get:Rule val perm: TestRule = if (android.os.Build.VERSION.SDK_INT >= 33)
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else TestRule { base, _ -> base }
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private fun shown() = nm.activeNotifications.map { it.id }.toSet()

    @Before fun reset() = runBlocking {
        Repo.init(ctx); Repo.resetAll(); Repo.settle(); dao.wipeNotified(); nm.cancelAll()   // settle: the reset's background refresh is done
    }

    @Test fun waterReminderClearsWhenAGlassIsAdded() = runBlocking {
        runReminders(ctx, LocalDateTime.of(LocalDate.now(), LocalTime.NOON))
        assertTrue("water reminder posted", eventually { WATER_NOTIF_ID in shown() })
        WaterRepo.addGlasses(1); Repo.settle()                     // e.g. "+1 glass"; reminders refresh in the background
        assertTrue("water reminder gone", eventually { WATER_NOTIF_ID !in shown() })
    }

    @Test fun waterRemindersReplaceInsteadOfStacking() = runBlocking {
        runReminders(ctx, LocalDateTime.of(LocalDate.now(), LocalTime.NOON))
        dao.wipeNotified(); SettingsRepo.store.waterInterval(60)     // a different slot key → a second reminder
        runReminders(ctx, LocalDateTime.of(LocalDate.now(), LocalTime.NOON))
        assertTrue("one water notification", eventually { nm.activeNotifications.count { it.id == WATER_NOTIF_ID } == 1 })
    }

    @Test fun habitReminderClearsWhenTicked() = runBlocking {
        dao.putHabit(Habit("h1", "Stretch", "✨", "#FFB347", HabitType.Tick, 1, "", "0|1|2|3|4|5|6", "00:00", true, 1))
        runReminders(ctx, LocalDateTime.of(LocalDate.now(), LocalTime.NOON))
        val id = Notifier.nid("h:h1:${today()}:00:00"); assertTrue(eventually { id in shown() })
        HabitRepo.tickHabit("h1"); Repo.settle()
        assertTrue(eventually { id !in shown() })
    }

    @Test fun taskReminderClearsWhenCompleted() = runBlocking {
        dao.putTask(Task("t1", "Call bank", TaskKind.Note, null, "00:00", null, Repeat.None, true, false, null, nowMs(), 0))
        runReminders(ctx, LocalDateTime.of(LocalDate.now(), LocalTime.NOON))
        val id = Notifier.nid("t:t1:${today()}:00:00"); assertTrue(eventually { id in shown() })
        TaskRepo.toggleTask("t1"); Repo.settle()                // app checkbox / Today widget tap
        assertTrue(eventually { id !in shown() })
    }

    @Test fun medicineReminderClearsWhenTaken() = runBlocking {
        TestData.putMed("m1", "Vit D", "00:00")
        runReminders(ctx, LocalDateTime.of(LocalDate.now(), LocalTime.NOON))
        val id = Notifier.nid(MedicineRepo.medNotifKey("m1", today(), "00:00")); assertTrue(eventually { id in shown() })
        MedicineRepo.markTaken("m1", "00:00")                       // "Taken" on the Medicine card
        assertTrue(eventually { id !in shown() })
    }

    @Test fun widgetBackgroundSettingIsStored() = runBlocking {
        assertEquals("solid by default", 100, SettingsRepo.current().widgetAlpha)
        SettingsRepo.store.widgetAlpha(25); assertEquals(25, SettingsRepo.current().widgetAlpha)
        SettingsRepo.store.widgetAlpha(250); assertEquals("clamped", 100, SettingsRepo.current().widgetAlpha)
    }
}

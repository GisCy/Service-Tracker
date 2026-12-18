package com.servicetracker.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

object Reminders {
    private const val CH = "service_reminders"

    fun createChannel(c: Context) {
        val ch = NotificationChannel(CH, "Service reminders", NotificationManager.IMPORTANCE_HIGH)
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    /** Sets the next daily check. Called at app start, after reboot, after update and after each check. */
    fun schedule(c: Context) {
        val s = AppSettings(c)
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(c, 1, Intent(c, ReminderReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.cancel(pi)
        if (!s.notifyEnabled) return
        var t = LocalDate.now().atTime(s.notifyHour, s.notifyMinute).atZone(ZoneId.systemDefault())
        if (!t.isAfter(ZonedDateTime.now())) t = t.plusDays(1)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.toInstant().toEpochMilli(), pi)
    }

    fun cancelFor(c: Context, v: Vehicle) {
        c.getSystemService(NotificationManager::class.java).cancel(v.uid.hashCode())
    }

    fun notifyVehicle(c: Context, v: Vehicle, title: String, text: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        val id = v.uid.hashCode()
        fun pi(code: Int, done: Boolean): PendingIntent = PendingIntent.getActivity(
            c, code,
            Intent(c, MainActivity::class.java).putExtra("vehicle", v.uid).putExtra("done", done)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_car)
            .setContentTitle(title)
            .setContentText(text.replace("\n", " | "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi(id, false))
            .addAction(0, "Mark as Done", pi(id xor 0x5555, true))
            .setAutoCancel(true).build()
        nm.notify(id, n)
    }

    /** Called whenever the odometer or the service kilometre changes. */
    fun kmCheck(c: Context, old: Vehicle?, nv: Vehicle) {
        if (!AppSettings(c).notifyEnabled) return
        val nk = nv.nextKm ?: return
        if (!kmNewlyReached(old?.odometer, old?.nextKm, nv.odometer, nk)) return
        val over = nv.odometer > nk
        notifyVehicle(c, nv, "${nv.regNo}: service ${if (over) "overdue" else "due"}",
            reasonText(nv.nextDate, nk, nv.odometer, today()))
    }

    suspend fun dailyCheck(c: Context) {
        val s = AppSettings(c)
        if (!s.notifyEnabled) return
        val t = today()
        for (v in AppDb.get(c).dao().activeVehicles()) {
            val st = statusOf(v.nextDate, v.nextKm, v.odometer, t)
            val why = reasonText(v.nextDate, v.nextKm, v.odometer, t)
            if (st == Status.DUE || st == Status.OVERDUE) {
                if (s.notifyOnDue) notifyVehicle(c, v, "${v.regNo}: service ${if (st == Status.DUE) "due" else "overdue"}", why)
            } else if (st == Status.UPCOMING && shouldNotifyUpcoming(v.nextDate, t, s.notifyWeek, s.notify3, s.notify1)) {
                val d = (v.nextDate ?: t) - t
                notifyVehicle(c, v, "${v.regNo}: service in $d day(s)", why)
            }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent?) {
        val p = goAsync()
        Thread {
            try { runBlocking { Reminders.dailyCheck(c) } } catch (e: Exception) {
            } finally { Reminders.schedule(c); p.finish() }
        }.start()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent?) { Reminders.schedule(c); Sync.ensurePeriodic(c) }
}

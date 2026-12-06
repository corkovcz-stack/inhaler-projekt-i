package cz.inhaler.pacient

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Planovani pripominek podle predpisu: vzdy se naplanuje nejblizsi davka. */
object Reminders {
    const val CHANNEL = "davky"
    private const val EXTRA_TRIGGER = "trigger_millis"
    private const val REQUEST_CODE = 4711

    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Připomínky dávek", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    /** Nejblizsi cas davky striktne po `from` (hleda max rok dopredu). */
    fun nextDue(predpisy: List<Predpis>, from: LocalDateTime): LocalDateTime? {
        var best: LocalDateTime? = null
        for (p in predpisy) {
            for (cas in p.casy) {
                for (offset in 0L..400L) {
                    val den = from.toLocalDate().plusDays(offset)
                    if (p.do_ != null && den.isAfter(p.do_)) break
                    if (den.isBefore(p.od)) continue
                    val kandidat = den.atTime(cas)
                    if (kandidat.isAfter(from)) {
                        if (best == null || kandidat.isBefore(best)) best = kandidat
                        break
                    }
                }
            }
        }
        return best
    }

    /** Predpisy, ktere maji v dany okamzik (s presnosti na minuty) podani. */
    fun dueAt(predpisy: List<Predpis>, at: LocalDateTime): List<Predpis> {
        val t = at.truncatedTo(ChronoUnit.MINUTES)
        return predpisy.filter { p ->
            p.platiV(t.toLocalDate()) && p.casy.any { it.hour == t.hour && it.minute == t.minute }
        }
    }

    fun scheduleNext(ctx: Context, from: LocalDateTime = LocalDateTime.now()) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(ctx, null)
        val next = nextDue(Prefs(ctx).predpisy, from)
        if (next == null) {
            am.cancel(pi)
            return
        }
        val millis = next.atZone(zone).toInstant().toEpochMilli()
        val withExtra = pendingIntent(ctx, millis)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, withExtra)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, withExtra)
        }
    }

    private fun pendingIntent(ctx: Context, triggerMillis: Long?): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java)
        if (triggerMillis != null) intent.putExtra(EXTRA_TRIGGER, triggerMillis)
        return PendingIntent.getBroadcast(
            ctx, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun triggerOf(intent: Intent): LocalDateTime? {
        val millis = intent.getLongExtra(EXTRA_TRIGGER, -1L)
        if (millis < 0) return null
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val trigger = Reminders.triggerOf(intent) ?: LocalDateTime.now()
        val predpisy = Prefs(context).predpisy
        val due = Reminders.dueAt(predpisy, trigger)

        if (due.isNotEmpty()) {
            Reminders.ensureChannel(context)
            val text = due.joinToString("\n") { "${it.lecivoNazev}: ${it.davkaText}" }
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val builder = if (Build.VERSION.SDK_INT >= 26)
                android.app.Notification.Builder(context, Reminders.CHANNEL)
            else
                @Suppress("DEPRECATION") android.app.Notification.Builder(context)
            val notification = builder
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("Čas na inhalátor")
                .setContentText(text.lineSequence().first())
                .setStyle(android.app.Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.notify(trigger.hour * 100 + trigger.minute, notification)
        }

        val now = LocalDateTime.now()
        Reminders.scheduleNext(context, if (trigger.isAfter(now)) trigger else now)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Reminders.scheduleNext(context)
        }
    }
}

package app.scriptlet.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import java.time.Instant
import java.time.ZoneId

/** Just after the next midnight in [zone]. */
internal fun nextDayStart(now: Long, zone: ZoneId): Long =
    Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() + 5_000

/**
 * Redraws the widgets when the date changes. The half-hourly update stretches
 * while the phone sleeps, so in the morning a widget could still say what
 * yesterday's collection was.
 */
class DayChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = AppWidgetManager.getInstance(context)
        for (receiver in WidgetKinds.receiverClasses) {
            val ids = manager.getAppWidgetIds(ComponentName(context, receiver))
            if (ids.isEmpty()) continue
            // onUpdate also books the next midnight.
            context.sendBroadcast(
                Intent(context, receiver)
                    .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids),
            )
        }
    }

    companion object {
        /** Safe to call again and again: there is only ever one booking. */
        fun schedule(context: Context) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            val wake = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, DayChangeReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            // Inexact, so it needs no permission; it still runs while the phone sleeps.
            alarms.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                nextDayStart(System.currentTimeMillis(), ZoneId.systemDefault()),
                wake,
            )
        }
    }
}

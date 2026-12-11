package ua.wristhub

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.widget.RemoteViews
import ua.wristhub.core.svitlo.OutageCalendar
import ua.wristhub.core.svitlo.Screen
import ua.wristhub.core.svitlo.ScreenModel
import java.time.ZonedDateTime
import kotlin.math.min

/** 2×2 home-screen widget: the Svitlo ring + one line; tap opens the Svitlo screen. */
class SvitloWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = updateAll(ctx)

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: Bundle) = updateAll(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == ACTION_TICK) updateAll(ctx) else super.onReceive(ctx, intent)
    }

    override fun onDisabled(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java).cancel(tick(ctx))
    }

    companion object {
        private const val ACTION_TICK = "ua.wristhub.WIDGET_TICK"
        private const val MAX_PX = 600

        fun screen(ctx: Context, now: ZonedDateTime): Screen {
            val store = SvitloStore(ctx)
            val settings = PrefsSettingsStore(ctx).get()
            val stored = store.load()
            val queue = stored?.first ?: store.resolved ?: settings?.queue ?: ""
            return ScreenModel.build(settings != null, queue, stored?.second, stored?.third, now, false, store.error)
        }

        /** Redraws every placed widget and re-arms the next tick. Cheap no-op when none are placed. */
        fun updateAll(ctx: Context) {
            val app = ctx.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(ComponentName(app, SvitloWidget::class.java))
            if (ids.isEmpty()) return
            val now = ZonedDateTime.now(OutageCalendar.KYIV)
            val s = screen(app, now)
            val density = app.resources.displayMetrics.density
            val open = PendingIntent.getActivity(app, 0,
                Intent(app, SvitloActivity::class.java).setAction(SvitloActivity.ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            for (id in ids) {
                val o = mgr.getAppWidgetOptions(id)
                val dp = min(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110), o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)).coerceAtLeast(80)
                val px = min((dp * density).toInt(), MAX_PX)
                val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                RingPainter.draw(Canvas(bmp), px.toFloat(), s)
                val v = RemoteViews(app.packageName, R.layout.widget_svitlo)
                v.setImageViewBitmap(R.id.widget_ring, bmp)
                v.setTextViewText(R.id.widget_line, s.short)
                v.setOnClickPendingIntent(R.id.widget_root, open)
                mgr.updateAppWidget(id, v)
            }
            arm(app, s, now)
        }

        private fun tick(ctx: Context) = PendingIntent.getBroadcast(ctx, 1,
            Intent(ctx, SvitloWidget::class.java).setAction(ACTION_TICK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** Next redraw: the next on/off switch, midnight, or +15 min (now-dot, staleness) — whichever is first. */
        private fun arm(ctx: Context, s: Screen, now: ZonedDateTime) {
            val toMidnight = 1440 - (now.hour * 60 + now.minute)
            val mins = listOfNotNull(s.minutesToChange, toMidnight, 15).filter { it > 0 }.minOrNull() ?: 15
            val at = now.withSecond(0).withNano(0).plusMinutes(mins.toLong()).toInstant().toEpochMilli()
            val am = ctx.getSystemService(AlarmManager::class.java)
            val exact = android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC, at, tick(ctx))
            else am.setWindow(AlarmManager.RTC, at, 10 * 60 * 1000L, tick(ctx))
        }
    }
}

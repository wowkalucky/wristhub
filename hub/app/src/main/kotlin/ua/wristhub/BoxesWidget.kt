package ua.wristhub

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.RemoteViews
import ua.wristhub.core.boxes.Boxes
import ua.wristhub.core.boxes.OpenMonths
import ua.wristhub.core.svitlo.OutageCalendar
import java.time.YearMonth

/** Home-screen widget: the garage months still open — total kWh (as soon as the cabinet has it) and who has reported; ‹ › between months. */
class BoxesWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = updateAll(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PREV -> step(ctx, -1)
            ACTION_NEXT -> step(ctx, +1)
            else -> super.onReceive(ctx, intent)
        }
    }

    companion object {
        private const val ACTION_PREV = "ua.wristhub.BOXES_WIDGET_PREV"
        private const val ACTION_NEXT = "ua.wristhub.BOXES_WIDGET_NEXT"

        private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("boxes-widget", Context.MODE_PRIVATE)

        private fun step(ctx: Context, d: Int) {
            val p = prefs(ctx)
            p.edit().putInt("index", p.getInt("index", 0) + d).apply()
            updateAll(ctx)
        }

        private fun broadcast(ctx: Context, action: String, code: Int) = PendingIntent.getBroadcast(ctx, code,
            Intent(ctx, BoxesWidget::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** «Б1 Б2 Б3» with the boxes whose kWh is not distributed yet (no reading) in accent, the rest muted. */
        fun boxesLine(all: List<String>, missing: List<String>): CharSequence {
            val b = SpannableStringBuilder()
            all.forEachIndexed { i, name ->
                if (i > 0) b.append("  ")
                val start = b.length
                b.append(name)
                val miss = name in missing
                b.setSpan(ForegroundColorSpan(Color.parseColor(if (miss) "#FF7A1A" else "#5C6670")), start, b.length, 0)
                if (miss) b.setSpan(StyleSpan(Typeface.BOLD), start, b.length, 0)
            }
            return b.append("\nне розподілено: ${missing.size}")
        }

        /** Redraws every placed widget. Cheap no-op when none are placed. */
        fun updateAll(ctx: Context) {
            val app = ctx.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(ComponentName(app, BoxesWidget::class.java))
            if (ids.isEmpty()) return
            val v = RemoteViews(app.packageName, R.layout.widget_boxes)
            var month: String? = null
            if (!Lab.on(app, "boxes")) {
                v.setTextViewText(R.id.bw_month, "Бокси")
                v.setTextViewText(R.id.bw_kwh, "")
                v.setTextViewText(R.id.bw_status, "увімкни «Бокси» в Лабораторії")
                v.setViewVisibility(R.id.bw_prev, View.INVISIBLE); v.setViewVisibility(R.id.bw_next, View.INVISIBLE)
            } else {
                val store = BoxesStore(app)
                val open = OpenMonths.list(store.ledger, store.cabinet, YearMonth.now(OutageCalendar.KYIV))
                if (open.isEmpty()) {
                    v.setTextViewText(R.id.bw_month, "Бокси")
                    v.setTextViewText(R.id.bw_kwh, "✓")
                    v.setTextViewText(R.id.bw_status, "усі місяці закриті")
                    v.setViewVisibility(R.id.bw_prev, View.INVISIBLE); v.setViewVisibility(R.id.bw_next, View.INVISIBLE)
                } else {
                    val i = prefs(app).getInt("index", 0).coerceIn(0, open.lastIndex)
                    prefs(app).edit().putInt("index", i).apply()
                    val m = open[i]
                    month = m.month
                    v.setTextViewText(R.id.bw_month, Boxes.monthName(m.month)) // ‹ › already say there are more
                    // No figure yet: a big accent «?»; with a figure, the boxes not distributed are named explicitly.
                    v.setTextViewText(R.id.bw_kwh, "${m.kwh ?: "?"} кВт·год")
                    v.setTextViewText(R.id.bw_status, if (m.kwh != null && m.missing.isNotEmpty()) boxesLine(m.all, m.missing) else m.status)
                    v.setViewVisibility(R.id.bw_prev, if (i > 0) View.VISIBLE else View.INVISIBLE)
                    v.setViewVisibility(R.id.bw_next, if (i < open.lastIndex) View.VISIBLE else View.INVISIBLE)
                    v.setOnClickPendingIntent(R.id.bw_prev, broadcast(app, ACTION_PREV, 11))
                    v.setOnClickPendingIntent(R.id.bw_next, broadcast(app, ACTION_NEXT, 12))
                }
            }
            val launch = Intent(app, BoxesActivity::class.java).setAction(BoxesActivity.ACTION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            month?.let { launch.putExtra(BoxesActivity.EXTRA_MONTH, it) }
            v.setOnClickPendingIntent(R.id.bw_root, PendingIntent.getActivity(app, 10, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            for (id in ids) mgr.updateAppWidget(id, v)
        }
    }
}

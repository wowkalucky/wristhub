package ua.wristhub

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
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

        private val short = arrayOf("січ", "лют", "бер", "кві", "тра", "чер", "лип", "сер", "вер", "жов", "лис", "гру")

        /** Bars of the previous months (muted, kWh above) and a dashed accent slot with «?» for the month still waiting. */
        fun waitingChart(prev: List<Pair<String, Int>>, month: String): Bitmap {
            val w = 600; val h = 208
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val slots = prev.size + 1
            val slot = w / 6f
            val left = (w - slot * slots) / 2
            val labelH = 34f; val numH = 30f
            val top = numH + 4f; val bottom = h - labelH - 4f
            val max = (prev.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
            val avg = if (prev.isEmpty()) max / 2f else prev.map { it.second }.average().toFloat()
            fun barTop(v: Float) = bottom - (bottom - top) * (v / max).coerceIn(0.08f, 1f)
            val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3A414A") }
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#9AA4AF"); textSize = 24f; textAlign = Paint.Align.CENTER }
            val bw = slot * 0.56f
            prev.forEachIndexed { i, (m, kwh) ->
                val cx = left + slot * i + slot / 2
                val t = barTop(kwh.toFloat())
                c.drawRoundRect(RectF(cx - bw / 2, t, cx + bw / 2, bottom), 8f, 8f, bar)
                c.drawText("$kwh", cx, t - 8f, text)
                c.drawText(short[YearMonth.parse(m).monthValue - 1], cx, h - 8f, text)
            }
            val accent = Color.parseColor("#FF7A1A")
            val cx = left + slot * prev.size + slot / 2
            val t = barTop(avg)
            c.drawRoundRect(RectF(cx - bw / 2, t, cx + bw / 2, bottom), 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent; style = Paint.Style.STROKE; strokeWidth = 4f; pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
            })
            c.drawText("?", cx, (t + bottom) / 2 + 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; textSize = 44f; textAlign = Paint.Align.CENTER; isFakeBoldText = true })
            c.drawText(short[YearMonth.parse(month).monthValue - 1], cx, h - 8f, Paint(text).apply { color = accent; isFakeBoldText = true })
            return bmp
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
                    if (m.kwh != null) {
                        v.setTextViewText(R.id.bw_kwh, "${m.kwh} кВт·год")
                        v.setViewVisibility(R.id.bw_kwh, View.VISIBLE); v.setViewVisibility(R.id.bw_chart, View.GONE)
                    } else {
                        // No figure yet: the months before it, and an empty slot where this one will land.
                        v.setImageViewBitmap(R.id.bw_chart, waitingChart(OpenMonths.history(store.ledger, store.cabinet, m.month, 5), m.month))
                        v.setViewVisibility(R.id.bw_kwh, View.GONE); v.setViewVisibility(R.id.bw_chart, View.VISIBLE)
                    }
                    v.setTextViewText(R.id.bw_status, m.status)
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

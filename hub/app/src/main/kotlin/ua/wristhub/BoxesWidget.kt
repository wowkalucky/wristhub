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
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import ua.wristhub.core.boxes.OpenMonth
import ua.wristhub.core.boxes.OpenMonths
import ua.wristhub.core.svitlo.OutageCalendar
import java.time.YearMonth
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Home-screen widget: one ring per garage month still open. With the month's kWh known — one equal sector per box,
 * green when its reading is in (its kWh distributed), accent when it is not, the total and the month in the middle.
 * Without kWh yet — a plain ring and an accent «?». ‹ › between open months; tap opens that month.
 */
class BoxesWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = updateAll(ctx)

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: Bundle) = updateAll(ctx)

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
        private const val MAX_PX = 600
        private val ACCENT = Color.parseColor("#FF7A1A")
        private val OK = Color.parseColor("#4CC38A")
        private val TRACK = Color.parseColor("#2A2E35")
        private val TEXT = Color.parseColor("#F2F4F7")
        private val MUTED = Color.parseColor("#9AA4AF")
        private val short = arrayOf("січ", "лют", "бер", "кві", "тра", "чер", "лип", "сер", "вер", "жов", "лис", "гру")

        private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("boxes-widget", Context.MODE_PRIVATE)

        private fun step(ctx: Context, d: Int) {
            val p = prefs(ctx)
            p.edit().putInt("index", p.getInt("index", 0) + d).apply()
            updateAll(ctx)
        }

        private fun broadcast(ctx: Context, action: String, code: Int) = PendingIntent.getBroadcast(ctx, code,
            Intent(ctx, BoxesWidget::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** The ring on a 360-unit canvas scaled to [size] px. [m] null = a state line instead of a month ([center] / [sub]). */
        fun ring(size: Int, m: OpenMonth?, center: String = "", sub: String = "", centerColor: Int = TEXT, done: Int = 0): Bitmap {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.scale(size / 360f, size / 360f)
            val oval = RectF(44f, 44f, 316f, 316f)
            val stroke = 42f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke }
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
            val boxes = m?.all.orEmpty()
            if (m == null && done > 0) {
                // Everything closed: every box green, no numbers — nothing to chase.
                val sweep = 360f / done
                p.color = OK
                repeat(done) { i -> c.drawArc(oval, -90f + i * sweep + 1.5f, sweep - 3f, false, p) }
                center(c, t, "✓", 120f, OK, sub)
            } else if (m?.kwh != null && boxes.isNotEmpty()) {
                val sweep = 360f / boxes.size
                val gap = 3f
                boxes.forEachIndexed { i, b ->
                    val start = -90f + i * sweep
                    p.color = if (b in m.missing) ACCENT else OK
                    c.drawArc(oval, start + gap / 2, sweep - gap, false, p)
                    // The box number in the middle of its sector.
                    val a = Math.toRadians((start + sweep / 2).toDouble())
                    t.color = Color.parseColor("#14161A"); t.textSize = 30f; t.typeface = Typeface.DEFAULT_BOLD
                    c.drawText(b.removePrefix("Б"), (180 + 136 * cos(a)).toFloat(), (180 + 136 * sin(a)).toFloat() + 11f, t)
                }
                center(c, t, "${m.kwh}", if (m.kwh!! >= 1000) 74f else 92f, TEXT, short[YearMonth.parse(m.month).monthValue - 1])
            } else {
                p.color = TRACK; c.drawArc(oval, 0f, 360f, false, p)
                if (m != null) center(c, t, "?", 140f, ACCENT, short[YearMonth.parse(m.month).monthValue - 1])
                else center(c, t, center, 92f, centerColor, sub)
            }
            return bmp
        }

        private fun center(c: Canvas, t: Paint, big: String, size: Float, color: Int, sub: String) {
            t.typeface = Typeface.DEFAULT_BOLD; t.color = color; t.textSize = size
            c.drawText(big, 180f, 180f + size * 0.28f, t)
            t.typeface = Typeface.DEFAULT; t.color = MUTED; t.textSize = 34f
            c.drawText(sub, 180f, 262f, t)
        }

        /** Redraws every placed widget. Cheap no-op when none are placed. */
        fun updateAll(ctx: Context) {
            val app = ctx.applicationContext
            val mgr = AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(ComponentName(app, BoxesWidget::class.java))
            if (ids.isEmpty()) return
            val density = app.resources.displayMetrics.density
            var month: String? = null
            var open: List<OpenMonth> = emptyList()
            var i = 0
            val on = Lab.on(app, "boxes")
            var boxCount = 0
            if (on) {
                val store = BoxesStore(app)
                boxCount = store.ledger.boxes.count { !it.technical }
                open = OpenMonths.list(store.ledger, store.cabinet, YearMonth.now(OutageCalendar.KYIV))
                if (open.isNotEmpty()) {
                    i = prefs(app).getInt("index", 0).coerceIn(0, open.lastIndex)
                    prefs(app).edit().putInt("index", i).apply()
                    month = open[i].month
                }
            }
            val launch = Intent(app, BoxesActivity::class.java).setAction(BoxesActivity.ACTION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            month?.let { launch.putExtra(BoxesActivity.EXTRA_MONTH, it) }
            val tap = PendingIntent.getActivity(app, 10, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            for (id in ids) {
                val o = mgr.getAppWidgetOptions(id)
                val dp = min(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110), o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)).coerceAtLeast(72)
                val px = min((dp * density).toInt(), MAX_PX)
                val v = RemoteViews(app.packageName, R.layout.widget_boxes)
                val bmp = when {
                    !on -> ring(px, null, "Lab", "«Бокси» вимкнені", MUTED)
                    open.isEmpty() -> ring(px, null, sub = short[YearMonth.now(OutageCalendar.KYIV).monthValue - 1], done = boxCount.coerceAtLeast(1))
                    else -> ring(px, open[i])
                }
                v.setImageViewBitmap(R.id.bw_ring, bmp)
                v.setContentDescription(R.id.bw_ring, open.getOrNull(i)?.let { ua.wristhub.core.boxes.Boxes.monthName(it.month) + ": " + it.status } ?: if (on) "Бокси: усі місяці закриті" else "Бокси")
                v.setViewVisibility(R.id.bw_prev, if (open.isNotEmpty() && i > 0) View.VISIBLE else View.INVISIBLE)
                v.setViewVisibility(R.id.bw_next, if (open.isNotEmpty() && i < open.lastIndex) View.VISIBLE else View.INVISIBLE)
                v.setOnClickPendingIntent(R.id.bw_prev, broadcast(app, ACTION_PREV, 11))
                v.setOnClickPendingIntent(R.id.bw_next, broadcast(app, ACTION_NEXT, 12))
                v.setOnClickPendingIntent(R.id.bw_root, tap)
                mgr.updateAppWidget(id, v)
            }
        }
    }
}

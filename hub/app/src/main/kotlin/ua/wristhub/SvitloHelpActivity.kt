package ua.wristhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import ua.wristhub.core.svitlo.Guide
import ua.wristhub.core.svitlo.OutageCalendar
import ua.wristhub.core.svitlo.ScreenModel
import java.time.ZonedDateTime

/** «Як користуватися»: the help sections from [Guide.help], with the ring and day rows drawn live on the demo schedule. */
class SvitloHelpActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = Ui(this); window.statusBarColor = ui.bg
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.label("←", 26f).apply { setPadding(0, 0, ui.dp(14), 0); setOnClickListener { finish() } })
            addView(ui.label("Як користуватися", 24f, bold = true))
        })

        val today = ZonedDateTime.now(OutageCalendar.KYIV).toLocalDate()
        val now = today.atTime(Guide.DEMO_NOW_MIN / 60, Guide.DEMO_NOW_MIN % 60).atZone(OutageCalendar.KYIV)
        val days = Guide.demoDays(today)
        val rows = DayRows(this, ui)
        val cards = mutableMapOf<String, LinearLayout>()
        val sections = when (intent.getStringExtra(EXTRA_TOPIC)) {
            TOPIC_BOXES -> ua.wristhub.core.boxes.BoxesGuide.help
            TOPIC_REMONTY -> ua.wristhub.core.builds.BuildsGuide.help
            TOPIC_KOLESA -> ua.wristhub.core.kolesa.KolesaGuide.help
            TOPIC_TARIFY -> ua.wristhub.core.tarify.TarifyGuide.help
            TOPIC_KURSY -> ua.wristhub.core.kursy.KursyGuide.help
            TOPIC_OSELI -> ua.wristhub.core.oseli.OseliGuide.help
            TOPIC_KOSHEL -> ua.wristhub.core.koshel.KoshelGuide.help
            else -> Guide.help
        }
        // Every app's guide over its real screen starts from here.
        val tourApp: Class<*>? = when (intent.getStringExtra(EXTRA_TOPIC)) {
            TOPIC_KOLESA -> KolesaActivity::class.java; TOPIC_KOSHEL -> KoshelActivity::class.java; TOPIC_OSELI -> OseliActivity::class.java
            TOPIC_REMONTY -> BuildsActivity::class.java; TOPIC_BOXES -> BoxesActivity::class.java; TOPIC_TARIFY -> TarifyActivity::class.java
            TOPIC_KURSY -> KursyActivity::class.java; else -> null
        }
        if (tourApp != null) root.addView(ui.pill("Показати гід", true, 15f) {
            startActivity(Intent(this, tourApp).putExtra(HubTour.EXTRA, true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        if (intent.getStringExtra(EXTRA_TOPIC) == null) root.addView(ui.pill("Показати гід", true, 15f) {
            startActivity(Intent(this, SvitloActivity::class.java).putExtra(SvitloActivity.EXTRA_GUIDE, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(12) })
        sections.forEach { sec ->
            val card = ui.cardBox()
            card.addView(ui.label(sec.title, 18f, bold = true).apply { setPadding(0, 0, 0, ui.dp(6)) })
            when (sec.illustration) {
                "ring" -> {
                    card.addView(RingView(this).apply {
                        screen = ScreenModel.build(true, "6.2", days, now.toInstant().toEpochMilli(), now, false, null)
                    }, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = ui.dp(48); rightMargin = ui.dp(48); bottomMargin = ui.dp(4) })
                    card.addView(ui.label("Приклад: зараз 14:20", 12f, ui.accent).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, ui.dp(8)) })
                }
                "rows" -> {
                    val ex = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL; background = ui.round(ui.field, 12)
                        setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(12))
                    }
                    ex.addView(ui.label("Приклад · сьогодні, зараз 14:20", 12f, ui.accent))
                    LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { rows.render(it, today, days, Guide.DEMO_NOW_MIN, false); ex.addView(it) }
                    ex.addView(ui.label("Завтра", 12f, ui.accent).apply { setPadding(0, ui.dp(12), 0, 0) })
                    LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { rows.render(it, today.plusDays(1), days, null, false); ex.addView(it) }
                    card.addView(ex, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(8) })
                }
            }
            sec.paragraphs.forEach { card.addView(ui.label(it, 14f).apply { setLineSpacing(0f, 1.15f); setPadding(0, ui.dp(4), 0, ui.dp(4)) }) }
            cards[sec.id] = card; root.addView(card)
        }
        val page = ui.page(root)
        setContentView(page)
        intent.getStringExtra(EXTRA_SECTION)?.let { id -> cards[id]?.let { c -> page.post { page.scrollTo(0, c.top - ui.dp(8)) } } }
    }

    companion object {
        private const val EXTRA_SECTION = "section"
        private const val EXTRA_TOPIC = "topic"
        const val TOPIC_BOXES = "boxes"
        const val TOPIC_REMONTY = "remonty"
        const val TOPIC_KOLESA = "kolesa"
        const val TOPIC_OSELI = "oseli"
        const val TOPIC_KOSHEL = "koshel"
        const val TOPIC_TARIFY = "tarify"
        const val TOPIC_KURSY = "kursy"
        /** The instruction screen; [topic] = null for Svitlo, [TOPIC_BOXES] for «Бокси». */
        fun open(ctx: Context, sectionId: String?, topic: String? = null) =
            ctx.startActivity(Intent(ctx, SvitloHelpActivity::class.java).apply {
                sectionId?.let { putExtra(EXTRA_SECTION, it) }; topic?.let { putExtra(EXTRA_TOPIC, it) }
            })
    }
}

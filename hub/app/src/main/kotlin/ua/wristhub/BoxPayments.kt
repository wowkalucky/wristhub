package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import ua.wristhub.core.boxes.Money
import ua.wristhub.core.boxes.Boxes
import ua.wristhub.core.boxes.Payment

/**
 * «Бокси» payments by hand: a day's window (that day's payments, tap — edit; a form to add the next one, stays open
 * so several people's payments go in one after another) and one payment's edit (amount, date, note, remove with a
 * confirmation). A payment is addressed by its place in the ledger, so identical twins stay apart.
 */
internal class BoxPayments(private val a: Activity, private val ui: Ui, private val store: BoxesStore, private val changed: () -> Unit) {

    private fun input(hint: String, type: Int, text: String = "") = EditText(a).apply {
        setText(text); this.hint = hint; inputType = type; setTextColor(ui.text); setHintTextColor(ui.muted)
        background = ui.round(ui.field, 10); setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
    }
    private fun amountField(text: String = "") = input("Сума, ₴", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, text)
    private fun noteField(text: String = "") = input("Примітка: хто платив", InputType.TYPE_CLASS_TEXT, text)
    private fun kop(s: String): Long? = s.trim().replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
        ?.movePointRight(2)?.setScale(0, java.math.RoundingMode.HALF_UP)?.toLong()
    private fun section(t: String) = ui.label(t, 13f, ui.muted).apply { setPadding(0, ui.dp(14), 0, ui.dp(2)) }
    private fun lp() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) }
    private fun ddmm(d: String) = "${d.substring(8)}.${d.substring(5, 7)}"
    private fun boxName(id: String) = store.ledger.boxes.firstOrNull { it.id == id }?.name ?: "?"
    private fun line(p: Payment, withBox: Boolean) =
        (if (withBox) "${boxName(p.boxId)} · " else "") + Money.uah(p.kop) + if (p.note.isNotBlank()) " · ${p.note}" else ""

    /** The payments of [day] — of [boxId], or of every box when null (then the form asks which box). */
    fun showDay(day: String, boxId: String?) {
        val l = store.ledger
        val v = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(4)); setBackgroundColor(ui.card) }
        var dlg: AlertDialog? = null
        val mine = l.payments.withIndex().filter { it.value.date == day && (boxId == null || it.value.boxId == boxId) }
        v.addView(section(if (mine.isEmpty()) "Оплат цього дня ще немає" else "Оплати цього дня · ${Money.uah(mine.sumOf { it.value.kop })} (тап — змінити)"))
        mine.forEach { (i, p) ->
            v.addView(ui.label(line(p, boxId == null), 15f).apply {
                setPadding(0, ui.dp(8), 0, ui.dp(8))
                setOnClickListener { dlg?.dismiss(); edit(i) { showDay(day, boxId) } }
            })
        }
        v.addView(section("+ оплата"))
        val boxes = l.boxes.filter { !it.technical }
        var pick: String? = boxId ?: boxes.singleOrNull()?.id
        if (boxId == null && boxes.size > 1) {
            val chips = mutableListOf<android.widget.Button>()
            fun paint() = chips.forEachIndexed { k, c -> val on = boxes[k].id == pick; c.background = ui.round(if (on) ui.accent else ui.field, 18); c.setTextColor(if (on) android.graphics.Color.BLACK else ui.text) }
            v.addView(android.widget.HorizontalScrollView(a).apply {
                isHorizontalScrollBarEnabled = false
                addView(LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    boxes.forEach { b ->
                        addView(android.widget.Button(a).apply {
                            text = b.name; isAllCaps = false; textSize = 14f; minHeight = 0; minimumHeight = 0
                            setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6))
                            setOnClickListener { pick = b.id; paint() }
                        }.also { chips += it }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
                    }
                })
            }, lp())
            paint()
        }
        val amount = amountField(); val note = noteField()
        v.addView(amount, lp()); v.addView(note, lp())
        dlg = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Оплати · ${ddmm(day)}.${day.take(4)}" + (boxId?.let { " · ${boxName(it)}" } ?: ""))
            .setView(android.widget.ScrollView(a).apply { addView(v) })
            .setPositiveButton("Додати", null)
            .setNegativeButton("Готово", null).showStyled()
        // «Додати» keeps the window: the new payment joins the list and the form is ready for the next one.
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val k = kop(amount.text.toString())
            val box = pick
            when {
                box == null -> Toast.makeText(a, "Обери бокс", Toast.LENGTH_SHORT).show()
                k == null -> Toast.makeText(a, "Вкажи суму", Toast.LENGTH_SHORT).show()
                else -> {
                    store.ledger = Boxes.setPayment(store.ledger, null, Payment(box, day, k, note.text.toString().trim()))
                    changed(); dlg.dismiss(); showDay(day, boxId)
                }
            }
        }
    }

    /** One payment: change its amount, date or note, or remove it (asks first). [after] runs once it is done. */
    fun edit(at: Int, after: () -> Unit = {}) {
        val p = store.ledger.payments.getOrNull(at) ?: return
        val v = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(4)); setBackgroundColor(ui.card) }
        val amount = amountField(java.math.BigDecimal(p.kop).movePointLeft(2).stripTrailingZeros().toPlainString())
        val date = input("Дата РРРР-ММ-ДД", InputType.TYPE_CLASS_DATETIME, p.date)
        val note = noteField(p.note)
        v.addView(section("Сума, дата, примітка"))
        listOf(amount, date, note).forEach { v.addView(it, lp()) }
        var done = false
        AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Оплата · ${boxName(p.boxId)}")
            .setView(android.widget.ScrollView(a).apply { addView(v) })
            .setPositiveButton("Зберегти") { _, _ ->
                val k = kop(amount.text.toString())
                val d = runCatching { java.time.LocalDate.parse(date.text.toString().trim()) }.getOrNull()
                if (k == null || d == null) Toast.makeText(a, "Не збережено: вкажи суму й дату РРРР-ММ-ДД", Toast.LENGTH_LONG).show()
                else { store.ledger = Boxes.setPayment(store.ledger, at, p.copy(date = d.toString(), kop = k, note = note.text.toString().trim())); changed() }
                done = true; after()
            }
            .setNeutralButton("Видалити") { _, _ ->
                done = true
                AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage("Видалити оплату ${ddmm(p.date)} · ${line(p, true)}?")
                    .setPositiveButton("Видалити") { _, _ -> store.ledger = Boxes.setPayment(store.ledger, at, null); changed(); after() }
                    .setNegativeButton("Ні") { _, _ -> after() }
                    .setOnCancelListener { after() }.showStyled()
            }
            .setNegativeButton("Скасувати") { _, _ -> done = true; after() }
            .setOnCancelListener { if (!done) after() }
            .showStyled()
    }
}

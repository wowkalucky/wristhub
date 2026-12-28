package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import java.time.LocalDate
import ua.wristhub.core.kolesa.KWallets
import ua.wristhub.core.kolesa.Topup
import ua.wristhub.core.money.MoneyInput

/**
 * A prepaid wallet of «Колеса»: its balance (top-ups minus sessions paid from it), the top-ups — the spending «Кошелі»
 * counts — and the sessions, which count only here. Bonuses are not counted.
 */
class KolesaWalletActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var store: KolesaStore
    private lateinit var body: LinearLayout
    private lateinit var wid: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Lab.guard(this, "kolesa")) return
        ui = Ui(this); window.statusBarColor = ui.bg
        store = KolesaStore(this)
        wid = intent.getStringExtra("wallet") ?: run { finish(); return }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
    }

    override fun onResume() { super.onResume(); show() }

    private fun dlg() = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    private fun show() {
        body.removeAllViews()
        val k = store.load()
        val w = k.wallets.firstOrNull { it.id == wid } ?: run { finish(); return }
        body.addView(ui.settingsHeader(this, "Колеса"))
        body.addView(ui.label("Гаманець · " + w.name + if (w.hidden) " · прихований" else "", 20f, bold = true).apply { setPadding(ui.dp(4), ui.dp(8), 0, 0) })
        val bal = KWallets.balance(k, wid)
        body.addView(ui.cardBox().apply {
            addView(ui.label("Баланс", 13f, ui.muted))
            addView(ui.label(KFmt.uah(bal), 28f, if (bal < 0) ui.warn else ui.text, bold = true))
            addView(ui.label("Поповнення — це витрата в «Кошелях»; сесії з гаманця рахуються лише тут. Бонуси не враховано.", 12.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
            addView(LinearLayout(this@KolesaWalletActivity).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(10), 0, 0)
                addView(ui.pill("+ поповнення", true, 13f) { topup(null) }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
                addView(ui.pill("Назва", false, 13f) { rename(w.name) }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
                addView(ui.pill(if (w.hidden) "Показати" else "Приховати", false, 13f) { store.update { KWallets.hide(it, wid, !w.hidden) }; show() })
            })
        })
        val tops = k.topups.filter { it.walletId == wid }.sortedByDescending { it.date }
        body.addView(ui.cardBox().apply {
            addView(ui.label("Поповнення · ${tops.size} · ${KFmt.uah(tops.sumOf { it.kop })}", 15f, bold = true))
            if (tops.isEmpty()) addView(ui.label("Поки немає. «З Кошелів» → «гаманець» або «+ поповнення».", 13f, ui.muted))
            tops.forEach { t -> addView(row("${KFmt.dmy(t.date)}${t.note.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}", KFmt.uah(t.kop)) { topup(t) }) }
        })
        val names = k.vehicles.associate { it.id to it.name }
        val ses = KWallets.sessions(k, wid).sortedByDescending { it.date }
        body.addView(ui.cardBox().apply {
            addView(ui.label("Сесії · ${ses.size} · ${KFmt.uah(ses.sumOf { it.kop })}", 15f, bold = true))
            if (ses.isEmpty()) addView(ui.label("Запис зарядки з «Чим оплачено: Гаманець» з'явиться тут.", 13f, ui.muted))
            ses.forEach { r -> addView(row(listOfNotNull(KFmt.dmy(r.date), names[r.vehicleId], r.place.takeIf { it.isNotBlank() }).joinToString(" · "), KFmt.uah(r.kop)) {
                KForms.record(this@KolesaWalletActivity, ui, store, r, r.vehicleId, null) { show() } }) }
        })
    }

    private fun row(left: String, right: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(4))
        addView(ui.label(left, 14f), LinearLayout.LayoutParams(0, -2, 1f)); addView(ui.label(right, 14f))
        setOnClickListener { onClick() }
    }

    private fun rename(cur: String) {
        val e = EditText(this).apply { setText(cur); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        dlg().setTitle("Назва гаманця").setView(LinearLayout(this).apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0); addView(e, LinearLayout.LayoutParams(-1, -2)) })
            .setPositiveButton("Зберегти") { _, _ -> store.update { KWallets.rename(it, wid, e.text.toString()) }; show() }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    /** A top-up typed by hand (cash at a terminal, a top-up the banks did not show); a linked one keeps its link. */
    private fun topup(t: Topup?) {
        var date = t?.date ?: KolesaStore.today().toString()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val sum = EditText(this).apply { hint = "Сума, ₴"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; textSize = 22f
            t?.let { setText(MoneyInput.plain(it.kop)) } }
        box.addView(sum)
        val dateB = BuildsForms.wide(ui, box).apply { text = "Дата: ${KFmt.dmy(date)}" }
        dateB.setOnClickListener { val x = LocalDate.parse(date)
            DatePickerDialog(this, { _, y, m, dd -> date = LocalDate.of(y, m + 1, dd).toString(); dateB.text = "Дата: ${KFmt.dmy(date)}" }, x.year, x.monthValue - 1, x.dayOfMonth).show() }
        val note = EditText(this).apply { hint = "Примітка"; setText(t?.note ?: "") }.also { box.addView(it) }
        val b = dlg().setTitle(if (t == null) "Поповнення" else "Поповнення · ${KFmt.dmy(t.date)}").setView(box)
            .setPositiveButton("Зберегти", null).setNegativeButton("Скасувати", null)
        if (t != null) b.setNeutralButton("Видалити") { _, _ -> store.update { KWallets.removeTopup(it, t.id) }; show() }
        val d = b.showStyled()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val kop = MoneyInput.money(sum.text.toString())?.takeIf { it > 0 } ?: run { sum.error = "впиши суму"; return@setOnClickListener }
            store.update { KWallets.upsertTopup(it, Topup(t?.id ?: KForms.newId(), wid, date, kop, note.text.toString().trim())) }
            d.dismiss(); show()
        }
    }
}

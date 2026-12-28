package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import ua.wristhub.core.money.Pay

/**
 * «Чим оплачено»: Картка / Готівка / Гаманець pills (tap the chosen one again — not said). [wallets] null — no wallet
 * option (outside «Колеса»); [addWallet] makes a new one by name and gives its id. [value] reads (pay, walletId).
 */
class PayRow(a: Activity, ui: Ui, into: LinearLayout, start: Pay?, startWallet: String?,
             private val wallets: List<Pair<String, String>>? = null, addWallet: ((String) -> String)? = null) {
    private var pay = start
    private var wallet = startWallet ?: wallets?.firstOrNull()?.first
    private var list = wallets.orEmpty()
    private val pills = LinkedHashMap<Pay, Button>()
    private val walletB: Button

    init {
        into.addView(ui.label("Чим оплачено", 12f, ui.muted).apply { setPadding(0, ui.dp(10), 0, 0) })
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(4), 0, ui.dp(2)) }
        val opts = listOf(Pay.CARD to "Картка", Pay.CASH to "Готівка") + if (wallets != null) listOf(Pay.WALLET to "Гаманець") else emptyList()
        opts.forEach { (p, name) ->
            row.addView(ui.pill(name, false, 13f) {
                pay = if (pay == p) null else p
                if (pay == Pay.WALLET && list.isEmpty() && addWallet != null) newWallet(a, addWallet)
                paint(ui)
            }.also { pills[p] = it }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
        }
        into.addView(row)
        walletB = BuildsForms.wide(ui, into)
        walletB.setOnClickListener {
            val items = list.map { it.second } + if (addWallet != null) listOf("+ Новий гаманець") else emptyList()
            KoshForms.dlg(a).setTitle("Гаманець").setItems(items.toTypedArray()) { _, i ->
                if (i < list.size) { wallet = list[i].first; paint(ui) } else newWallet(a, addWallet!!)
            }.showStyled()
        }
        paint(ui)
    }

    private lateinit var repaint: () -> Unit
    private fun newWallet(a: Activity, add: (String) -> String) {
        val e = EditText(a).apply { hint = "Назва (мережа зарядок…)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        KoshForms.dlg(a).setTitle("Новий гаманець").setView(LinearLayout(a).apply { setPadding(48, 8, 48, 0); addView(e, LinearLayout.LayoutParams(-1, -2)) })
            .setPositiveButton("Додати") { _, _ ->
                val n = e.text.toString().trim(); if (n.isEmpty()) return@setPositiveButton
                val id = add(n); list = list + (id to n); wallet = id; pay = Pay.WALLET; repaint()
            }.setNegativeButton("Скасувати", null).showStyled()
    }

    private fun paint(ui: Ui) {
        repaint = { paint(ui) }
        pills.forEach { (p, b) -> val on = p == pay; b.background = ui.round(if (on) ui.accent else ui.field, 22); b.setTextColor(if (on) android.graphics.Color.BLACK else ui.text) }
        walletB.visibility = if (pay == Pay.WALLET && list.isNotEmpty()) View.VISIBLE else View.GONE
        walletB.text = "Гаманець: " + (list.firstOrNull { it.first == wallet }?.second ?: "—") + " ▾"
    }

    /** (pay, walletId); WALLET with no wallet — not said. */
    fun value(): Pair<Pay?, String?> = if (pay == Pay.WALLET) (if (wallet != null) Pay.WALLET to wallet else null to null) else pay to null
}

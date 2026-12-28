package ua.wristhub

import android.app.Activity
import android.widget.Toast

/** An app's expectation in «Кошелі» → the screen where that record lives (its ref: «app-kind:id:date»). */
object PlanLinks {
    fun open(a: Activity, ref: String) {
        val parts = ref.split(':'); val kind = parts.getOrNull(0); val id = parts.getOrNull(1) ?: return
        try {
            when (kind) {
                "kolesa-op" -> KolesaStore(a).load().ops.firstOrNull { it.id == id }?.let { KolesaListActivity.open(a, KolesaListActivity.PLAN, it.vehicleId) }
                "kolesa-pay" -> KolesaStore(a).load().deals.firstOrNull { it.id == id }?.let { KolesaListActivity.open(a, KolesaListActivity.DEALS, it.vehicleId) }
                "kolesa" -> KolesaStore(a).load().records.firstOrNull { it.id == id }?.let { KolesaListActivity.open(a, KolesaListActivity.RECORDS, it.vehicleId, it.date.take(7)) }
                "builds" -> BuildsStore(a, readOnly = true).load().expenses.firstOrNull { it.id == id }?.let { e ->
                    BuildsExpensesActivity.open(a, obj = e.objId ?: BuildsStore(a, readOnly = true).load().stages.firstOrNull { it.id == e.stageId }?.objId) }
                "oseli" -> OseliStore(a).load().charges.firstOrNull { it.id == id }?.let { OseliTypeActivity.open(a, it.typeId) }
                "kolesa-topup" -> KolesaStore(a).load().topups.firstOrNull { it.id == id }?.let {
                    a.startActivity(android.content.Intent(a, KolesaWalletActivity::class.java).putExtra("wallet", it.walletId)) }
                "kolesa-use" -> KolesaListActivity.open(a, KolesaListActivity.RECORDS, id)
                "oseli-exp" -> OseliTypeActivity.open(a, id)
                "builds-pay" -> BuildsExpensesActivity.open(a, deals = true, deal = id)
                else -> null
            } ?: Toast.makeText(a, "Запису вже немає", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { Toast.makeText(a, "Не вдалося відкрити", Toast.LENGTH_SHORT).show() }
    }
}

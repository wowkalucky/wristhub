package ua.wristhub.core.kolesa

import ua.wristhub.core.koshel.Koshel
import ua.wristhub.core.koshel.Link
import ua.wristhub.core.money.Pay

/** Prepaid wallets of «Колеса»: the balance, the wallet a vehicle used last, top-ups taken from «Кошелі». */
object KWallets {
    fun sessions(k: Kolesa, walletId: String): List<Rec> = k.records.filter { it.pay == Pay.WALLET && it.walletId == walletId }

    /** Top-ups minus sessions paid from it (bonuses are not counted). */
    fun balance(k: Kolesa, walletId: String): Long =
        k.topups.filter { it.walletId == walletId }.sumOf { it.kop } - sessions(k, walletId).sumOf { it.kop }

    /** The wallet the vehicle paid from last — offered first. */
    fun lastWallet(k: Kolesa, vehicleId: String): String? =
        k.records.filter { it.vehicleId == vehicleId && it.pay == Pay.WALLET && it.walletId != null }.maxByOrNull { it.date }?.walletId

    fun add(k: Kolesa, name: String, id: String): Kolesa = if (name.isBlank()) k else k.copy(wallets = k.wallets + Wallet(id, name.trim()))
    fun rename(k: Kolesa, id: String, name: String): Kolesa = if (name.isBlank()) k else k.copy(wallets = k.wallets.map { if (it.id == id) it.copy(name = name.trim()) else it })
    /** A wallet is never deleted: its sessions and top-ups keep their history. */
    fun hide(k: Kolesa, id: String, hidden: Boolean = true): Kolesa = k.copy(wallets = k.wallets.map { if (it.id == id) it.copy(hidden = hidden) else it })

    fun upsertTopup(k: Kolesa, t: Topup): Kolesa = k.copy(topups = k.topups.filter { it.id != t.id } + t)
    fun removeTopup(k: Kolesa, id: String): Kolesa = k.copy(topups = k.topups.filter { it.id != id })

    /** «Поповнення гаманця» from «З Кошелів»: a top-up of the operation's sum, the operation linked to it. */
    fun topupFrom(k: Kolesa, kosh: Koshel, opId: String, date: String, kop: Long, walletId: String, id: String): Pair<Kolesa, Koshel> =
        upsertTopup(k, Topup(id, walletId, date, kop, pay = Pay.CARD)) to kosh.copy(links = kosh.links.filter { it.opId != opId } + Link(opId, "kolesa-topup:$id", true))
}

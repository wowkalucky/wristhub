package ua.wristhub.core.koshel

import ua.wristhub.core.builds.Builds
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.oseli.Oseli
import ua.wristhub.core.oseli.CapWhat
import ua.wristhub.core.oseli.Sign

/** The spending of «Колеса», «Будови», «Оселі» as [AppRecord]s — read only; [usdKop]: hryvnias of dollars on a date. */
object KSources {
    internal val KOLESA = mapOf(
        "fuel" to "transport.fuel", "charge" to "transport.fuel",
        "park" to "transport.use", "wash" to "transport.use", "toll" to "transport.use",
        "service" to "transport.service", "repair" to "transport.service", "tires" to "transport.service", "parts" to "transport.service",
        "insurance" to "transport.mandatory", "tax" to "transport.mandatory", "inspect" to "transport.mandatory", "fines" to "transport.mandatory",
        "credit" to "transport.credit", "buy" to "transport.service",
    )

    private fun kop(kop: Long, usd: Long?, date: String, usdKop: (String, Long) -> Long?): Long? =
        kop.takeIf { it > 0 } ?: usd?.let { usdKop(date, it) }

    fun kolesa(k: Kolesa, usdKop: (String, Long) -> Long?): List<AppRecord> {
        val names = k.vehicles.associate { it.id to it.name }
        // A hidden vehicle (sold long ago, an example) stays out of «Кошелі».
        val hidden = k.vehicles.filter { it.hidden }.map { it.id }.toSet()
        // Paid from a wallet: its top-up was the spending, the session is only «Колеса» analytics.
        // A sold vehicle counts for its months of ownership (the same rule as «Колеса» fact).
        val soldOn = k.vehicles.filter { it.soldOn != null }.associate { it.id to it.soldOn!! }
        val recs = k.records.filter { it.catId != "sell" && it.vehicleId !in hidden && it.pay != ua.wristhub.core.money.Pay.WALLET &&
            soldOn[it.vehicleId]?.let { s -> it.date <= s } ?: true }.mapNotNull { r ->
            val sum = kop(r.kop, r.usdCents, r.date, usdKop) ?: return@mapNotNull null
            val cat = k.categories.firstOrNull { it.id == r.catId }?.name ?: r.catId
            AppRecord("kolesa:${r.id}", "kolesa", r.date, false, sum, KOLESA[r.catId] ?: "transport.service",
                "Колеса · ${names[r.vehicleId] ?: ""} · $cat", r.catId == "buy", pay = r.pay)
        }
        val buys = k.vehicles.filter { !it.hidden }.mapNotNull { v ->
            val d = v.boughtOn ?: return@mapNotNull null
            val sum = kop(v.buyKop ?: 0, v.buyUsdCents, d, usdKop) ?: return@mapNotNull null
            AppRecord("kolesa-buy:${v.id}", "kolesa", d, false, sum, "transport.service", "Колеса · купівля · ${v.name}", true)
        }
        val wallets = k.wallets.associate { it.id to it.name }
        val topups = k.topups.filter { it.kop > 0 }.map { t ->
            AppRecord("kolesa-topup:${t.id}", "kolesa", t.date, false, t.kop, "transport.fuel", "Колеса · поповнення · ${wallets[t.walletId] ?: ""}", false,
                pay = t.pay)
        }
        // Selling a vehicle is capital coming back, not income.
        val sales = k.vehicles.filter { !it.hidden }.mapNotNull { v ->
            val d = v.soldOn ?: return@mapNotNull null
            val sum = kop(v.soldKop ?: 0, v.soldUsdCents, d, usdKop) ?: return@mapNotNull null
            AppRecord("kolesa-sale:${v.id}", "kolesa", d, false, sum, "transport.service", "Колеса · продаж · ${v.name}", true, inflow = true)
        }
        return recs + buys + topups + sales
    }

    fun builds(b: Builds, usdKop: (String, Long) -> Long?): List<AppRecord> {
        val capital = b.stages.filter { it.capital || it.startup }.map { it.id }.toSet()
        val objs = b.objects.associate { it.id to it.name }
        val stageObj = b.stages.associate { it.id to it.objId }
        // A hidden object (an example, someone else's) stays out of «Кошелі».
        val hidden = b.objects.filter { it.hidden }.map { it.id }.toSet()
        return b.expenses.mapNotNull { e ->
            if ((e.objId ?: stageObj[e.stageId]) in hidden) return@mapNotNull null
            val sum = kop(e.kop, e.usdCents, e.date, usdKop) ?: return@mapNotNull null
            val obj = objs[e.objId ?: stageObj[e.stageId]] ?: ""
            val cat = b.categories.firstOrNull { it.id == e.catId }?.name ?: e.catId
            AppRecord("builds:${e.id}", "builds", e.date, false, sum, "renovation.all", "Будови · $obj · $cat", e.stageId in capital, pay = e.pay)
        }
    }

    /** Facts of expense types — money that moved, on its day; old charges (history typed from bills) stay in «Оселі». */
    fun oseli(o: Oseli): List<AppRecord> {
        val hiddenHomes = o.homes.filter { it.hidden }.map { it.id }.toSet()
        val types = o.types.filter { it.sign == Sign.EXPENSE && it.homeId !in hiddenHomes }.associateBy { it.id }
        val homes = o.homes.associate { it.id to it.name }
        val facts = o.charges.filter { it.isFact && it.typeId in types && it.kop > 0 }.map { c ->
            val t = types.getValue(c.typeId)
            AppRecord("oseli:${c.id}", "oseli", c.date!!, false, c.kop, chargeCat(t.name), "Оселі · ${homes[t.homeId] ?: ""} · ${t.name}", false, pay = c.pay)
        }
        // Capital of a home (buying it, a renovation) — capital in «Кошелі» too, dated to the day.
        val capital = o.homes.filter { !it.hidden }.flatMap { h ->
            h.capital.filter { it.kop > 0 }.map { c ->
                val (cat, what) = when (c.what) { CapWhat.BUY -> "home.other" to "купівля"; CapWhat.RENOVATION -> "renovation.all" to "ремонт"; CapWhat.OTHER -> "home.other" to "капітальне" }
                AppRecord("oseli-cap:${c.id}", "oseli", c.date, false, c.kop, cat, "Оселі · ${h.name} · $what", true)
            }
        }
        return facts + capital
    }

    /** The old records of charges (by month, with «разом за місяць» groups) — only to find what paid them once. */
    fun oseliLegacy(o: Oseli): List<AppRecord> {
        val hiddenHomes = o.homes.filter { it.hidden }.map { it.id }.toSet()
        val types = o.types.filter { it.sign == Sign.EXPENSE && it.homeId !in hiddenHomes }.associateBy { it.id }
        val cs = o.charges.filter { !it.isFact && it.typeId in types && it.kop > 0 }
        val groups = cs.groupBy { types.getValue(it.typeId).homeId to it.month }.filterValues { it.size >= 2 }
        fun gref(home: String, month: String) = "oseli-month:$home:$month"
        val single = cs.map { c ->
            val t = types.getValue(c.typeId)
            AppRecord("oseli:${c.id}", "oseli", "${c.month}-01", true, c.kop, chargeCat(t.name), t.name, false,
                gref(t.homeId, c.month).takeIf { (t.homeId to c.month) in groups })
        }
        val together = groups.map { (key, list) -> AppRecord(gref(key.first, key.second), "oseli", "${key.second}-01", true, list.sumOf { it.kop }, "home.utilities", "разом", false) }
        return single + together
    }

    internal fun chargeCat(name: String): String {
        val n = name.lowercase()
        return when { "податок" in n || "земл" in n -> "tax.all"; "оренда" in n -> "home.rent"; else -> "home.utilities" }
    }
}

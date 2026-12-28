package ua.wristhub

import android.content.Context
import ua.wristhub.core.koshel.KOseliFacts

/**
 * 0.25: once, old «Оселі» charges paid by a «Кошелі» operation become facts (that operation's day and sum) and the
 * operation is linked to them. Runs from «Оселі» and from «Кошелі», whichever opens first; nothing happens twice.
 */
object OseliMigration {
    @Synchronized fun run(ctx: Context) {
        val app = ctx.applicationContext
        if (!Lab.on(app, "oseli")) return
        val os = OseliStore(app)
        if (os.broken) return
        val o = os.load()
        if (o.factsOn != null) return
        val ks = KoshelStore(app)
        val k = ks.load()
        val today = OseliStore.today().toString()
        val others = try { ks.records(k).filter { it.app != "oseli" } } catch (e: Exception) { emptyList() }
        val (o2, k2) = KOseliFacts.migrate(o, k, others, today)
        // «Оселі» first: if «Кошелі» then fails, the facts carry their operation ids and pair again by sum and day.
        if (!os.update { cur -> if (cur.factsOn != null) cur else o2 }) return
        val added = k2.links - k.links.toSet()
        if (added.isNotEmpty()) ks.update { cur -> cur.copy(links = cur.links.filter { l -> added.none { it.opId == l.opId } } + added) }
    }
}

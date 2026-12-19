package ua.wristhub.core.boxes

import java.time.YearMonth
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import ua.wristhub.core.Envelope
import ua.wristhub.core.HubContext
import ua.wristhub.core.HubModule
import ua.wristhub.core.errorPayload

/** What the watch's «Бокси» needs from the phone. */
interface BoxesSource {
    fun enabled(): Boolean
    fun ledger(): Ledger
    fun cabinet(): Map<String, Int>
    fun now(): YearMonth
}

/**
 * «Бокси» on the watch — the widget's ring, nothing more. On "boxes.state" it answers
 * {now, n (live boxes), months: [{m, k? (kWh; absent = «?»), b (box numbers), x (not distributed)}]} or {off: true}.
 * Nothing leaves the phone but box numbers and kWh.
 */
class BoxesModule(private val src: BoxesSource) : HubModule {
    override val app = "boxes"
    override val allowedHosts = emptySet<String>()

    override fun handle(env: Envelope, ctx: HubContext, reply: (JsonObject) -> Unit) {
        if (env.type != "boxes.state") { reply(errorPayload("unknown-type")); return }
        if (!src.enabled()) { reply(buildJsonObject { put("off", JsonPrimitive(true)) }); return }
        val l = src.ledger()
        val now = src.now()
        fun num(s: String) = JsonPrimitive(s.removePrefix("Б"))
        reply(buildJsonObject {
            put("now", JsonPrimitive(now.toString()))
            put("n", JsonPrimitive(l.boxes.count { !it.technical }))
            put("months", JsonArray(OpenMonths.list(l, src.cabinet(), now).map { m ->
                buildJsonObject {
                    put("m", JsonPrimitive(m.month))
                    m.kwh?.let { put("k", JsonPrimitive(it)) }
                    put("b", JsonArray(m.all.map(::num)))
                    put("x", JsonArray(m.missing.map(::num)))
                }
            }))
        })
    }
}

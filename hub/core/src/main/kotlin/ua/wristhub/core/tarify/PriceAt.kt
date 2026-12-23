package ua.wristhub.core.tarify

import java.time.YearMonth
import kotlin.math.roundToLong

/**
 * The unit price of a metering point for a month, in kopecks (day, night) — only where «Тарифи» know it: household
 * electricity from the month its price starts (night = half of day on a two-zone meter), gas per month by the point's
 * supplier without delivery (billed apart), non-household by its month page. Null otherwise. Read-only.
 */
object PriceAt {
    fun of(p: MeterPoint, month: String, data: TariffData?, gas: List<GasMonth>): Pair<Long, Long?>? {
        val ym = try { YearMonth.parse(month) } catch (e: Exception) { return null }
        return when (p.category) {
            Category.HOUSEHOLD -> {
                val h = data?.household ?: return null
                if (ym.isBefore(YearMonth.from(h.fromDate))) return null
                val day = (if (p.vat) h.kopVat else h.kopExVat).toLong()
                day to (if (p.zoning == Zoning.TWO_ZONE) (day / 2.0).roundToLong() else null)
            }
            Category.GAS -> {
                val g = gas.firstOrNull { it.month == month } ?: return null
                val o = GasModel.offer(p, g) ?: return null
                ((o.annual ?: o.monthly ?: return null) * 100).roundToLong() to null
            }
            Category.NON_HOUSEHOLD -> {
                val m = data?.months?.firstOrNull { it.month == ym } ?: return null
                val ex = if (p.voltageClass == 1) m.class1KopExVat else m.class2KopExVat
                (if (p.vat) ex * 1.2 else ex).roundToLong() to null
            }
        }
    }
}

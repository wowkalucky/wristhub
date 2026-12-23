package ua.wristhub

import android.content.Context
import ua.wristhub.core.oseli.OCalendar

/** The local calendar «Оселі»: [OCalendar.events] kept in it by [LocalCalendar]. */
class OseliCalendar(private val ctx: Context) {
    private val cal = LocalCalendar(ctx, ACCOUNT, "oseli", "Оселі", 0xFF5BB974.toInt(), OCalendar.PREFIX, "Оселі")

    fun hasPermission() = cal.hasPermission()

    fun sync(): String = cal.sync { OCalendar.events(OseliStore(ctx).load(), OseliStore.today().toString()) }

    companion object { const val ACCOUNT = "WristHub Оселі" }
}

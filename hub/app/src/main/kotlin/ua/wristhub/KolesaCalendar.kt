package ua.wristhub

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import java.time.LocalDate
import ua.wristhub.core.kolesa.KCalendar
import ua.wristhub.core.kolesa.KEvent
import ua.wristhub.core.kolesa.KExisting
import ua.wristhub.core.svitlo.OutageCalendar

/** The local calendar «Колеса»: [KCalendar.events] kept in it by [LocalCalendar]. */
class KolesaCalendar(private val ctx: Context) {
    private val cal = LocalCalendar(ctx, ACCOUNT, "kolesa", "Колеса", 0xFF2E9BD6.toInt(), KCalendar.PREFIX, "Колеса")

    fun hasPermission() = cal.hasPermission()

    /** Applies the data to the calendar; returns a status line. */
    fun sync(): String = cal.sync { KCalendar.events(KolesaStore(ctx).load(), KolesaStore.today().toString()) }

    companion object { const val ACCOUNT = "WristHub Колеса" }
}

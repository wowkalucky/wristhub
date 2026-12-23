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

/**
 * A local calendar of one micro-app, under its own account (so «Світло»'s lookup never meets it); Huawei Health carries
 * it to the watch. Holds the app's events (keys starting with [prefix]) in step with the desired list: events move in
 * place, past ones stay. Without the permission it touches nothing. Shared by «Колеса» and «Оселі».
 */
class LocalCalendar(
    private val ctx: Context, private val account: String, private val name: String, private val display: String,
    private val color: Int, private val prefix: String, private val log: String,
) {
    private val cr = ctx.contentResolver

    fun hasPermission() = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        .all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun asSync(uri: Uri): Uri = uri.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, account)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()

    private fun calendarId(create: Boolean): Long? {
        cr.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID), "${Calendars.ACCOUNT_NAME}=? AND ${Calendars.ACCOUNT_TYPE}=?",
            arrayOf(account, CalendarContract.ACCOUNT_TYPE_LOCAL), null)?.use { if (it.moveToFirst()) return it.getLong(0) }
        if (!create) return null
        val v = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, account)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, name)
            put(Calendars.CALENDAR_DISPLAY_NAME, display)
            put(Calendars.CALENDAR_COLOR, color)
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.OWNER_ACCOUNT, account)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
            put(Calendars.CALENDAR_TIME_ZONE, OutageCalendar.KYIV.id)
        }
        return cr.insert(asSync(Calendars.CONTENT_URI), v)?.lastPathSegment?.toLongOrNull()
    }

    private fun existing(cal: Long): List<KExisting> {
        val out = mutableListOf<KExisting>()
        cr.query(Events.CONTENT_URI, arrayOf(Events._ID, Events.SYNC_DATA1, Events.DTSTART, Events.TITLE),
            "${Events.CALENDAR_ID}=? AND ${Events.DELETED}=0", arrayOf(cal.toString()), null)?.use {
            while (it.moveToNext()) {
                val key = it.getString(1) ?: continue
                if (key.startsWith(prefix)) out += KExisting(it.getLong(0), key, it.getLong(2), it.getString(3) ?: "")
            }
        }
        // The earliest reminder of each: a changed «нагадувати за» must reach events already there.
        return out.map { e -> e.copy(remindMin = cr.query(Reminders.CONTENT_URI, arrayOf(Reminders.MINUTES), "${Reminders.EVENT_ID}=?", arrayOf(e.id.toString()), null)
            ?.use { c -> var m = -1; while (c.moveToNext()) m = maxOf(m, c.getInt(0)); m.takeIf { it >= 0 } }) }
    }

    private fun values(cal: Long, e: KEvent) = ContentValues().apply {
        put(Events.CALENDAR_ID, cal); put(Events.TITLE, e.title); put(Events.DTSTART, e.startMs); put(Events.DTEND, e.endMs)
        put(Events.EVENT_TIMEZONE, OutageCalendar.KYIV.id); put(Events.SYNC_DATA1, e.key); put(Events.HAS_ALARM, 1)
    }

    private fun remind(id: Long, e: KEvent) {
        cr.delete(Reminders.CONTENT_URI, "${Reminders.EVENT_ID}=?", arrayOf(id.toString()))
        listOf(e.remindMin, 0).distinct().forEach { m ->
            cr.insert(Reminders.CONTENT_URI, ContentValues().apply { put(Reminders.EVENT_ID, id); put(Reminders.MINUTES, m); put(Reminders.METHOD, Reminders.METHOD_ALERT) })
        }
    }

    /** Puts the events [desired] builds into the calendar; [desired] runs under the lock, so the newest data always lands last. */
    fun sync(desired: () -> List<KEvent>): String = synchronized(lock) {
        if (!hasPermission()) return "немає дозволу на календар"
        val desired = desired()
        val cal = calendarId(create = desired.isNotEmpty()) ?: return "календар порожній"
        val todayStart = LocalDate.now(OutageCalendar.KYIV).atStartOfDay(OutageCalendar.KYIV).toInstant().toEpochMilli()
        val ops = KCalendar.diff(desired, existing(cal), todayStart)
        ops.delete.forEach { cr.delete(asSync(Uri.withAppendedPath(Events.CONTENT_URI, it.toString())), null, null) }
        ops.update.forEach { (id, e) -> cr.update(asSync(Uri.withAppendedPath(Events.CONTENT_URI, id.toString())), values(cal, e), null, null); remind(id, e) }
        ops.insert.forEach { e -> cr.insert(asSync(Events.CONTENT_URI), values(cal, e))?.lastPathSegment?.toLongOrNull()?.let { remind(it, e) } }
        val s = "календар: +${ops.insert.size}, змінено ${ops.update.size}, прибрано ${ops.delete.size}"
        if (ops.insert.size + ops.update.size + ops.delete.size > 0) HubLog.add("$log: $s")
        s
    }

    companion object { private val lock = Any() }
}

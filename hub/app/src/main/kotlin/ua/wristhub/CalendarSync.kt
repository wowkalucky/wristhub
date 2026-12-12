package ua.wristhub

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import ua.wristhub.core.svitlo.CalOps
import ua.wristhub.core.svitlo.Existing
import ua.wristhub.core.svitlo.FetchResult
import ua.wristhub.core.svitlo.OutageCalendar
import java.time.LocalDate

class CalendarPrefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("calendar", Context.MODE_PRIVATE)
    var enabled: Boolean
        get() = p.getBoolean("enabled", true)
        set(v) = p.edit().putBoolean("enabled", v).apply()
    var reminderMin: Int
        get() = p.getInt("reminder", 30)
        set(v) = p.edit().putInt("reminder", v).apply()
    var pendingRebuild: Boolean
        get() = p.getBoolean("pendingRebuild", false)
        set(v) = p.edit().putBoolean("pendingRebuild", v).apply()
    /** Queue/account/operator changed: upcoming events belong to the old configuration. */
    var pendingReset: Boolean
        get() = p.getBoolean("pendingReset", false)
        set(v) = p.edit().putBoolean("pendingReset", v).apply()
    var lastStatus: String
        get() = p.getString("status", "") ?: ""
        set(v) = p.edit().putString("status", v).apply()
}

/** Mirrors outages into a local calendar «Світло»; Huawei Health syncs it to the watch. */
class CalendarSync(private val ctx: Context) {
    private val cr = ctx.contentResolver
    private val prefs = CalendarPrefs(ctx)

    fun hasPermission() = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        .all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun asSync(uri: Uri): Uri = uri.buildUpon()
        .appendQueryParameter(android.provider.CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, ACCOUNT)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, android.provider.CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()

    private fun calendarId(): Long? {
        cr.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID),
            "${Calendars.ACCOUNT_NAME}=? AND ${Calendars.ACCOUNT_TYPE}=?",
            arrayOf(ACCOUNT, android.provider.CalendarContract.ACCOUNT_TYPE_LOCAL), null)?.use { if (it.moveToFirst()) return it.getLong(0) }
        val v = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, ACCOUNT)
            put(Calendars.ACCOUNT_TYPE, android.provider.CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, "svitlo")
            put(Calendars.CALENDAR_DISPLAY_NAME, "Світло")
            put(Calendars.CALENDAR_COLOR, 0xFFFF7A1A.toInt())
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.OWNER_ACCOUNT, ACCOUNT)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
            put(Calendars.CALENDAR_TIME_ZONE, OutageCalendar.KYIV.id)
        }
        return cr.insert(asSync(Calendars.CONTENT_URI), v)?.lastPathSegment?.toLongOrNull()
    }

    private fun existing(cal: Long): List<Existing> {
        val out = mutableListOf<Existing>()
        cr.query(Events.CONTENT_URI, arrayOf(Events._ID, Events.SYNC_DATA1, Events.DTSTART),
            "${Events.CALENDAR_ID}=? AND ${Events.DELETED}=0", arrayOf(cal.toString()), null)?.use {
            while (it.moveToNext()) out += Existing(it.getLong(0), it.getString(1) ?: "", it.getLong(2))
        }
        return out
    }

    private fun todayStart() = LocalDate.now(OutageCalendar.KYIV).atStartOfDay(OutageCalendar.KYIV).toInstant().toEpochMilli()

    private fun delete(id: Long) = cr.delete(asSync(Uri.withAppendedPath(Events.CONTENT_URI, id.toString())), null, null)

    /**
     * Applies a fetch. A failed fetch never touches the calendar; days the response does not cover
     * are left alone; switching the calendar off removes only our upcoming events. Returns a status line.
     */
    /** Deletes every upcoming «Світло» event (past ones stay as history). Returns how many, or null without permission. */
    fun reset(): Int? {
        if (!hasPermission()) return null
        val cal = calendarId() ?: return null
        val ids = OutageCalendar.removeFuture(existing(cal), System.currentTimeMillis())
        ids.forEach { delete(it) }
        return ids.size
    }

    fun sync(r: FetchResult, rebuild: Boolean = false): String {
        if (!hasPermission()) return "немає дозволу на календар"
        val cal = calendarId() ?: return "не вдалося створити календар"
        val existing = existing(cal)
        if (!prefs.enabled) {
            val ids = OutageCalendar.removeFuture(existing, todayStart())
            ids.forEach { delete(it) }
            return "календар вимкнено" + if (ids.isNotEmpty()) " (прибрано ${ids.size})" else ""
        }
        if (r.queue == null || r.days == null) return "розклад недоступний (${r.error}) — календар без змін"
        val current = if (rebuild) {
            // Reminder changed: recreate upcoming events so each carries the new reminder.
            OutageCalendar.removeFuture(existing, System.currentTimeMillis()).forEach { delete(it) }
            existing(cal)
        } else existing
        val desired = OutageCalendar.events(r.queue!!, r.days!!)
        val ops: CalOps = OutageCalendar.diff(desired, current, todayStart(), r.days!!.map { it.date }.toSet())
        ops.delete.forEach { delete(it) }
        val rem = prefs.reminderMin
        var added = 0
        ops.insert.forEach { e ->
            val v = ContentValues().apply {
                put(Events.CALENDAR_ID, cal)
                put(Events.TITLE, e.title)
                put(Events.DTSTART, e.startMs)
                put(Events.DTEND, e.endMs)
                put(Events.EVENT_TIMEZONE, OutageCalendar.KYIV.id)
                put(Events.SYNC_DATA1, e.key)
                put(Events.HAS_ALARM, if (rem > 0) 1 else 0)
            }
            val id = cr.insert(asSync(Events.CONTENT_URI), v)?.lastPathSegment?.toLongOrNull() ?: return@forEach
            added++
            if (rem > 0) cr.insert(Reminders.CONTENT_URI, ContentValues().apply {
                put(Reminders.EVENT_ID, id); put(Reminders.MINUTES, rem); put(Reminders.METHOD, Reminders.METHOD_ALERT)
            })
        }
        return "черга ${r.queue}: подій ${desired.size}, +$added / −${ops.delete.size}"
    }

    companion object { const val ACCOUNT = "WristHub" }
}

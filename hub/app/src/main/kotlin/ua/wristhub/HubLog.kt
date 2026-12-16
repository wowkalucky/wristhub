package ua.wristhub

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small in-memory log shown on the main screen (and mirrored to logcat). */
object HubLog {
    private val lines = ArrayDeque<String>()
    var listener: (() -> Unit)? = null

    @Synchronized fun add(msg: String) {
        android.util.Log.i("WristHub", msg)
        lines.addFirst(SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date()) + "  " + msg)
        while (lines.size > 60) lines.removeLast()
        listener?.invoke()
    }

    /** Something shown alongside the log changed (e.g. the watch state): refresh the screen. */
    fun changed() { listener?.invoke() }

    @Synchronized fun text(): String = lines.joinToString("\n")
}

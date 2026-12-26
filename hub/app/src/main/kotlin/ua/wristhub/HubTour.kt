package ua.wristhub

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.ScrollView
import ua.wristhub.core.TourStep

/**
 * An app's guide over its real screen (the «Світло» coach marks for every app): each step dims the screen around the view
 * tagged «tour:<target>», scrolls it into view and explains it. Shown once by itself (per [version]), again from the
 * help's «Показати гід». Views are looked up at each step — screens rebuild them. The data is never touched.
 */
class HubTour(private val a: Activity, private val ui: Ui, private val topic: String, private val version: Int,
              private val steps: List<TourStep>, private val scroll: () -> ScrollView?) {
    private val overlay by lazy { CoachOverlay(a, ui) }
    private var shown: List<TourStep> = emptyList()
    private var at = -1
    val running get() = at >= 0

    private fun target(key: String): View? = a.window.decorView.findViewWithTag<View>("tour:$key")?.takeIf { it.isShown && it.height > 0 }

    /** Starts when at least [min] steps have their view on the screen. */
    fun start(min: Int = 1): Boolean {
        if (running) return true
        shown = steps.filter { target(it.target) != null }
        if (shown.size < min) return false
        at = 0
        overlay.onNext = { if (at >= shown.size - 1) finish() else { at++; step() } }
        overlay.onSkip = { finish() }
        overlay.onMore = { SvitloHelpActivity.open(a, shown[at].helpId, topic) }
        step()
        return true
    }

    private fun step() {
        val s = shown[at]
        val v = target(s.target) ?: run { if (at < shown.size - 1) { at++; step() } else finish(); return }
        val sc = scroll()
        val show = { overlay.show(v, s.title, s.body, "${at + 1} / ${shown.size}", at == shown.size - 1) }
        if (sc == null) { show(); return }
        sc.post {
            if (!running || shown.getOrNull(at) !== s) return@post
            // The target about a quarter from the top (tall ones to the top, so the bubble fits below).
            val loc = IntArray(2); v.getLocationInWindow(loc); val sl = IntArray(2); sc.getLocationInWindow(sl)
            val y = sc.scrollY + (loc[1] - sl[1]) - (if (v.height > sc.height / 3) ui.dp(24) else sc.height / 4)
            sc.scrollTo(0, maxOf(0, y))
            show()
        }
    }

    fun finish() {
        if (!running) return
        a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(topic, version).apply()
        at = -1; overlay.dismiss()
    }

    /** Back during the guide ends it; true when it was running. */
    fun back(): Boolean = running.also { if (it) finish() }

    /**
     * After the screen is drawn: asked for ([forced], from the help) — start; otherwise once per [version] when the
     * screen shows enough of itself (the data may still be loading: tried again a moment later).
     */
    fun onShown(forced: Boolean) {
        if (running) return
        val seen = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(topic, 0)
        if (!forced && seen >= version) return
        val root = a.window.decorView
        root.postDelayed({ if (!a.isDestroyed && !start(if (forced) 1 else 3)) root.postDelayed({ if (!a.isDestroyed) start(if (forced) 1 else 3) }, 1500) }, 600)
    }

    companion object {
        const val EXTRA = "tour"
        private const val PREFS = "tours"
        /** Tag [v] as the guide's [key] target. */
        fun <T : View> mark(v: T, key: String): T = v.apply { tag = "tour:$key" }
    }
}

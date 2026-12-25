package ua.wristhub

import android.app.Activity
import android.view.DragEvent
import android.view.View
import android.widget.LinearLayout

/**
 * A settings list the owner drags into order (apps, objects, homes, vehicles): long press a row and drag it. An orange
 * line shows where it lands — above the row when it comes from below, under it when from above.
 */
object DragRows {
    /**
     * One slot per id in [into]. [row] builds the row and gets `grab`: call it with the view whose long press starts the
     * drag. A drop calls [moved] with the dragged id and the index it lands at. With one item nothing drags.
     */
    fun add(a: Activity, ui: Ui, into: LinearLayout, ids: List<String>, moved: (id: String, index: Int) -> Unit, row: (i: Int, grab: (View) -> Unit) -> View) {
        ids.forEachIndexed { i, id ->
            fun line() = View(a).apply { setBackgroundColor(ui.accent); visibility = View.INVISIBLE }
            val above = line(); val below = line()
            val slot = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            slot.addView(above, LinearLayout.LayoutParams(-1, ui.dp(3)))
            if (ids.size > 1) slot.setOnDragListener { _, e ->
                val dragged = e.localState as? String
                val from = ids.indexOf(dragged)
                fun mark(on: Boolean) {
                    above.visibility = if (on && from > i) View.VISIBLE else View.INVISIBLE
                    below.visibility = if (on && from in 0 until i) View.VISIBLE else View.INVISIBLE
                }
                when (e.action) {
                    DragEvent.ACTION_DRAG_ENTERED -> mark(true)
                    DragEvent.ACTION_DRAG_EXITED -> mark(false)
                    DragEvent.ACTION_DRAG_ENDED -> { mark(false); slot.alpha = 1f }
                    DragEvent.ACTION_DROP -> { mark(false); if (from >= 0 && dragged != null) moved(dragged, i) }
                }
                true
            }
            val grab: (View) -> Unit = { v ->
                if (ids.size > 1) v.setOnLongClickListener { slot.startDragAndDrop(null, View.DragShadowBuilder(slot), id, 0); slot.alpha = 0.4f; true }
            }
            slot.addView(row(i, grab))
            slot.addView(below, LinearLayout.LayoutParams(-1, ui.dp(3)))
            into.addView(slot)
        }
    }
}

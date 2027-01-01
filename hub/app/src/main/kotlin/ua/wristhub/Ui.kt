package ua.wristhub

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Shared look of the hub screens (programmatic, no XML). */
class Ui(private val a: Activity) {
    val bg = Color.parseColor("#14161A")
    val card = Color.parseColor("#1E2126")
    val text = Color.parseColor("#F2F4F7")
    val muted = Color.parseColor("#9AA4AF")
    val accent = Color.parseColor("#FF7A1A")
    val ok = Color.parseColor("#4CC38A")
    val warn = Color.parseColor("#FF9A52")
    val field = Color.parseColor("#2A2E35")

    fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()
    fun round(color: Int, r: Int = 16) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }
    fun label(s: String, size: Float = 15f, color: Int = text, bold: Boolean = false) = TextView(a).apply {
        this.text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    fun cardBox() = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL; background = round(card); setPadding(dp(16), dp(14), dp(16), dp(16))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
    }
    fun pill(s: String, filled: Boolean, size: Float = 15f, onClick: () -> Unit) = Button(a).apply {
        this.text = s; isAllCaps = false; textSize = size; maxLines = 1
        setTextColor(if (filled) Color.BLACK else this@Ui.text)
        minHeight = dp(44); minimumHeight = dp(44); minWidth = 0; minimumWidth = 0
        setPadding(dp(14), dp(8), dp(14), dp(8))
        stateListAnimator = null
        background = round(if (filled) accent else field, 22); setOnClickListener { onClick() }
    }

    /** Switch tinted like the calendar one: orange when on, grey when off (the default dark theme makes them look alike). */
    fun switch(on: Boolean, onChange: (Boolean) -> Unit) = android.widget.Switch(a).apply {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = android.content.res.ColorStateList(states, intArrayOf(accent, muted))
        trackTintList = android.content.res.ColorStateList(states, intArrayOf(Color.parseColor("#7A4A2A"), Color.parseColor("#3A4048")))
        isChecked = on
        setOnCheckedChangeListener { _, v -> onChange(v) }
    }

    /** Scrollable dark page; targetSdk 35 is edge-to-edge, so keep content clear of system bars. */
    fun page(root: View): ScrollView = ScrollView(a).apply {
        setBackgroundColor(bg); addView(root)
        setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }
    }
}

/**
 * Dialog buttons by role: the main action (positive) in the accent, «Видалити…» in red wherever it sits, the rest plain.
 * Use instead of `AlertDialog.Builder.show()`.
 */
fun android.app.AlertDialog.Builder.showStyled(): android.app.AlertDialog = show().also { it.paintButtons() }

/** A form that starts with a number: [field] focused and the keyboard open at once. */
fun android.app.AlertDialog.keyboard(field: View): android.app.AlertDialog = apply {
    field.requestFocus()
    window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
}

fun android.app.AlertDialog.paintButtons() {
    val accent = Color.parseColor("#FF7A1A"); val danger = Color.parseColor("#E5484D"); val plain = Color.parseColor("#C9D1DA")
    listOf(android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEGATIVE, android.app.AlertDialog.BUTTON_NEUTRAL).forEach { id ->
        getButton(id)?.let { b ->
            val destructive = b.text.toString().startsWith("Видалити")
            b.setTextColor(when { destructive -> danger; id == android.app.AlertDialog.BUTTON_POSITIVE -> accent; else -> plain })
            if (destructive || id == android.app.AlertDialog.BUTTON_POSITIVE) b.typeface = Typeface.DEFAULT_BOLD
        }
    }
}

/**
 * A pill sharing a row by weight: once laid out, its text shrinks (down to 8 sp) until it fits the width it got, instead of
 * being cut — large system font, «display size», narrow phones. The platform autosize stopped short of fitting here.
 */
fun Button.fit(maxSp: Float): Button = apply {
    setPadding(dp(6), paddingTop, dp(6), paddingBottom)
    addOnLayoutChangeListener { v, l, _, r, _, ol, _, or_, _ ->
        if (r - l == or_ - ol) return@addOnLayoutChangeListener
        val b = v as Button
        val room = (r - l) - b.paddingLeft - b.paddingRight
        var sp = maxSp
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        while (sp > 8f && b.paint.measureText(b.text.toString()) > room) { sp -= 0.5f; b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp) }
    }
}

private fun View.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

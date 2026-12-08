package com.duckqueue.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Small helpers so the native screens are built in code (no layout files to maintain). */
object Ui {
    val BG: Int = Color.parseColor("#0F1015")
    val CARD: Int = Color.parseColor("#1B1D27")
    val FG: Int = Color.WHITE
    val MUTED: Int = Color.parseColor("#9AA0B4")
    val ACCENT: Int = Color.parseColor("#FFCC1A")

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun column(c: Context): LinearLayout {
        val col = LinearLayout(c)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(c, 24), dp(c, 24), dp(c, 24), dp(c, 24))
        return col
    }

    /** Wraps a column in a scroll view that centres it vertically (keyboard friendly). */
    fun screen(c: Context, col: LinearLayout): ScrollView {
        col.gravity = Gravity.CENTER
        val sv = ScrollView(c)
        sv.isFillViewport = true
        sv.setBackgroundColor(BG)
        sv.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return sv
    }

    fun title(c: Context, t: String): TextView {
        val v = TextView(c)
        v.text = t
        v.setTextColor(FG)
        v.textSize = 22f
        v.typeface = Typeface.DEFAULT_BOLD
        v.gravity = Gravity.CENTER
        v.setPadding(0, dp(c, 8), 0, dp(c, 8))
        return v
    }

    fun body(c: Context, t: String): TextView {
        val v = TextView(c)
        v.text = t
        v.setTextColor(MUTED)
        v.textSize = 15f
        v.gravity = Gravity.CENTER
        v.setPadding(0, dp(c, 4), 0, dp(c, 8))
        return v
    }

    fun button(c: Context, label: String, primary: Boolean, onClick: () -> Unit): Button {
        val b = Button(c)
        b.text = label
        b.isAllCaps = false
        b.textSize = 16f
        b.setTextColor(if (primary) Color.parseColor("#1A1500") else FG)
        val bg = GradientDrawable()
        bg.cornerRadius = dp(c, 14).toFloat()
        bg.setColor(if (primary) ACCENT else CARD)
        b.background = bg
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 52))
        lp.topMargin = dp(c, 12)
        b.layoutParams = lp
        b.setOnClickListener { onClick() }
        return b
    }

    fun spacer(c: Context, h: Int): View {
        val v = View(c)
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, h))
        return v
    }
}

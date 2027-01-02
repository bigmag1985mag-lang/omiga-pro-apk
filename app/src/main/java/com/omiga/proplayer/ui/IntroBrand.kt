package com.omiga.proplayer.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class IntroBrand(private val a: Activity) {
    private val box = LinearLayout(a)

    init {
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.alpha = 0f
        box.scaleX = 0.85f
        box.scaleY = 0.85f
        val h = a.resources.displayMetrics.heightPixels
        val img = ImageView(a)
        img.setImageResource(a.resources.getIdentifier("omiga_movies_3d_logo", "drawable", a.packageName))
        box.addView(img, LinearLayout.LayoutParams(h * 45 / 100, h * 45 / 100))
        val t = TextView(a)
        t.text = "OMIGA MOVIES"
        t.setTextColor(Color.parseColor("#FFC928"))
        t.textSize = 26f
        t.typeface = Typeface.DEFAULT_BOLD
        t.letterSpacing = 0.15f
        t.gravity = Gravity.CENTER
        box.addView(t, LinearLayout.LayoutParams(-2, -2))
        a.findViewById<ViewGroup>(android.R.id.content).addView(box, FrameLayout.LayoutParams(-1, -1))
    }

    fun schedule(delay: Long) {
        box.postDelayed({ box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(600).start() }, delay)
    }
}

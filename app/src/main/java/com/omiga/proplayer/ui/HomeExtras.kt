package com.omiga.proplayer.ui
import com.omiga.proplayer.R
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*

class HomeExtras(private val a: Activity) {
    private var halo: GradientDrawable? = null
    private var quran: View? = null
    private fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()
    private fun id(n: String) = a.resources.getIdentifier(n, "id", a.packageName)

    fun install() {
        val decor = a.window.decorView
        decor.postDelayed({ build() }, 300)
        decor.postDelayed({ quran?.visibility = View.GONE }, 1500)
    }

    private fun isQuran(v: View): Boolean {
        var t = ""
        if (v.id != View.NO_ID) try { t += a.resources.getResourceEntryName(v.id) } catch (e: Exception) {}
        t += " " + (v.contentDescription ?: "")
        if (v is TextView) t += " " + v.text
        return listOf("quran", "قرآن", "القران", "📖").any { t.contains(it, true) }
    }

    private fun search(v: View, skip: View): View? {
        if (v === skip) return null
        if (isQuran(v)) {
            var c: View = v
            while (!c.hasOnClickListeners() && c.parent is View) c = c.parent as View
            if (c.hasOnClickListeners()) return c
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) search(v.getChildAt(i), skip)?.let { return it }
        return null
    }

    private fun image(v: View): ImageView? {
        if (v is ImageView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) image(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun snap(v: View, px: Int): Bitmap? {
        if (v.width <= 0 || v.height <= 0) return null
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sc = minOf(px.toFloat() / v.width, px.toFloat() / v.height)
        c.translate((px - v.width * sc) / 2, (px - v.height * sc) / 2)
        c.scale(sc, sc)
        v.draw(c)
        return bmp
    }

    private fun box(content: View, pad: Int = 10, useRing: Boolean = true, click: () -> Unit): FrameLayout {
        val f = FrameLayout(a)
        val ring = a.resources.getIdentifier("bg_gtv_circle_ring", "drawable", a.packageName)
        if (ring != 0 && useRing) f.setBackgroundResource(ring)
        f.addView(content, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dp(pad), dp(pad), dp(pad), dp(pad)) })
        f.isFocusable = true
        f.isClickable = true
        f.setOnClickListener { click() }
        return f
    }

    private fun emoji(s: String) = TextView(a).apply { text = s; textSize = 22f; gravity = Gravity.CENTER }

    private fun build() {
        val first = a.findViewById<View>(id("hubNetflix")) ?: return
        val row = first.parent as ViewGroup
        val q = search(a.window.decorView, row)
        quran = q
        val items = mutableListOf<View>()
        if (q != null) {
            val d = image(q)?.drawable?.constantState?.newDrawable()
            val bm = snap(q, dp(96))
            items.add(box(if (bm != null) ImageView(a).apply { setImageBitmap(bm); scaleType = ImageView.ScaleType.FIT_CENTER } else if (d != null) ImageView(a).apply { setImageDrawable(d) } else emoji("📖"), if (q.background != null) 0 else 6, q.background == null) { q.performClick() })
            q.visibility = View.GONE
        } else Toast.makeText(a, "لم أجد أيقونة القرآن", Toast.LENGTH_LONG).show()
        items.add(box(ImageView(a).apply { setImageResource(a.resources.getIdentifier("omiga_radio_3d_logo", "drawable", a.packageName)) }, 2) { a.startActivity(Intent(a, RadioActivity::class.java)) })
        val yoda = ImageView(a)
        yoda.setImageResource(a.resources.getIdentifier("omiga_movies_3d_logo", "drawable", a.packageName))
        items.add(box(yoda, 2) { a.startActivity(Intent(a, YodaWebActivity::class.java)) })

        val size = minOf(dp(64), a.resources.displayMetrics.widthPixels / 11)
        var at = row.indexOfChild(first)
        for (v in items) row.addView(v, at++, LinearLayout.LayoutParams(size, size))
        val all = items + listOf("hubNetflix", "hubPrime", "hubDisney", "hubHbo", "hubShahid", "hubCrunchy")
            .mapNotNull { a.findViewById<View>(id(it)) }
        for (v in all) {
            val lp = v.layoutParams
            lp.width = size
            lp.height = size
            if (lp is LinearLayout.LayoutParams) { lp.weight = 0f; lp.setMargins(dp(5), 0, dp(5), 0) }
            v.layoutParams = lp
            v.isFocusable = true
            v.setOnTouchListener { view, e ->
                if (e.action == MotionEvent.ACTION_DOWN) glow(view, true)
                if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL)
                    view.postDelayed({ if (!view.isFocused) glow(view, false) }, 500)
                false
            }
        }
        var p: View? = row
        while (p is ViewGroup) { p.clipChildren = false; p.clipToPadding = false; p = p.parent as? View }
        row.viewTreeObserver.addOnGlobalFocusChangeListener { o, n ->
            if (o != null && o in all) glow(o, false)
            if (n != null && n in all) glow(n, true)
        }
    }

    private fun glow(v: View, on: Boolean) {
        v.animate().scaleX(if (on) 1.35f else 1f).scaleY(if (on) 1.35f else 1f).setDuration(150).start()
        val root = a.window.decorView as ViewGroup
        halo?.let { root.overlay.remove(it) }
        halo = null
        if (!on) return
        val pos = IntArray(2)
        v.getLocationInWindow(pos)
        val cx = pos[0] + (v.width * v.scaleX / 2).toInt()
        val cy = pos[1] + (v.height * v.scaleY / 2).toInt()
        val r = (v.width * 1.25f).toInt()
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.gradientType = GradientDrawable.RADIAL_GRADIENT
        g.gradientRadius = r.toFloat()
        g.colors = intArrayOf(Color.TRANSPARENT, Color.parseColor("#F2FFC928"), Color.TRANSPARENT)
        g.setBounds(cx - r, cy - r, cx + r, cy + r)
        root.overlay.add(g)
        halo = g
    }
}

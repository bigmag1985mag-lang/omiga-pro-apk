package com.omiga.proplayer.ui

import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.*
import android.widget.*
import com.omiga.proplayer.R

class HomeExtras(private val a: Activity) {
  private val icons = HashSet<View>()
  private val halo = Halo()
  private var current: View? = null
  private fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()

  fun install() {
    a.window.decorView.post {
      addIcons()
      a.window.decorView.post {
        collect(a.window.decorView)
        a.window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
          if (old != null && old in icons) unselect(old)
          if (new != null && new in icons) select(new)
        }
        a.currentFocus?.let { if (it in icons) select(it) }
      }
    }
  }

  private fun addIcons() {
    val last = a.findViewById<View>(R.id.hubCrunchy) ?: return
    val row = last.parent as? LinearLayout ?: return
    fun add(inner: View, label: String, open: () -> Unit) {
      val box = FrameLayout(a)
      box.setBackgroundResource(R.drawable.bg_gtv_circle_ring)
      box.setPadding(dp(4), dp(4), dp(4), dp(4))
      box.addView(inner, FrameLayout.LayoutParams(-1, -1))
      box.contentDescription = label
      box.isFocusable = true
      box.isClickable = true
      box.setOnClickListener { open() }
      val lp = LinearLayout.LayoutParams(last.layoutParams.width, last.layoutParams.height)
      lp.marginStart = dp(14)
      row.addView(box, lp)
    }
    val yoda = ImageView(a)
    yoda.setImageResource(R.drawable.ic_yoda_diamond_modern)
    add(yoda, "Yoda TV") { a.startActivity(Intent(a, YodaWebActivity::class.java)) }
    val radio = TextView(a)
    radio.text = "📻"
    radio.textSize = 28f
    radio.gravity = Gravity.CENTER
    add(radio, "Radio") { a.startActivity(Intent(a, RadioActivity::class.java)) }
  }

  private fun collect(v: View) {
    if (v.isClickable && v.isFocusable && v.width in 1..dp(200) && v.height <= dp(120)) {
      icons.add(v)
      v.stateListAnimator = null
    }
    if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i))
  }

  private fun select(v: View) {
    current = v
    v.animate().scaleX(1.3f).scaleY(1.3f).setDuration(150).withEndAction {
      if (current === v) {
        val root = a.window.decorView
        val p = IntArray(2)
        v.getLocationInWindow(p)
        val w = v.width * v.scaleX
        val h = v.height * v.scaleY
        halo.cx = p[0] + w / 2
        halo.cy = p[1] + h / 2
        halo.rx = w / 2 * 1.75f
        halo.ry = h / 2 * 1.75f
        halo.setBounds(0, 0, root.width, root.height)
        root.overlay.remove(halo)
        root.overlay.add(halo)
        halo.invalidateSelf()
      }
    }.start()
  }

  private fun unselect(v: View) {
    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
    if (current === v) {
      current = null
      a.window.decorView.overlay.remove(halo)
    }
  }

  fun onTouch(e: MotionEvent) {
    if (e.actionMasked == MotionEvent.ACTION_DOWN) {
      val r = Rect()
      icons.firstOrNull { it.isShown && it.getGlobalVisibleRect(r) && r.contains(e.rawX.toInt(), e.rawY.toInt()) }?.let { select(it) }
    } else if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
      current?.let { v -> v.postDelayed({ unselect(v) }, 250) }
    }
  }

  private class Halo : Drawable() {
    var cx = 0f; var cy = 0f; var rx = 1f; var ry = 1f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = RadialGradient(0f, 0f, 1f,
        intArrayOf(0x00FFD54F, 0x00FFD54F, 0xFFFFD54F.toInt(), 0x99FFB300.toInt(), 0x00FFB300),
        floatArrayOf(0f, 0.52f, 0.6f, 0.75f, 1f), Shader.TileMode.CLAMP)
    }
    override fun draw(c: Canvas) {
      c.save(); c.translate(cx, cy); c.scale(rx, ry); c.drawCircle(0f, 0f, 1f, paint); c.restore()
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
  }
}

package com.omiga.proplayer.ui
import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import com.omiga.proplayer.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
class OmigaScreensaverController(private val context: Context, private val root: View) {
    private val image = root.findViewById<ImageView>(R.id.ss_image)
    private val clock = root.findViewById<TextView>(R.id.ss_clock)
    private val date = root.findViewById<TextView>(R.id.ss_date)
    private val hijri = root.findViewById<TextView>(R.id.ss_hijri)
    private val dua = root.findViewById<TextView>(R.id.ss_dua)
    private val source = root.findViewById<TextView>(R.id.ss_source)
    private val progress = root.findViewById<ProgressBar>(R.id.ss_progress)
    private val handler = Handler(Looper.getMainLooper())
    private val duas = OmigaAr.duas
    private var index = 0
    private var elapsed = 0
    private val backgrounds = (1..8).map { context.resources.getIdentifier("ss_bg_" + it, "drawable", context.packageName) }.filter { it != 0 }
    private val tick = object : Runnable { override fun run() { elapsed++; if (elapsed >= 30) { elapsed = 0; index = (index + 1) % duas.size; show(true) } else progress.progress = elapsed; updateClock(); handler.postDelayed(this, 1000) } }
    fun start() { root.keepScreenOn = true; progress.max = 30; date.maxLines = 3; hijri.maxLines = 3; dua.typeface = Typeface.create("serif", Typeface.NORMAL); clock.letterSpacing = 0.06f; updateClock(); show(false); handler.postDelayed(tick, 1000) }
    fun stop() { handler.removeCallbacksAndMessages(null) }
    private fun show(animate: Boolean) {
        val apply = { val item = duas[index]; dua.text = item.first; source.text = item.second; progress.progress = elapsed; if (backgrounds.isNotEmpty()) image.setImageResource(backgrounds[index % backgrounds.size]) }
        if (!animate) { apply(); return }
        listOf(dua, source, image).forEach { it.animate().alpha(0f).setDuration(350).start() }
        handler.postDelayed({ apply(); listOf(dua, source, image).forEach { it.animate().alpha(1f).setDuration(500).start() } }, 350)
    }
    private fun updateClock() { val now = Date(); clock.text = SimpleDateFormat("HH:mm", Locale.US).format(now); date.text = SimpleDateFormat("EEEE d MMMM yyyy", Locale("ar")).format(now); val h = hijriDate(); hijri.text = if (h.isBlank()) OmigaAr.cityLine else h + "\n" + OmigaAr.cityLine }
    private fun hijriDate(): String { if (Build.VERSION.SDK_INT < 24 || OmigaAr.hijriMonths.size != 12) return ""; val cal = android.icu.util.IslamicCalendar(); return cal.get(android.icu.util.Calendar.DAY_OF_MONTH).toString() + " " + OmigaAr.hijriMonths[cal.get(android.icu.util.Calendar.MONTH)] + " " + cal.get(android.icu.util.Calendar.YEAR) + " " + OmigaAr.hijriSuffix }
}
class OmigaScreensaverActivity : Activity() {
    private var controller: OmigaScreensaverController? = null
    override fun onCreate(savedInstanceState: android.os.Bundle?) { super.onCreate(savedInstanceState); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN); setContentView(R.layout.activity_omiga_screensaver); controller = OmigaScreensaverController(this, window.decorView).also { it.start() } }
    override fun onDestroy() { controller?.stop(); super.onDestroy() }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean { if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) return super.onKeyDown(keyCode, event); finish(); return true }
}
class OmigaDreamService : DreamService() {
    private var controller: OmigaScreensaverController? = null
    override fun onAttachedToWindow() { super.onAttachedToWindow(); isInteractive = false; isFullscreen = true; isScreenBright = true; val view = android.view.LayoutInflater.from(this).inflate(R.layout.activity_omiga_screensaver, null) as android.view.View; setContentView(view); controller = OmigaScreensaverController(this, view).also { it.start() } }
    override fun onDetachedFromWindow() { controller?.stop(); super.onDetachedFromWindow() }
}

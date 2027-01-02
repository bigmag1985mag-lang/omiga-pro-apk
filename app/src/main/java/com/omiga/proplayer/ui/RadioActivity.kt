package com.omiga.proplayer.ui

import android.app.Activity
import android.content.Context
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.util.LruCache
import android.view.*
import android.widget.*
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException

class RadioActivity : Activity() {
    private class Country(val code: String, val name: String, val count: Int)
    private class Station(val name: String, val url: String, val icon: String)

    private val pool = Executors.newFixedThreadPool(4)
    private val cache = object : LruCache<String, Bitmap>(6 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val countries = mutableListOf<Country>()
    private val stations = mutableListOf<Station>()
    private lateinit var player: ExoPlayer
    private lateinit var status: TextView
    private lateinit var countryAdapter: BaseAdapter
    private lateinit var stationAdapter: BaseAdapter
    private var selected = "DZ"

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        player = ExoPlayer.Builder(this).setRenderersFactory(com.omiga.proplayer.ui.OmigaCodec.factory(this)).build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { status.text = "❌ هذه المحطة لا تعمل الآن" }
        })

        val root = FrameLayout(this)
        root.addView(Waves(this), FrameLayout.LayoutParams(-1, -1))
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER }
        header.addView(ImageView(this).apply { setImageResource(logo()) }, LinearLayout.LayoutParams(dp(46), dp(46)))
        header.addView(text("  OMIGA RADIO", 22f, "#FFC928"))
        page.addView(header)

        countryAdapter = adapter({ countries.size }) { i, row ->
            val c = countries[i]
            row.addView(text(flag(c.code), 24f, "#FFFFFF"))
            row.addView(text("  " + c.name, 16f, if (c.code == selected) "#FFC928" else "#FFFFFF"), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(text(c.count.toString(), 12f, "#8FA3C7"))
        }
        stationAdapter = adapter({ stations.size }) { i, row ->
            val st = stations[i]
            val img = ImageView(this)
            img.setImageResource(logo())
            row.addView(img, LinearLayout.LayoutParams(dp(44), dp(44)))
            load(st.icon, img)
            row.addView(text("   " + st.name, 16f, "#FFFFFF"), LinearLayout.LayoutParams(0, -2, 1f))
        }
        val lists = LinearLayout(this)
        val left = list(countryAdapter) { i -> open(countries[i].code) }
        val right = list(stationAdapter) { i -> play(stations[i]) }
        lists.addView(left, LinearLayout.LayoutParams(0, -1, 2f).apply { marginEnd = dp(10) })
        lists.addView(right, LinearLayout.LayoutParams(0, -1, 3f))
        page.addView(lists, LinearLayout.LayoutParams(-1, 0, 1f))
        status = text("اختر محطة", 15f, "#FFC928").apply { gravity = Gravity.CENTER }
        page.addView(status, LinearLayout.LayoutParams(-1, -2))
        root.addView(page)
        setContentView(root)
        left.requestFocus()
        loadCountries()
        open("DZ")
    }

    private fun logo() = resources.getIdentifier("omiga_radio_3d_logo", "drawable", packageName)

    private fun text(s: String, size: Float, color: String) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(Color.parseColor(color))
        maxLines = 1
    }

    private fun flag(code: String) = code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

    private fun panel(color: String) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(14).toFloat()
    }

    private fun list(ad: BaseAdapter, click: (Int) -> Unit) = ListView(this).apply {
        background = panel("#99081022")
        divider = ColorDrawable(Color.parseColor("#22FFFFFF"))
        dividerHeight = 1
        selector = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), panel("#66FFC928"))
            addState(intArrayOf(android.R.attr.state_focused), panel("#66FFC928"))
        }
        setDrawSelectorOnTop(true)
        adapter = ad
        setOnItemClickListener { _, _, i, _ -> click(i) }
    }

    private fun adapter(size: () -> Int, fill: (Int, LinearLayout) -> Unit) = object : BaseAdapter() {
        override fun getCount() = size()
        override fun getItem(i: Int): Any = i
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = (old as? LinearLayout) ?: LinearLayout(this@RadioActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            row.removeAllViews()
            fill(i, row)
            return row
        }
    }

    private fun api(path: String): JSONArray? {
        for (host in listOf("de1", "de2", "fi1", "nl1")) {
            try {
                val c = URL("https://" + host + ".api.radio-browser.info/json/" + path).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 15000
                c.setRequestProperty("User-Agent", "OmigaRadio/2.11")
                return JSONArray(c.inputStream.bufferedReader().use { it.readText() })
            } catch (e: Exception) {}
        }
        return null
    }

    private fun loadCountries() {
        pool.execute {
            val j = api("countrycodes") ?: return@execute
            val all = (0 until j.length()).map { j.getJSONObject(it) }.mapNotNull {
                val code = it.optString("name").uppercase()
                if (code.length != 2 || !code.all { ch -> ch in 'A'..'Z' }) null
                else Country(code, Locale("ar", code).getDisplayCountry(Locale("ar")), it.optInt("stationcount"))
            }.distinctBy { it.code }
            val first = listOf("DZ", "MA", "TN", "LY", "MR")
            val sorted = first.mapNotNull { f -> all.find { it.code == f } } +
                all.filter { it.code !in first }.sortedBy { it.name }
            runOnUiThread { countries.clear(); countries.addAll(sorted); countryAdapter.notifyDataSetChanged() }
        }
    }

    private fun open(code: String) {
        selected = code
        countryAdapter.notifyDataSetChanged()
        stations.clear()
        stationAdapter.notifyDataSetChanged()
        status.text = "⏳ جاري تحميل المحطات..."
        pool.execute {
            val j = api("stations/bycountrycodeexact/" + code + "?hidebroken=true&order=clickcount&reverse=true&limit=1000")
            val found = if (j == null) emptyList() else (0 until j.length()).map { j.getJSONObject(it) }.map {
                Station(it.optString("name").trim(), it.optString("url_resolved"), it.optString("favicon"))
            }.filter { it.url.isNotEmpty() }
            runOnUiThread {
                if (selected != code) return@runOnUiThread
                stations.clear()
                stations.addAll(found)
                stationAdapter.notifyDataSetChanged()
                status.text = if (j == null) "❌ تحقق من الإنترنت" else "عدد المحطات: " + found.size
            }
        }
    }

    private fun load(url: String, img: ImageView) {
        img.tag = url
        if (!url.startsWith("http")) return
        cache.get(url)?.let { img.setImageBitmap(it); return }
        pool.execute {
            try {
                val c = URL(url).openConnection()
                c.connectTimeout = 5000
                c.readTimeout = 5000
                val data = c.getInputStream().use { it.readBytes() }
                val o = BitmapFactory.Options()
                o.inJustDecodeBounds = true
                BitmapFactory.decodeByteArray(data, 0, data.size, o)
                o.inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / 128)
                o.inJustDecodeBounds = false
                val bmp = BitmapFactory.decodeByteArray(data, 0, data.size, o) ?: return@execute
                cache.put(url, bmp)
                runOnUiThread { if (img.tag == url) img.setImageBitmap(bmp) }
            } catch (e: Exception) {}
        }
    }

    private fun play(s: Station) {
        status.text = "▶ " + s.name
        player.setMediaItem(MediaItem.fromUri(s.url))
        player.prepare()
        player.play()
    }

    override fun onStop() {
        super.onStop()
        player.pause()
    }

    override fun onDestroy() {
        pool.shutdownNow()
        player.release()
        super.onDestroy()
    }

    private class Waves(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var t = 0f

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(0f, 0f, w, h, Color.parseColor("#1B0B3A"), Color.parseColor("#03121F"), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = 4f
            for (i in 0..5) {
                val r = ((i * 0.17f + t * 0.02f) % 1f) * w * 0.7f
                p.color = Color.argb((90 * (1 - r / (w * 0.7f))).toInt(), 0, 220, 255)
                canvas.drawCircle(w / 2, h / 2, r, p)
            }
            p.style = Paint.Style.FILL
            p.color = Color.argb(70, 255, 201, 40)
            val step = w / 48
            for (i in 0 until 48) {
                val v = (Math.sin((t * 0.6f + i * 0.7f).toDouble()) * Math.sin((t * 0.23f + i).toDouble())).toFloat()
                val bar = h * 0.03f + Math.abs(v) * h * 0.14f
                canvas.drawRect(i * step + 3, h - bar, (i + 1) * step - 3, h, p)
            }
            t += 0.25f
            postInvalidateDelayed(60)
        }
    }
}

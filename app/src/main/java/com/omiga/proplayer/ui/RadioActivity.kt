package com.omiga.proplayer.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class RadioActivity : Activity() {
  private var player: ExoPlayer? = null
  private val first = listOf("DZ", "MA", "TN", "LY", "MR")
  private val codes = ArrayList<String>()
  private val urls = ArrayList<String>()
  private val names = ArrayList<String>()
  private var wanted = ""
  private lateinit var status: TextView

  private fun country(c: String) = Locale("ar", c).getDisplayCountry(Locale("ar"))

  private fun list(data: List<String>) = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, data) {
    override fun getView(p: Int, v: View?, g: ViewGroup): View {
      val t = super.getView(p, v, g) as TextView
      t.setTextColor(Color.WHITE)
      t.textSize = 17f
      return t
    }
  }

  private fun fetch(path: String, done: (JSONArray?) -> Unit) {
    Thread {
      var result: JSONArray? = null
      for (server in listOf("de1", "de2", "fi1", "nl1")) {
        try {
          val c = URL("https://$server.api.radio-browser.info/json/$path").openConnection() as HttpURLConnection
          c.connectTimeout = 6000
          c.readTimeout = 15000
          c.setRequestProperty("User-Agent", "OmigaPro/2.08")
          result = JSONArray(c.inputStream.bufferedReader().readText())
          break
        } catch (_: Throwable) {}
      }
      runOnUiThread { if (!isFinishing) done(result) }
    }.start()
  }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    val root = LinearLayout(this)
    root.orientation = LinearLayout.VERTICAL
    root.setBackgroundColor(Color.parseColor("#0B1020"))
    root.layoutDirection = View.LAYOUT_DIRECTION_RTL
    status = TextView(this)
    status.text = "📻 إذاعات العالم"
    status.setTextColor(Color.parseColor("#FFD54F"))
    status.textSize = 20f
    status.setPadding(24, 16, 24, 16)
    root.addView(status)
    val row = LinearLayout(this)
    val countries = ListView(this)
    val stations = ListView(this)
    countries.selector = ColorDrawable(0x66FFD54F)
    stations.selector = ColorDrawable(0x66FFD54F)
    row.addView(countries, LinearLayout.LayoutParams(0, -1, 1f))
    row.addView(stations, LinearLayout.LayoutParams(0, -1, 2f))
    root.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
    setContentView(root)

    player = ExoPlayer.Builder(this).build().also {
      it.addListener(object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) { status.text = "⚠️ هذه الإذاعة لا تعمل حالياً" }
      })
    }

    fun showCountries() {
      countries.adapter = list(codes.map { country(it) })
    }
    fun load(code: String) {
      wanted = code
      status.text = "⏳ ${country(code)}"
      stations.adapter = list(emptyList())
      fetch("stations/bycountrycodeexact/$code?hidebroken=true&order=clickcount&reverse=true&limit=1000") { j ->
        if (wanted == code) {
          names.clear(); urls.clear()
          if (j != null) for (i in 0 until j.length()) {
            val o = j.getJSONObject(i)
            val u = o.optString("url_resolved")
            if (u.startsWith("http")) { names.add(o.optString("name").trim()); urls.add(u) }
          }
          stations.adapter = list(ArrayList(names))
          status.text = if (j == null) "⚠️ تعذر الاتصال" else "📻 ${country(code)} (${names.size})"
        }
      }
    }
    countries.setOnItemClickListener { _, _, i, _ -> load(codes[i]) }
    stations.setOnItemClickListener { _, _, i, _ ->
      status.text = "▶️ ${names[i]}"
      player?.apply { setMediaItem(MediaItem.fromUri(urls[i])); prepare(); play() }
    }

    codes.addAll(first)
    showCountries()
    load("DZ")
    fetch("countrycodes") { j ->
      if (j != null) {
        val others = ArrayList<String>()
        for (i in 0 until j.length()) {
          val c = j.getJSONObject(i).optString("name").uppercase(Locale.US)
          if (c.length == 2 && c !in first) others.add(c)
        }
        others.sortBy { country(it) }
        codes.addAll(others.distinct())
        showCountries()
      }
    }
  }

  override fun onDestroy() { player?.release(); player = null; super.onDestroy() }
}

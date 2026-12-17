package com.omiga.proplayer.ui

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.media.MediaMetadataRetriever
import android.provider.Settings
import android.util.Base64
import android.view.*
import android.widget.*
import androidx.core.view.*
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.request.target.Target
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.omiga.proplayer.R
import org.json.*
import java.security.MessageDigest
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.spec.*
import kotlin.math.abs

enum class ContentMode { LIVE, MOVIES, SERIES, FAVORITES, QURAN }
data class PlaylistConfig(val id: String, val name: String, val type: String, val serverUrl: String, val username: String = "", val password: String = "", val macAddress: String = "", val epgUrl: String = "", val pinHash: String = "")
data class CategoryGroup(val id: String, val name: String, val count: Int = 0)
data class StreamChannel(
  val id: String, val num: Int, val name: String, val logo: String, val groupName: String,
  val streamUrl: String, val epgNow: String = "Live Broadcast HD", val epgNext: String = "Following Program",
  val isStalkerCmd: Boolean = false, val isSeriesItem: Boolean = false, val surahNumber: Int = 0, val playlist: PlaylistConfig? = null
)
data class AyahPageItem(val text: String, val page: Int)
data class EpisodeUiItem(val season: String, val epNum: Int, val title: String, val thumb: String, val url: String)
data class SeriesDetailMeta(val title: String, val plot: String, val genre: String, val rating: String, val backdrop: String, val seasons: Map<String, List<EpisodeUiItem>>)

object PlayerSession {
  var allFetchedChannels: List<StreamChannel> = emptyList()
  var channelList: List<StreamChannel> = emptyList()
  var currentIndex: Int = 0
  var selectedMediaItem: StreamChannel? = null
  var sharedPlayer: androidx.media3.exoplayer.ExoPlayer? = null
  var playingUrl: String = ""
}

// نوافذ زجاجية موحدة مطابقة للقوائم الظاهرة + نافذة الخروج بأيقونتي (نعم / لا)
object NeoDialogs {
  private fun baseDialog(ctx: Context): Pair<Dialog, View> {
    val v = LayoutInflater.from(ctx).inflate(R.layout.dialog_neo_list, null)
    val d = Dialog(ctx)
    d.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val clipRad = 22f * ctx.resources.displayMetrics.density
    v.outlineProvider = object : ViewOutlineProvider() { override fun getOutline(vw: View, o: Outline) { o.setRoundRect(0, 0, vw.width, vw.height, clipRad) } }
    v.clipToOutline = true
    BlueWaveAnimator.attachToDialogView(v)
    d.setContentView(v)
    d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    return d to v
  }

  fun showExitConfirm(act: Activity) {
    val (d, v) = baseDialog(act)
    v.findViewById<TextView>(R.id.tvDlgTitle).text = "🚪 الخروج من OMIGA PRO"
    v.findViewById<TextView>(R.id.tvDlgMsg).apply { visibility = View.VISIBLE; text = "هل تريد الخروج من التطبيق الآن؟" }
    val btnYes = v.findViewById<Button>(R.id.btnDlgYes).apply { text = "✅ نعم" }
    val btnNo = v.findViewById<Button>(R.id.btnDlgNo).apply { text = "❌ لا" }
    btnYes.setOnClickListener { d.dismiss(); PlayerSession.sharedPlayer?.release(); PlayerSession.sharedPlayer = null; act.finishAffinity() }
    btnNo.setOnClickListener { d.dismiss() }
    d.show(); btnNo.requestFocus()
  }

  fun showInfo(ctx: Context, title: String, msg: String) {
    val (d, v) = baseDialog(ctx)
    v.findViewById<TextView>(R.id.tvDlgTitle).text = title
    v.findViewById<TextView>(R.id.tvDlgMsg).apply { visibility = View.VISIBLE; text = msg }
    v.findViewById<Button>(R.id.btnDlgNo).visibility = View.GONE
    v.findViewById<Button>(R.id.btnDlgYes).apply { text = "حسناً"; setOnClickListener { d.dismiss() }; requestFocus() }
    d.show()
  }

  fun showInput(ctx: Context, title: String, hint: String, prefill: String = "", isPassword: Boolean = false, onOk: (String) -> Unit) {
    val (d, v) = baseDialog(ctx)
    v.findViewById<TextView>(R.id.tvDlgTitle).text = title
    val et = v.findViewById<EditText>(R.id.etDlgInput).apply {
      visibility = View.VISIBLE; this.hint = hint; setText(prefill)
      if (isPassword) inputType = 18
    }
    v.findViewById<Button>(R.id.btnDlgYes).apply { text = "✅ تأكيد"; setOnClickListener { d.dismiss(); onOk(et.text.toString().trim()) } }
    v.findViewById<Button>(R.id.btnDlgNo).apply { text = "❌ إلغاء"; setOnClickListener { d.dismiss() } }
    d.show(); et.requestFocus()
  }

  fun showSecretInput(ctx: Context, title: String, hint: String, prefill: String = "", onOk: (String) -> Unit) {
    val (d, v) = baseDialog(ctx)
    v.findViewById<TextView>(R.id.tvDlgTitle).text = title
    val et = v.findViewById<EditText>(R.id.etDlgInput).apply {
      visibility = View.VISIBLE; this.hint = hint; setText(prefill)
      inputType = 129
    }
    v.findViewById<Button>(R.id.btnDlgYes).apply { text = "✅ تأكيد"; setOnClickListener { d.dismiss(); onOk(et.text.toString().trim()) } }
    v.findViewById<Button>(R.id.btnDlgNo).apply { text = "❌ إلغاء"; setOnClickListener { d.dismiss() } }
    d.show(); et.requestFocus()
  }

  fun showList(ctx: Context, title: String, items: Array<String>, extraBtn: String? = null, onExtra: (() -> Unit)? = null, onPick: (Int) -> Unit) {
    val (d, v) = baseDialog(ctx)
    v.findViewById<TextView>(R.id.tvDlgTitle).text = title
    val lv = v.findViewById<ListView>(R.id.lvDlgItems).apply {
      visibility = View.VISIBLE
      adapter = object : ArrayAdapter<String>(ctx, android.R.layout.simple_list_item_1, items) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
          val tv = (super.getView(position, convertView, parent) as TextView)
          tv.setTextColor(Color.WHITE); tv.textSize = 13.5f
          tv.setBackgroundResource(R.drawable.bg_list_row_8k)
          return tv
        }
      }
      setOnItemClickListener { _, _, pos, _ -> d.dismiss(); onPick(pos) }
    }
    val yes = v.findViewById<Button>(R.id.btnDlgYes)
    if (extraBtn != null) { yes.text = extraBtn; yes.setOnClickListener { d.dismiss(); onExtra?.invoke() } } else yes.visibility = View.GONE
    v.findViewById<Button>(R.id.btnDlgNo).apply { text = "✖ إغلاق"; setOnClickListener { d.dismiss() } }
    d.show(); lv.requestFocus()
  }
}

// مُحرّك القوام الأزرق المتموج 4K: يبدّل الخلفيات كل 30 ثانية بنعومة في جميع الواجهات الظاهرة والنوافذ المخفية (ما عدا الرئيسية)!
object BlueWaveAnimator {
  private val WAVES = intArrayOf(R.drawable.bg_app_royal, R.drawable.bg_app_royal, R.drawable.bg_app_royal, R.drawable.bg_app_royal)
  private var idx = 0

  fun currentWaveRes(): Int = WAVES[idx % WAVES.size]

  fun attachToActivity(act: Activity) {
    if (act is HomeActivity) return
    val content = act.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0) ?: return
    val h = android.os.Handler(android.os.Looper.getMainLooper())
    val task = object : Runnable {
      override fun run() {
        if (act.isFinishing || act.isDestroyed) return
        val prev = act.resources.getDrawable(WAVES[idx % WAVES.size], act.theme)
        idx++
        val next = act.resources.getDrawable(WAVES[idx % WAVES.size], act.theme)
        val td = android.graphics.drawable.TransitionDrawable(arrayOf(prev, next)).apply { isCrossFadeEnabled = true }
        content.background = td
        td.startTransition(1400)
        h.postDelayed(this, 30000L) // تبديل كل 30 ثانية بالضبط
      }
    }
    content.setBackgroundResource(WAVES[idx % WAVES.size])
    h.postDelayed(task, 30000L)
  }

  fun attachToDialogView(v: View) {
    val h = android.os.Handler(android.os.Looper.getMainLooper())
    val task = object : Runnable {
      override fun run() {
        if (!v.isAttachedToWindow) return
        val ctx = v.context
        val prev = ctx.resources.getDrawable(WAVES[idx % WAVES.size], ctx.theme)
        val next = ctx.resources.getDrawable(WAVES[(idx + 1) % WAVES.size], ctx.theme)
        val td = android.graphics.drawable.TransitionDrawable(arrayOf(prev, next)).apply { isCrossFadeEnabled = true }
        v.background = td
        td.startTransition(1200)
        h.postDelayed(this, 30000L)
      }
    }
    v.setBackgroundResource(currentWaveRes())
    v.postDelayed(task, 30000L)
  }
}
object ImmersiveHelper {
  fun applyLandscapeFullscreen(a: Activity) {
    a.window.setFormat(PixelFormat.RGBA_8888)
    a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    WindowCompat.setDecorFitsSystemWindows(a.window, false)
    val c = WindowInsetsControllerCompat(a.window, a.window.decorView)
    c.hide(WindowInsetsCompat.Type.systemBars())
    c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (a.window.decorView.getTag(R.id.tvDlgTitle) == null) {
      a.window.decorView.setTag(R.id.tvDlgTitle, true)
      try {
        a.overridePendingTransition(R.anim.cinematic_enter, R.anim.cinematic_exit)
      } catch (_: Exception) {}
      a.window.decorView.post { BlueWaveAnimator.attachToActivity(a) }
    }
  }
}

object QrHelper {
  fun makeQr(txt: String, sz: Int = 420): Bitmap {
    val m = QRCodeWriter().encode(txt, BarcodeFormat.QR_CODE, sz, sz)
    val b = Bitmap.createBitmap(sz, sz, Bitmap.Config.RGB_565)
    for (x in 0 until sz) for (y in 0 until sz) b.setPixel(x, y, if (m[x, y]) Color.BLACK else Color.WHITE)
    return b
  }
}

object QuranLibrary {
  // Verified current HLS endpoints; all entries are tried in order when the player reports an error.
  var MAKKAH_URLS = listOf(
    "https://cdn-globecast.akamaized.net/live/eds/saudi_quran/hls_roku/index.m3u8",
    "http://m.live.net.sa:1935/live/quran/gmswf.m3u8"
  )
  var MADINAH_URLS = listOf(
    "https://cdn-globecast.akamaized.net/live/eds/saudi_sunnah/hls_roku/index.m3u8"
  )

  val SURAH_START_PAGE = intArrayOf(
    1,2,50,77,106,128,151,177,187,208,221,235,249,255,262,267,282,293,305,312,322,332,342,350,359,367,377,385,396,404,411,415,418,428,434,440,446,453,458,467,
    477,483,489,496,499,502,507,511,515,518,520,523,526,528,531,534,537,542,545,549,551,553,554,556,558,560,562,564,566,568,570,572,574,575,577,578,580,582,583,585,
    586,587,587,589,590,591,591,592,593,594,595,595,596,596,597,597,598,598,599,599,600,600,601,601,601,602,602,602,603,603,603,604,604,604
  )

  val SURAH_NAMES = arrayOf(
    "الفاتحة","البقرة","آل عمران","النساء","المائدة","الأنعام","الأعراف","الأنفال","التوبة","يونس","هود","يوسف","الرعد","إبراهيم","الحجر","النحل","الإسراء","الكهف","مريم","طه",
    "الأنبياء","الحج","المؤمنون","النور","الفرقان","الشعراء","النمل","القصص","العنكبوت","الروم","لقمان","السجدة","الأحزاب","سبأ","فاطر","يس","الصافات","ص","الزمر","غافر",
    "فصلت","الشورى","الزخرف","الدخان","الجاثية","الأحقاف","محمد","الفتح","الحجرات","ق","الذاريات","الطور","النجم","القمر","الرحمن","الواقعة","الحديد","المجادلة","الحشر","الممتحنة",
    "الصف","الجمعة","المنافقون","التغابن","الطلاق","التحريم","الملك","القلم","الحاقة","المعارج","نوح","الجن","المزمل","المدثر","القيامة","الإنسان","المرسلات","النبأ","النازعات","عبس",
    "التكوير","الانفطار","المطففين","الانشقاق","البروج","الطارق","الأعلى","الغاشية","الفجر","البلد","الشمس","الليل","الضحى","الشرح","التين","العلق","القدر","البينة","الزلزلة","العاديات",
    "القارعة","التكاثر","العصر","الهمزة","الفيل","قريش","الماعون","الكوثر","الكافرون","النصر","المسد","الإخلاص","الفلق","الناس"
  )

  val RECITERS = listOf(
    "الشيخ عبد الباسط عبد الصمد" to "https://server7.mp3quran.net/basit",
    "الشيخ مشاري راشد العفاسي" to "https://server8.mp3quran.net/afs",
    "الشيخ عبد الرحمن السديس" to "https://server11.mp3quran.net/sds",
    "الشيخ ماهر المعيقلي" to "https://server12.mp3quran.net/maher",
    "الشيخ ياسر الدوسري" to "https://server11.mp3quran.net/yasser",
    "الشيخ سعد الغامدي" to "https://server7.mp3quran.net/s_gmd",
    "الشيخ محمود خليل الحصري" to "https://server13.mp3quran.net/husr",
    "الشيخ محمد صديق المنشاوي" to "https://server10.mp3quran.net/minsh"
  )

  fun getMushafPageImageUrl(page: Int): String {
    val p = page.coerceIn(1, 604)
    return String.format("https://android.quran.com/data/width_1024/page%03d.png", p)
  }

  fun buildAllQuranStreams(): List<StreamChannel> {
    val out = mutableListOf<StreamChannel>()
    out.add(StreamChannel("q_makkah", 1, "🕋 قناة القرآن الكريم - مكة المكرمة مباشر HD", "", "🕋 البث المرئي المباشر", MAKKAH_URLS.first(), "بث حي مباشر من المسجد الحرام 24/7", "تلاوات الحرم المكي"))
    out.add(StreamChannel("q_madinah", 2, "🕌 قناة السنة النبوية - المدينة المنورة مباشر HD", "", "🕋 البث المرئي المباشر", MADINAH_URLS.first(), "بث حي مباشر من المسجد النبوي 24/7", "المسجد النبوي الشريف"))
    RECITERS.forEach { (reciterName, serverBase) ->
      for (s in 1..114) {
        val code = String.format("%03d", s)
        val sName = SURAH_NAMES[s - 1]
        val startPg = SURAH_START_PAGE[s - 1]
        out.add(StreamChannel(
          id = "q_${serverBase.hashCode()}_$s", num = s,
          name = "سورة $sName (صفحة $startPg)", logo = getMushafPageImageUrl(startPg), groupName = reciterName,
          streamUrl = "$serverBase/$code.mp3",
          epgNow = "$reciterName • فيديو المصحف الشريف صفحة $startPg",
          epgNext = "سورة $sName",
          surahNumber = s
        ))
      }
    }
    return out
  }
}

object SecurityVault {
  private const val PREF = "omiga_v4_vault"
  private const val KEY = "OMIGA_PRO_2025_GOLD_SECRET_KEY32"
  private const val IV = "OMIGA_PRO_IV_16B"

  fun sp(ctx: Context) = ctx.getSharedPreferences(PREF, 0)
  private fun rawHex(ctx: Context) = sha256(Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "omiga2025tv").uppercase()
  fun getVirtualMac(ctx: Context) = rawHex(ctx).let { "00:1A:79:${it.substring(0, 2)}:${it.substring(2, 4)}:${it.substring(4, 6)}" }
  fun getDeviceKey(ctx: Context) = (abs(rawHex(ctx).substring(0, 8).hashCode()) % 900000 + 100000).toString()
  fun getDeviceId(ctx: Context) = "${getVirtualMac(ctx)} | Key: ${getDeviceKey(ctx)}"
  fun sha256Bytes(s: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
  fun sha256(s: String): String = sha256Bytes(s).joinToString("") { "%02x".format(it) }
  fun getGlobalCloudTopic(ctx: Context) = "omiga_v4_" + sha256("OMIGA_TOPIC:${getVirtualMac(ctx).replace(":", "").lowercase()}:${getDeviceKey(ctx)}").substring(0, 24)

  fun encryptCloudRelayMsg(ctx: Context, payload: JSONObject): String {
    val kb = sha256Bytes("OMIGA_ENC:${getVirtualMac(ctx).replace(":", "").lowercase()}:${getDeviceKey(ctx)}")
    val raw = payload.toString().toByteArray(Charsets.UTF_8)
    val out = ByteArray(raw.size) { i -> (raw[i].toInt() xor kb[i % 32].toInt()).toByte() }
    return Base64.encodeToString(out, Base64.NO_WRAP)
  }

  fun decryptCloudRelayMsg(ctx: Context, b64: String): JSONObject? = try {
    val kb = sha256Bytes("OMIGA_ENC:${getVirtualMac(ctx).replace(":", "").lowercase()}:${getDeviceKey(ctx)}")
    val raw = Base64.decode(b64.trim(), Base64.DEFAULT)
    val out = ByteArray(raw.size) { i -> (raw[i].toInt() xor kb[i % 32].toInt()).toByte() }
    JSONObject(String(out, Charsets.UTF_8))
  } catch (_: Exception) { null }

  fun encryptText(plain: String): String {
    val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
    c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(KEY.toByteArray(), "AES"), IvParameterSpec(IV.toByteArray()))
    return Base64.encodeToString(c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
  }
  fun decryptServerPayload(b64: String): String = try {
    val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
    c.init(Cipher.DECRYPT_MODE, SecretKeySpec(KEY.toByteArray(), "AES"), IvParameterSpec(IV.toByteArray()))
    String(c.doFinal(Base64.decode(b64, Base64.DEFAULT)), Charsets.UTF_8)
  } catch (_: Exception) { "" }

  fun getPinHash(ctx: Context) = sp(ctx).getString("pin_hash", "") ?: ""
  fun setPinHash(ctx: Context, h: String) = sp(ctx).edit().putString("pin_hash", h).apply()
  fun verifyPin(ctx: Context, pin: String) = getPinHash(ctx).let { it.isEmpty() || it == sha256(pin) }
  fun getActiveIndex(ctx: Context) = sp(ctx).getInt("active_idx", 0)
  fun setActiveIndex(ctx: Context, i: Int) = sp(ctx).edit().putInt("active_idx", i).apply()
  fun getLastRelayId(ctx: Context) = sp(ctx).getString("last_relay_id", "") ?: ""
  fun setLastRelayId(ctx: Context, id: String) = sp(ctx).edit().putString("last_relay_id", id).apply()
  fun getStreamFormatMode(ctx: Context) = sp(ctx).getInt("stream_fmt", 0)
  fun setStreamFormatMode(ctx: Context, m: Int) = sp(ctx).edit().putInt("stream_fmt", m).apply()
  fun getUserAgent(ctx: Context) = sp(ctx).getString("ua", "VLC/3.0.20 LibVLC/3.0.20") ?: "VLC/3.0.20 LibVLC/3.0.20"
  fun setUserAgent(ctx: Context, v: String) = sp(ctx).edit().putString("ua", v).apply()
  fun getBufferMode(ctx: Context) = sp(ctx).getInt("buf_mode", 0)
  fun setBufferMode(ctx: Context, v: Int) = sp(ctx).edit().putInt("buf_mode", v).apply()
  fun showChNums(ctx: Context) = sp(ctx).getBoolean("show_num", true)
  fun setShowChNums(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("show_num", v).apply()
  fun use24h(ctx: Context) = sp(ctx).getBoolean("use_24h", true)
  fun setUse24h(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("use_24h", v).apply()
  fun autoStartLast(ctx: Context) = sp(ctx).getBoolean("auto_last", false)
  fun setAutoStartLast(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("auto_last", v).apply()
  fun getPosterSpan(ctx: Context) = sp(ctx).getInt("poster_cols", 4)
  fun setPosterSpan(ctx: Context, v: Int) = sp(ctx).edit().putInt("poster_cols", v).apply()

  fun savePlaylists(ctx: Context, list: List<PlaylistConfig>) {
    val arr = JSONArray()
    list.forEach { p -> arr.put(JSONObject().apply {
      put("id", p.id); put("name", p.name); put("type", p.type); put("server_url", p.serverUrl)
      put("username", p.username); put("password", p.password); put("mac_address", p.macAddress); put("epg_url", p.epgUrl); put("pin_hash", p.pinHash)
    }) }
    sp(ctx).edit().putString("vault_pl", encryptText(arr.toString())).apply()
  }

  fun getPlaylists(ctx: Context): List<PlaylistConfig> {
    val json = decryptServerPayload(sp(ctx).getString("vault_pl", "") ?: "")
    if (json.isEmpty()) return emptyList()
    return try {
      val arr = JSONArray(json)
      (0 until arr.length()).map { i -> val o = arr.getJSONObject(i)
        PlaylistConfig(o.optString("id"), o.optString("name", "OMIGA VIP"), o.optString("type", "xtream"),
          o.optString("server_url"), o.optString("username"), o.optString("password"), o.optString("mac_address"), o.optString("epg_url"), o.optString("pin_hash"))
      }
    } catch (_: Exception) { emptyList() }
  }

  fun toggleFavorite(ctx: Context, key: String): Boolean {
    val s = sp(ctx).getStringSet("fav_set", emptySet())?.toMutableSet() ?: mutableSetOf()
    val add = if (s.contains(key)) { s.remove(key); false } else { s.add(key); true }
    sp(ctx).edit().putStringSet("fav_set", s).apply(); return add
  }
  
  fun saveVodHistory(ctx: Context, ch: StreamChannel) {
    val sp = sp(ctx)
    val arr = try { JSONArray(sp.getString("vod_hist_v11", "[]")) } catch (_: Exception) { JSONArray() }
    val next = JSONArray()
    next.put(JSONObject().apply {
      put("id", ch.id); put("name", ch.name); put("logo", ch.logo)
      put("group", ch.groupName); put("url", ch.streamUrl); put("is_ser", ch.isSeriesItem)
    })
    for (i in 0 until arr.length()) {
      val o = arr.getJSONObject(i)
      if (o.optString("name") != ch.name && next.length() < 18) next.put(o)
    }
    sp.edit().putString("vod_hist_v11", next.toString()).apply()
  }

  fun getVodHistory(ctx: Context): List<StreamChannel> {
    val pls = getPlaylists(ctx)
    val activePl = if (pls.isNotEmpty()) pls[getActiveIndex(ctx).coerceIn(0, pls.lastIndex)] else null
    return try {
      val arr = JSONArray(sp(ctx).getString("vod_hist_v11", "[]"))
      (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        StreamChannel(o.optString("id"), i + 1, o.optString("name"), o.optString("logo"), o.optString("group"), o.optString("url"), "متابعة المشاهدة", "", isSeriesItem = o.optBoolean("is_ser"), playlist = activePl)
      }
    } catch (_: Exception) { emptyList() }
  }
  fun getFavorites(ctx: Context): Set<String> = sp(ctx).getStringSet("fav_set", emptySet()) ?: emptySet()
}

class GroupAdapter(private var items: List<CategoryGroup>, private val onSelect: (CategoryGroup) -> Unit) : RecyclerView.Adapter<GroupAdapter.VH>() {
  private var sel = 0
  fun submit(n: List<CategoryGroup>) { items = n; sel = 0; notifyDataSetChanged() }
  fun progress14(n:List<CategoryGroup>,choice:String?){
    val old14=items
    val prior14=sel
    val match14=if(choice==null)0 else n.indexOfFirst{it.name==choice}.coerceAtLeast(0)
    val extend14=n.size>=old14.size && old14.indices.all{old14[it].name==n[it].name}
    items=n;sel=match14
    if(!extend14){notifyDataSetChanged();return}
    if(n.size>old14.size)notifyItemRangeInserted(old14.size,n.size-old14.size)
    for(i in old14.indices)if(old14[i]!=n[i] || (prior14!=sel && (i==sel || i==prior14)))notifyItemChanged(i)
  }
  inner class VH(v: View) : RecyclerView.ViewHolder(v) { val n: TextView = v.findViewById(R.id.tvGroupName); val c: TextView = v.findViewById(R.id.tvGroupCount) }
  override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(LayoutInflater.from(p.context).inflate(R.layout.item_group, p, false))
  override fun getItemCount() = items.size
  override fun onBindViewHolder(h: VH, pos: Int) {
    val it = items[pos]; h.n.text = it.name; h.c.text = it.count.toString(); h.itemView.isSelected = (pos == sel)
    h.n.setTextColor(if (pos == sel) Color.parseColor("#FFE885") else Color.WHITE)
    h.itemView.setOnFocusChangeListener { _, hasFocus ->
      h.n.setTextColor(if (hasFocus || h.bindingAdapterPosition == sel) Color.parseColor("#FFE885") else Color.WHITE)
    }
    h.itemView.setOnClickListener { val p = h.bindingAdapterPosition; if (p != -1) { val old = sel; sel = p; notifyItemChanged(old); notifyItemChanged(sel); onSelect(items[p]) } }
  }
}

class ChannelEpgAdapter(private var items: List<StreamChannel>, private val onClick: (StreamChannel, Int) -> Unit, private val onLong: (StreamChannel) -> Unit) : RecyclerView.Adapter<ChannelEpgAdapter.VH>() {
  private var activePos = -1
  fun submit(n: List<StreamChannel>, selectedIdx: Int = -1) { items = n; activePos = selectedIdx; notifyDataSetChanged() }
  fun progress14(n:List<StreamChannel>, idx14:Int){
    val old14=items
    val oldN14=old14.size
    val prefix14=n.size>=oldN14 && old14.indices.all{old14[it]===n[it]}
    items=n
    val before14=activePos;activePos=idx14
    if(!prefix14){notifyDataSetChanged();return}
    if(n.size>oldN14)notifyItemRangeInserted(oldN14,n.size-oldN14)
    if(before14!=idx14){if(before14 in 0 until oldN14)notifyItemChanged(before14);if(idx14 in 0 until oldN14)notifyItemChanged(idx14)}
  }
  inner class VH(v: View) : RecyclerView.ViewHolder(v) { val num: TextView = v.findViewById(R.id.tvChNum); val logo: ImageView = v.findViewById(R.id.ivChLogo); val name: TextView = v.findViewById(R.id.tvChName) }
  override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(LayoutInflater.from(p.context).inflate(R.layout.item_channel_epg, p, false))
  override fun getItemCount() = items.size
  override fun onBindViewHolder(h: VH, pos: Int) {
    val c = items[pos]; val ctx = h.itemView.context
    h.itemView.setBackgroundResource(R.drawable.bg_glass_channel); h.itemView.isSelected = (pos == activePos)
    h.num.visibility = if (SecurityVault.showChNums(ctx)) View.VISIBLE else View.GONE
    h.num.text = c.num.toString(); h.name.text = c.name
    h.name.setTextColor(if (pos == activePos) Color.parseColor("#FFE885") else Color.WHITE)
    h.num.setTextColor(if (pos == activePos) Color.parseColor("#FFE885") else Color.parseColor("#B0B8C8"))
    val isQ = c.surahNumber > 0 || c.id.startsWith("q_")
    if (!isQ && c.logo.isNotEmpty()) Glide.with(ctx).load(c.logo).override(80, 60).dontAnimate().placeholder(R.drawable.custom_logo).into(h.logo)
    else h.logo.setImageResource(if (isQ) R.drawable.quran_custom_logo else R.drawable.custom_logo)
    h.itemView.setOnFocusChangeListener { _, hasFocus ->
      val isCur = (h.bindingAdapterPosition == activePos)
      h.name.setTextColor(if (hasFocus || isCur) Color.parseColor("#FFE885") else Color.WHITE)
      h.num.setTextColor(if (hasFocus || isCur) Color.parseColor("#FFE885") else Color.parseColor("#B0B8C8"))
    }
    h.itemView.setOnClickListener {
      val p = h.bindingAdapterPosition
      if (p != -1) { val old = activePos; activePos = p; if (old != -1) notifyItemChanged(old); notifyItemChanged(activePos); onClick(items[p], p) }
    }
    h.itemView.setOnLongClickListener { val p = h.bindingAdapterPosition; if (p != -1) onLong(items[p]); true }
  }
}

class PosterGridAdapter(private var items: List<StreamChannel>, private val onClick: (StreamChannel, Int) -> Unit, private val onLong: (StreamChannel) -> Unit) : RecyclerView.Adapter<PosterGridAdapter.VH>() {
  fun submit(n: List<StreamChannel>) { items = n; notifyDataSetChanged() }
  fun progress14(n:List<StreamChannel>, idx14:Int){
    val old14=items
    val oldN14=old14.size
    val prefix14=n.size>=oldN14 && old14.indices.all{old14[it]===n[it]}
    items=n
    if(!prefix14){notifyDataSetChanged();return}
    if(n.size>oldN14)notifyItemRangeInserted(oldN14,n.size-oldN14)
  }
  inner class VH(v: View) : RecyclerView.ViewHolder(v) { val img: ImageView = v.findViewById(R.id.ivPosterImg); val t: TextView = v.findViewById(R.id.tvPosterTitle); val s: TextView = v.findViewById(R.id.tvPosterSub) }
  override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(LayoutInflater.from(p.context).inflate(R.layout.item_poster, p, false))
  override fun getItemCount() = items.size
  override fun onBindViewHolder(h: VH, pos: Int) {
    val c = items[pos]; h.t.text = c.name; h.s.text = c.groupName
    if (c.logo.isNotEmpty()) Glide.with(h.img.context).load(c.logo).format(DecodeFormat.PREFER_ARGB_8888).override(420, 620).transform(RoundedCorners(24)).placeholder(R.drawable.custom_logo).into(h.img) else h.img.setImageResource(R.drawable.custom_logo)
    h.itemView.setOnClickListener { val p = h.bindingAdapterPosition; if (p != -1) onClick(items[p], p) }
    h.itemView.setOnLongClickListener { val p = h.bindingAdapterPosition; if (p != -1) onLong(items[p]); true }
  }
}

class SeasonTabAdapter(private val seasons: List<String>, private val onPick: (String) -> Unit) : RecyclerView.Adapter<SeasonTabAdapter.VH>() {
  private var sel = 0
  inner class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)
  override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(LayoutInflater.from(p.context).inflate(R.layout.item_season_tab, p, false) as TextView)
  override fun getItemCount() = seasons.size
  override fun onBindViewHolder(h: VH, pos: Int) {
    val s = seasons[pos]; h.tv.text = if (pos == 0) "SEASON $s" else "S$s"
    h.tv.setTextColor(if (pos == sel) Color.parseColor("#FFE885") else Color.WHITE)
    h.tv.isSelected = (pos == sel)
    h.tv.setOnClickListener { val p = h.bindingAdapterPosition; if (p != -1) { val o = sel; sel = p; notifyItemChanged(o); notifyItemChanged(sel); onPick(seasons[p]) } }
  }
}

// استخراج صورة حقيقية مختلفة من داخل فيديو كل حلقة إذا لم يوفر السيرفر صورة مستقلة لها!
class EpisodeCardAdapter(private var eps: List<EpisodeUiItem>, private val seriesPoster: String, private val backdrops: List<String>, private val onPlay: (Int) -> Unit) : RecyclerView.Adapter<EpisodeCardAdapter.VH>() {
  private val frameCache = HashMap<String, Bitmap>()
  private val framePool = Executors.newFixedThreadPool(2)

  fun submit(n: List<EpisodeUiItem>) { eps = n; notifyDataSetChanged() }
  inner class VH(v: View) : RecyclerView.ViewHolder(v) { val img: ImageView = v.findViewById(R.id.ivEpThumb); val num: TextView = v.findViewById(R.id.tvEpNum); val t: TextView = v.findViewById(R.id.tvEpTitle) }
  override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(LayoutInflater.from(p.context).inflate(R.layout.item_episode_card, p, false))
  override fun getItemCount() = eps.size

  override fun onBindViewHolder(h: VH, pos: Int) {
    val e = eps[pos]; h.num.text = String.format("%02d", e.epNum); h.t.text = e.title
    h.img.tag = e.url
    val hasDistinctThumb = e.thumb.isNotEmpty() && e.thumb != seriesPoster
    if (hasDistinctThumb) {
      Glide.with(h.img.context).load(e.thumb).transform(RoundedCorners(14)).placeholder(R.drawable.custom_logo).into(h.img)
    } else if (frameCache.containsKey(e.url)) {
      h.img.setImageBitmap(frameCache[e.url])
    } else {
      val altBg = if (backdrops.isNotEmpty()) backdrops[pos % backdrops.size] else seriesPoster
      if (altBg.isNotEmpty()) Glide.with(h.img.context).load(altBg).transform(RoundedCorners(14)).into(h.img) else h.img.setImageResource(R.drawable.custom_logo)
      // استخراج كادر حقيقي من داخل ملف فيديو الحلقة عند الدقيقة (3 + رقم الحلقة) ليكون لكل حلقة صورتها الحقيقية الخاصة!
      framePool.execute {
        val mmr = MediaMetadataRetriever()
        try {
          mmr.setDataSource(e.url, mapOf("User-Agent" to "VLC/3.0.20"))
          val timeUs = (180L + (e.epNum % 7) * 45L) * 1_000_000L
          val bmp = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
          if (bmp != null) {
            val scaled = Bitmap.createScaledBitmap(bmp, 320, 180, true)
            frameCache[e.url] = scaled
            h.img.post { if (h.img.tag == e.url) h.img.setImageBitmap(scaled) }
          }
        } catch (_: Exception) {} finally { try { mmr.release() } catch (_: Exception) {} }
      }
    }
    h.itemView.setOnClickListener { val p = h.bindingAdapterPosition; if (p != -1) onPlay(p) }
  }
}

class GtvHistoryAdapter(private var items: List<StreamChannel>, private val onPick: (StreamChannel) -> Unit) : RecyclerView.Adapter<GtvHistoryAdapter.VH>() {
  private val snapCache = HashMap<String, Bitmap>()
  private val snapPool = Executors.newFixedThreadPool(2)
  fun submit(n: List<StreamChannel>) { items = n; notifyDataSetChanged() }
  inner class VH(v: View) : RecyclerView.ViewHolder(v) {
    val clipBox: View = v.findViewById(R.id.histInnerClip)
    val img: ImageView = v.findViewById(R.id.ivHistPoster)
    val t: TextView = v.findViewById(R.id.tvHistTitle)
    init {
      val rad = 15.5f * v.resources.displayMetrics.density
      clipBox.outlineProvider = object : ViewOutlineProvider() { override fun getOutline(vw: View, o: Outline) { o.setRoundRect(0, 0, vw.width, vw.height, rad) } }
      clipBox.clipToOutline = true
    }
  }
  override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(LayoutInflater.from(p.context).inflate(R.layout.item_gtv_history, p, false))
  override fun getItemCount() = items.size
  override fun onBindViewHolder(h: VH, pos: Int) {
    val c = items[pos]; h.t.text = c.name; h.img.tag = c.streamUrl
    if (c.logo.isNotEmpty() && c.logo.startsWith("http")) Glide.with(h.img.context).load(c.logo).format(DecodeFormat.PREFER_ARGB_8888).override(520, 300).centerCrop().into(h.img)
    else if (snapCache.containsKey(c.streamUrl)) h.img.setImageBitmap(snapCache[c.streamUrl])
    else {
      h.img.setImageResource(R.drawable.custom_wallpaper)
      snapPool.execute {
        val mmr = MediaMetadataRetriever()
        try { mmr.setDataSource(c.streamUrl, mapOf("User-Agent" to "VLC/3.0.20")); val b = mmr.getFrameAtTime(120_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC); if (b != null) { val s = Bitmap.createScaledBitmap(b, 480, 270, true); snapCache[c.streamUrl] = s; h.img.post { if (h.img.tag == c.streamUrl) h.img.setImageBitmap(s) } } } catch (_: Exception) {} finally { try { mmr.release() } catch (_: Exception) {} }
      }
    }
    h.itemView.setOnClickListener { val p = h.bindingAdapterPosition; if (p != -1) onPick(items[p]) }
  }
}

// فلتر الحماية العائلية التلقائي: يحذف أي قناة أو فيلم أو مسلسل أو باقة إباحية تلقائياً في Xtream و Stalker و M3U!
object FamilyShield {
  private val ADULT_REGEX = Regex(
    """(?i)(\bxxx\b|\b18\+\b|\+18|\badult\b|\badults\b|\bporn\b|\bporno\b|\berotic\b|\berotica\b|\bsex\b|\bsexy\b|\bnsfw\b|\bhentai\b|\bbrazzers\b|\bxvideos\b|\bxnxx\b|\bplayboy\b|\bpenthouse\b|\bhustler\b|\bdorcel\b|\bvivid\b|\bbabes\b|\bmilf\b|\bhardcore\b|\bonlyfans\b|\bstrip\b|\bcamgirl\b|اباحي|إباحي|اباحية|إباحية|للكبار فقط|سكس|جنس|عائلي ممنوع)""",
    RegexOption.IGNORE_CASE
  )
  fun isAdultContent(name: String, group: String = ""): Boolean {
    return ADULT_REGEX.containsMatchIn(name) || ADULT_REGEX.containsMatchIn(group)
  }
  fun filterCleanStreams(list: List<StreamChannel>): List<StreamChannel> {
    if (list.isEmpty()) return list
    val byGroup03 = HashMap<String, Boolean>()
    val check03 = ADULT_REGEX.toPattern().matcher("")
    val result03 = ArrayList<StreamChannel>(list.size)
    for (item03 in list) {
      val blocked03 = byGroup03.getOrPut(item03.groupName) {
        check03.reset(item03.groupName).find()
      }
      if (!blocked03 && !check03.reset(item03.name).find()) result03.add(item03)
    }
    return result03
  }
}

// مُلوّن مصحف التجويد الشريف (المدود بالأحمر القاني، الغنة والإخفاء بالأخضر الزمردي، القلقلة بالأزرق الصافي، لفظ الجلالة بالذهبي)
object TajweedFormatter {
  fun colorizeAyah(text: String): android.text.SpannableString {
    val sp = android.text.SpannableString(text)
    val qalqalah = setOf('ق', 'ط', 'ب', 'ج', 'د')
    val sukunMarks = setOf('\u0652', '\u06E1')
    val maddMarks = setOf('\u0653', '\u0670')
    val shadda = '\u0651'
    val tanween = setOf('\u064B', '\u064C', '\u064D')

    // تلوين لفظ الجلالة (اللَّه) باللون الذهبي الإسلامي الفاخر
    Regex("""اللَّه[َُِ]?|لِلَّهِ""").findAll(text).forEach { m ->
      sp.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#B45309")), m.range.first, (m.range.last + 1).coerceAtMost(text.length), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    var i = 0
    while (i < text.length) {
      val ch = text[i]
      val next1 = text.getOrNull(i + 1)
      val next2 = text.getOrNull(i + 2)

      // 1. المد اللازم والمنفصل والألف الخنجرية (أحمر قاني)
      if (ch in maddMarks) {
        val s = (i - 1).coerceAtLeast(0)
        sp.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#C81E1E")), s, (i + 1).coerceAtMost(text.length), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
      }
      // 2. الغنة في النون والميم المشددتين والتنوين (أخضر زمردي)
      if ((ch == 'ن' || ch == 'م') && (next1 == shadda || next2 == shadda || next1 in sukunMarks)) {
        val end = (i + 3).coerceAtMost(text.length)
        sp.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#047857")), i, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
      } else if (ch in tanween) {
        val s = (i - 1).coerceAtLeast(0)
        sp.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#047857")), s, (i + 1).coerceAtMost(text.length), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
      }
      // 3. حروف القلقلة الساكنة قطب جد (أزرق ملكي واضح)
      if (ch in qalqalah && (next1 in sukunMarks || i == text.lastIndex)) {
        val end = (i + 2).coerceAtMost(text.length)
        sp.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#1D4ED8")), i, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
      }
      i++
    }
    // تلوين رقم الآية ﴿1﴾ باللون الزمردي المذهب
    Regex("""﴿\d+﴾""").findAll(text).forEach { m ->
      sp.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#065F46")), m.range.first, m.range.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    return sp
  }
}

// مركز الإعدادات الشامل (يحتوي على جميع إعدادات كبرى تطبيقات الـ IPTV الاحترافية)
object UniversalSettingsCenter {
  fun open(act: Activity, onRefreshNeeded: () -> Unit = {}) {
    val menu = arrayOf(
      "📺 إدارة القوائم والتفعيل (Xtream / Stalker / M3U / QR)",
      "⚡ محرك الفيديو 4K UHD & صيغة البث (AUTO / HLS / MPEG-TS)",
      "🚀 سرعة الإقلاع وحجم البافر (Instant Zapping / Anti-Freeze)",
      "🎨 المظهر والشاشة (الساعة 12/24 • أرقام القنوات • أعمدة البوسترات)",
      "📅 دليل البرامج الإلكتروني (تحديث القنوات والـ EPG وتفريغ الكاش)",
      "🛡️ الحماية العائلية (+18 محجوب تلقائياً) وتغيير كود الـ PIN",
      "🌐 تخصيص User-Agent (VLC / TiviMate / MAG254 / ExoPlayer)",
      "🎮 اختصارات الريموت كنترول وتعدد الشاشات (Multi-Screen)",
      "ℹ️ معلومات التطبيق والمعرف الرسمي (MAC & Device Key)"
    )
    NeoDialogs.showList(act, "⚙️ الإعدادات الشاملة • OMIGA PRO 4K", menu) { idx ->
      when (idx) {
        0 -> act.startActivity(Intent(act, ActivationActivity::class.java))
        1 -> {
          val cur = SecurityVault.getStreamFormatMode(act)
          NeoDialogs.showList(act, "⚡ محرك الفيديو 4K وصيغة البث", arrayOf(
            "${if (cur == 0) "🟢 " else ""}4K Hardware Decoder • AUTO (HLS & TS)",
            "${if (cur == 1) "🟢 " else ""}Force MPEG-TS (.ts) للبث المباشر السريع",
            "${if (cur == 2) "🟢 " else ""}Force HLS (.m3u8) للشبكات المتقلبة"
          )) { w -> SecurityVault.setStreamFormatMode(act, w); Toast.makeText(act, "✅ تم ضبط محرك 4K!", Toast.LENGTH_SHORT).show() }
        }
        2 -> {
          val bm = SecurityVault.getBufferMode(act)
          NeoDialogs.showList(act, "🚀 سرعة فتح القنوات والبافر", arrayOf(
            "${if (bm == 0) "🟢 " else ""}فتح فوري فائق السرعة (0.4s Ultra Fast Zapping)",
            "${if (bm == 1) "🟢 " else ""}متوازن (Balanced 4K Streaming)",
            "${if (bm == 2) "🟢 " else ""}بافر كبير لمنع التقطيع نهائياً (VIP Anti-Freeze)"
          )) { w -> SecurityVault.setBufferMode(act, w); PlayerSession.sharedPlayer?.release(); PlayerSession.sharedPlayer = null; Toast.makeText(act, "✅ تم تحديث سرعة المشغل!", Toast.LENGTH_SHORT).show() }
        }
        3 -> {
          NeoDialogs.showList(act, "🎨 إعدادات المظهر والشاشة", arrayOf(
            "إظهار أرقام القنوات: ${if (SecurityVault.showChNums(act)) "مفعّل ✅" else "مخفي ❌"}",
            "نظام الساعة 24 ساعة: ${if (SecurityVault.use24h(act)) "24H ✅" else "12H AM/PM"}",
            "تشغيل آخر قناة تلقائياً: ${if (SecurityVault.autoStartLast(act)) "نعم ✅" else "لا ❌"}",
            "شبكة الأفلام والمسلسلات: 4 بوسترات في الصف",
            "شبكة الأفلام والمسلسلات: 5 بوسترات في الصف"
          )) { w ->
            when (w) {
              0 -> SecurityVault.setShowChNums(act, !SecurityVault.showChNums(act))
              1 -> SecurityVault.setUse24h(act, !SecurityVault.use24h(act))
              2 -> SecurityVault.setAutoStartLast(act, !SecurityVault.autoStartLast(act))
              3 -> SecurityVault.setPosterSpan(act, 4)
              4 -> SecurityVault.setPosterSpan(act, 5)
            }
            onRefreshNeeded()
          }
        }
        4 -> {
          IptvRepository.clearAllCache()
          onRefreshNeeded()
          Toast.makeText(act, "✅ تم مسح الكاش وتحديث القنوات والـ EPG!", Toast.LENGTH_SHORT).show()
        }
        5 -> {
          val verifyFirst: (() -> Unit) -> Unit = { next ->
            if (SecurityVault.getPinHash(act).isEmpty()) next()
            else NeoDialogs.showInput(act, "🔒 أدخل كود الـ PIN الحالي", "4 أرقام", "", true) { p ->
              if (SecurityVault.verifyPin(act, p)) next() else Toast.makeText(act, "❌ كود PIN خاطئ!", Toast.LENGTH_SHORT).show()
            }
          }
          verifyFirst {
            NeoDialogs.showInput(act, "🛡️ تعيين كود PIN جديد (أو فارغ لإلغائه) • الحجب العائلي +18 نشط دائماً", "4 أرقام", "", true) { np ->
              SecurityVault.setPinHash(act, if (np.length == 4) SecurityVault.sha256(np) else "")
              Toast.makeText(act, "✅ تم حفظ إعدادات الحماية!", Toast.LENGTH_SHORT).show()
            }
          }
        }
        6 -> {
          val uas = arrayOf("VLC/3.0.20 LibVLC/3.0.20", "TiviMate/4.7.0 (Android TV)", "IPTVSmartersPro", "Lavf/60.3.100")
          NeoDialogs.showList(act, "🌐 اختر User-Agent المشغل", uas, "✍️ كتابة مخصص", {
            NeoDialogs.showInput(act, "User-Agent مخصص", "اكتب User-Agent", SecurityVault.getUserAgent(act)) { SecurityVault.setUserAgent(act, it) }
          }) { uIdx -> SecurityVault.setUserAgent(act, uas[uIdx]); Toast.makeText(act, "✅ User-Agent: ${uas[uIdx]}", Toast.LENGTH_SHORT).show() }
        }
        7 -> NeoDialogs.showInfo(act, "🎮 التحكم وتعدد الشاشات", "• في القنوات: زر اليسار يفتح الباقات والقنوات الشفافة، وأزرار القناة التالية/السابقة للتبديل الفوري.\n• في الأفلام: شريط Netflix الأحمر للتقديم 10 ثوانٍ والصوت والترجمة.\n• تعدد الشاشات: شغّل 2 أو 3 أو 4 شاشات معاً وسيتبع الصوت الشاشة المحددة تلقائياً!")
        8 -> NeoDialogs.showInfo(act, "ℹ️ OMIGA PRO 4K v15.0", "المالك: ${act.getString(R.string.owner_title)}\nالدعم: ${act.getString(R.string.owner_phone)}\nMAC: ${SecurityVault.getVirtualMac(act)}\nDevice Key: ${SecurityVault.getDeviceKey(act)}\nالحماية العائلية التلقائية (+18): مفعّلة دائماً ✅")
      }
    }
  }
}

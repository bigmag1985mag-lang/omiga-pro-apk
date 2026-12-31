package com.omiga.proplayer.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.omiga.proplayer.R
import kotlinx.coroutines.launch

// ================================================================================
// متصفح الأقسام: رؤوس الباقات أفقياً وتحتها بطاقات القنوات (الشعار + الاسم الكامل)
// عند التحديد تكبر البطاقة ويظهر توهج إضاءة خلفية • نفس أسلوب الأفلام تماماً
// ================================================================================
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class CategoryBrowseActivity : AppCompatActivity() {
  override fun dispatchKeyEvent(event: KeyEvent): Boolean { SoundHelper.onKey(event); return super.dispatchKeyEvent(event) }
  override fun startActivity(intent: Intent?, options: Bundle?) { SoundHelper.transition(); super.startActivity(intent, options) }

  private lateinit var rowsAdapter: CatRowsAdapter
  private lateinit var loadingBox: View
  private lateinit var tvStatus: TextView
  private var rails: List<CategoryVault.Rail> = emptyList()
  private var query = ""

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this)
    ImmersiveHelper.applyLandscapeFullscreen(this)
    setContentView(R.layout.activity_category_browse)
    val cat = intent.getStringExtra("omiga.cat") ?: "SPORTS"
    val spec = when (cat) {
      "PLATFORMS" -> "أفلام ومسلسلات المنصات" to R.drawable.ic_cat_movies
      "KIDS" -> "أقسام الأطفال" to R.drawable.ic_cat_kids
      "NEWS" -> "أقسام الأخبار" to R.drawable.ic_cat_news
      "DOCS" -> "أقسام الوثائقيات" to R.drawable.ic_cat_docs
      "RELIGIOUS" -> "القنوات الدينية • إسلامية" to R.drawable.ic_cat_religious
      else -> "الرياضة • كل الباقات" to R.drawable.ic_cat_sports
    }
    findViewById<ImageView>(R.id.ivCatHeaderIcon).setImageResource(spec.second)
    findViewById<TextView>(R.id.tvCatHeaderTitle).text = spec.first
    loadingBox = findViewById(R.id.boxCatLoading)
    tvStatus = findViewById(R.id.tvCatStatus)
    val rv = findViewById<RecyclerView>(R.id.rvCatRows)
    rv.layoutManager = LinearLayoutManager(this)
    rv.clipChildren = false; rv.clipToPadding = false
    rowsAdapter = CatRowsAdapter(spec.second) { rail, ch -> play(rail, ch) }
    rv.adapter = rowsAdapter
    findViewById<Button>(R.id.btnCatBack).setOnClickListener { finish() }
    findViewById<EditText>(R.id.etCatSearch).addTextChangedListener(object : TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
      override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {
        query = s?.toString()?.trim() ?: ""
        applyFilter()
      }
      override fun afterTextChanged(s: Editable?) {}
    })
    load(cat)
  }

  private fun load(cat: String) {
    loadingBox.visibility = View.VISIBLE
    lifecycleScope.launch {
      val set = try { CategoryVault.ensureAsync(plFor()).await() } catch (_: Throwable) { null }
      if (isFinishing || isDestroyed) return@launch
      rails = when (cat) {
        "SPORTS" -> set?.sports.orEmpty()
        "PLATFORMS" -> set?.platforms.orEmpty()
        "KIDS" -> set?.kids.orEmpty()
        "NEWS" -> set?.news.orEmpty()
        "DOCS" -> set?.docs.orEmpty()
        else -> set?.religious.orEmpty()
      }
      if (rails.isEmpty()) {
        tvStatus.text = "لم يتم العثور على قنوات في هذا القسم • تأكد من التفعيل واتصال الإنترنت ثم أعد المحاولة"
        loadingBox.visibility = View.VISIBLE
      } else loadingBox.visibility = View.GONE
      applyFilter()
    }
  }

  private fun plFor(): PlaylistConfig? {
    val pls = SecurityVault.getPlaylists(this)
    return if (pls.isEmpty()) null else pls[SecurityVault.getActiveIndex(this).coerceIn(0, pls.lastIndex)]
  }

  private fun applyFilter() {
    val q = query
    val out = if (q.isEmpty()) rails else rails.map { r -> CategoryVault.Rail(r.title, r.kind, r.items.filter { it.name.contains(q, true) || it.groupName.contains(q, true) }) }.filter { it.items.isNotEmpty() }
    rowsAdapter.submit(out)
  }

  private fun play(rail: CategoryVault.Rail, ch: StreamChannel) {
    if (rail.kind == "LIVE") {
      val list = rail.items
      if (list.isEmpty()) return
      PlayerSession.channelList = list
      PlayerSession.currentIndex = list.indexOf(ch).coerceAtLeast(0)
      startActivity(Intent(this, FullPlayerActivity::class.java).putExtra("omiga.content08", "LIVE"))
      overridePendingTransition(0, 0)
    } else {
      SecurityVault.saveVodHistory(this, ch)
      PlayerSession.selectedMediaItem = ch
      startActivity(Intent(this, MediaDetailActivity::class.java))
    }
  }
}

// صف باقة: اسم الباقة بخط ذهبي + عدد القنوات + شريط بطاقات أفقي تحته
internal class CatRowsAdapter(private val iconRes: Int, private val onPick: (CategoryVault.Rail, StreamChannel) -> Unit) : RecyclerView.Adapter<CatRowsAdapter.RV>() {
  private var rails: List<CategoryVault.Rail> = emptyList()
  fun submit(n: List<CategoryVault.Rail>) { rails = n; notifyDataSetChanged() }
  inner class RV(v: View) : RecyclerView.ViewHolder(v) {
    val icon: ImageView = v.findViewById(R.id.ivRowIcon)
    val title: TextView = v.findViewById(R.id.tvRowTitle)
    val count: TextView = v.findViewById(R.id.tvRowCount)
    val list: RecyclerView = v.findViewById(R.id.rvRowItems)
    val ad = CatChannelAdapter(onPick)
    init {
      list.layoutManager = LinearLayoutManager(v.context, LinearLayoutManager.HORIZONTAL, false)
      list.adapter = ad
      list.clipChildren = false; list.clipToPadding = false
    }
  }
  override fun onCreateViewHolder(p: ViewGroup, t: Int) = RV(LayoutInflater.from(p.context).inflate(R.layout.item_hub_row, p, false))
  override fun getItemCount(): Int = rails.size
  override fun onBindViewHolder(h: RV, pos: Int) {
    val r = rails[pos]
    h.icon.setImageResource(iconRes)
    h.title.text = r.title
    h.count.text = "${r.items.size}"
    h.ad.submit(r)
  }
}

// بطاقة القناة: الشعار + الاسم الكامل • تكبير + توهج إضاءة خلفية عند التحديد
internal class CatChannelAdapter(private val onPick: (CategoryVault.Rail, StreamChannel) -> Unit) : RecyclerView.Adapter<CatChannelAdapter.PV>() {
  private var rail: CategoryVault.Rail? = null
  fun submit(r: CategoryVault.Rail) { rail = r; notifyDataSetChanged() }
  inner class PV(v: View) : RecyclerView.ViewHolder(v) {
    val img: ImageView = v.findViewById(R.id.ivCatLogo)
    val name: TextView = v.findViewById(R.id.tvCatName)
  }
  override fun onCreateViewHolder(p: ViewGroup, t: Int) = PV(LayoutInflater.from(p.context).inflate(R.layout.item_cat_channel, p, false))
  override fun getItemCount(): Int = rail?.items?.size ?: 0
  override fun onBindViewHolder(h: PV, pos: Int) {
    val r = rail ?: return
    val c = r.items[pos]
    h.name.text = c.name
    if (c.logo.isNotEmpty()) Glide.with(h.img.context).load(c.logo).placeholder(R.drawable.custom_logo).into(h.img)
    else h.img.setImageResource(R.drawable.custom_logo)
    h.itemView.setOnFocusChangeListener { v, f ->
      if (f) {
        v.elevation = 44f
        v.setBackgroundResource(R.drawable.bg_cat_glow)
        v.animate().scaleX(1.13f).scaleY(1.13f).setDuration(130).start()
        h.name.setTextColor(android.graphics.Color.parseColor("#FFFFD700"))
      } else {
        v.elevation = 2f
        v.setBackgroundResource(R.drawable.bg_glass_channel)
        v.animate().scaleX(1f).scaleY(1f).setDuration(130).start()
        h.name.setTextColor(android.graphics.Color.WHITE)
      }
    }
    h.itemView.setOnClickListener { onPick(r, c) }
  }
}

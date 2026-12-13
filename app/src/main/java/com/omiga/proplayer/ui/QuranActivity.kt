// OMIGA-QURAN-NEW: emerald glass design
package com.omiga.proplayer.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omiga.proplayer.R

class QuranActivity : AppCompatActivity() {
  override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean { SoundHelper.onKey(event); return super.dispatchKeyEvent(event) }


  private lateinit var rvReciters: RecyclerView
  private lateinit var rvSurahs: RecyclerView
  private lateinit var tvReciterTitle: TextView
  private lateinit var etSearch: EditText

  private var allReciters = QuranVault.reciters
  private var selectedReciter = allReciters[0]
  private var currentSurahs: List<StreamChannel> = emptyList()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this)
    ImmersiveHelper.applyLandscapeFullscreen(this)
    setContentView(R.layout.activity_quran)
    findViewById<View>(R.id.btnLiveMakkah)?.let { liveFocus06(it) }
    findViewById<View>(R.id.btnLiveMadinah)?.let { liveFocus06(it) }

    findViewById<View>(R.id.btnQuranBack).setOnClickListener { finish() }

    rvReciters = findViewById(R.id.rvReciters)
    rvSurahs = findViewById(R.id.rvSurahs)
    tvReciterTitle = findViewById(R.id.tvCurrentReciterTitle)
    etSearch = findViewById(R.id.etQuranSearch)

    rvReciters.layoutManager = LinearLayoutManager(this)
    rvSurahs.layoutManager = LinearLayoutManager(this)

    // تشغيل بث الحرمين الشريفين المباشر
    findViewById<View>(R.id.btnLiveMakkah)?.setOnClickListener {
      playStreamDirect(QuranVault.liveMakkah)
    }
    findViewById<View>(R.id.btnLiveMadinah)?.setOnClickListener {
      playStreamDirect(QuranVault.liveMadinah)
    }

    rvReciters.adapter = ReciterAdapter(allReciters) { reciter ->
      selectedReciter = reciter
      loadSurahsForReciter(reciter)
    }

    loadSurahsForReciter(selectedReciter)

    etSearch.addTextChangedListener(object : TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
      override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
        val q = s?.toString()?.trim() ?: ""
        filterContent(q)
      }
      override fun afterTextChanged(s: Editable?) {}
    })
  }

  private fun loadSurahsForReciter(reciter: QuranReciter) {
    tvReciterTitle.text = "📖 المصحف بصوت: الشيخ ${reciter.name} (${reciter.rewaya})"
    val list = mutableListOf<StreamChannel>()
    QuranVault.surahs.forEachIndexed { index, name ->
      val sNum = index + 1
      val numStr = sNum.toString().padStart(3, '0')
      val startPg = QuranLibrary.SURAH_START_PAGE.getOrElse(index) { 1 }
      list.add(
        StreamChannel(
          id = "quran_${reciter.id}_$numStr",
          num = sNum,
          name = "سورة $name",
          logo = QuranLibrary.getMushafPageImageUrl(startPg),
          groupName = reciter.name,
          streamUrl = "${reciter.serverUrl}$numStr.mp3",
          epgNow = "الشيخ ${reciter.name} • صفحة $startPg",
          surahNumber = sNum
        )
      )
    }
    currentSurahs = list
    renderSurahList(currentSurahs)
  }

  private fun renderSurahList(list: List<StreamChannel>) {
    rvSurahs.adapter = SurahAdapter(list) { surahChannel, pos ->
      PlayerSession.channelList = list
      PlayerSession.currentIndex = pos
      val itn = Intent(this, FullPlayerActivity::class.java)
      itn.putExtra("IS_QURAN_MODE", true)
      startActivity(itn)
    }
  }

  private fun filterContent(query: String) {
    if (query.isEmpty()) {
      rvReciters.adapter = ReciterAdapter(allReciters) { reciter ->
        selectedReciter = reciter
        loadSurahsForReciter(reciter)
      }
      renderSurahList(currentSurahs)
      return
    }
    val filteredReciters = allReciters.filter { it.name.contains(query, true) || it.rewaya.contains(query, true) }
    rvReciters.adapter = ReciterAdapter(filteredReciters) { reciter ->
      selectedReciter = reciter
      loadSurahsForReciter(reciter)
    }
    val filteredSurahs = currentSurahs.filter { it.name.contains(query, true) }
    renderSurahList(filteredSurahs)
  }

  private fun liveFocus06(v: View) {
    v.isFocusable = true
    val density = v.resources.displayMetrics.density
    val ring = android.graphics.drawable.GradientDrawable().apply {
      setCornerRadius(12f * density)
      setColor(0x18FFD166)
      setStroke((3f * density + 0.5f).toInt().coerceAtLeast(2), 0xFFFFD166.toInt())
    }
    fun paint06() {
      v.overlay.remove(ring)
      if (v.isFocused && v.width > 0 && v.height > 0) {
        ring.setBounds(0, 0, v.width, v.height)
        v.overlay.add(ring)
      }
    }
    val prior = v.onFocusChangeListener
    v.onFocusChangeListener = View.OnFocusChangeListener { view, focused ->
      prior?.onFocusChange(view, focused)
      paint06()
    }
    v.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> paint06() }
    paint06()
  }

  private fun playStreamDirect(channel: StreamChannel) {
    PlayerSession.channelList = listOf(channel)
    PlayerSession.currentIndex = 0
    startActivity(Intent(this, FullPlayerActivity::class.java)
        .putExtra("com.omiga.proplayer.STANDALONE_HARAM_LIVE", true))
  }

  inner class ReciterAdapter(
    private val list: List<QuranReciter>,
    private val onClick: (QuranReciter) -> Unit
  ) : RecyclerView.Adapter<ReciterAdapter.VH>() {

    inner class VH(v: View) : RecyclerView.ViewHolder(v) {
      val name: TextView = v.findViewById(R.id.tvReciterName)
      val rewaya: TextView = v.findViewById(R.id.tvReciterRewaya)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
      val v = LayoutInflater.from(parent.context).inflate(R.layout.item_quran_reciter_card, parent, false)
      return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
      val item = list[position]
      holder.name.text = item.name
      holder.rewaya.text = item.rewaya
      holder.itemView.isSelected = (item.id == selectedReciter.id)
      holder.itemView.setOnClickListener {
        val prevIdx = list.indexOf(selectedReciter)
        selectedReciter = item
        if (prevIdx != -1) notifyItemChanged(prevIdx)
        notifyItemChanged(position)
        onClick(item)
      }
    }

    override fun getItemCount() = list.size
  }

  inner class SurahAdapter(
    private val list: List<StreamChannel>,
    private val onClick: (StreamChannel, Int) -> Unit
  ) : RecyclerView.Adapter<SurahAdapter.VH>() {

    inner class VH(v: View) : RecyclerView.ViewHolder(v) {
      val num: TextView = v.findViewById(R.id.tvSurahNumber)
      val name: TextView = v.findViewById(R.id.tvSurahName)
      val details: TextView = v.findViewById(R.id.tvSurahDetails)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
      val v = LayoutInflater.from(parent.context).inflate(R.layout.item_quran_surah_card, parent, false)
      return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
      val item = list[position]
      holder.num.text = "${item.surahNumber}"
      holder.name.text = item.name
      val startPg = QuranLibrary.SURAH_START_PAGE.getOrElse(item.surahNumber - 1) { 1 }
      holder.details.text = "مصحف التجويد الشريف • تبدأ من صفحة $startPg"
      holder.itemView.setOnClickListener { onClick(item, position) }
    }

    override fun getItemCount() = list.size
  }
}

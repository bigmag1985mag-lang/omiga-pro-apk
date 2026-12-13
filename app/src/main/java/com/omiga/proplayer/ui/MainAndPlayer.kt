package com.omiga.proplayer.ui

import android.graphics.Color

import android.content.Context
import android.content.Intent
import android.graphics.Outline
import android.net.Uri
import android.os.*
import android.text.*
import android.view.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.*
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.*
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.*
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.ui.*
import androidx.recyclerview.widget.*
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.request.target.Target
import com.omiga.proplayer.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object InternalHlsTsEngine {
  fun buildHttpFactory(ctx: Context): DefaultHttpDataSource.Factory {
    val ua = IptvRepository.lastPlaybackHeaders["User-Agent"] ?: SecurityVault.getUserAgent(ctx)
    val f = DefaultHttpDataSource.Factory().setUserAgent(ua).setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(15000).setReadTimeoutMs(25000)
    if (IptvRepository.lastPlaybackHeaders.isNotEmpty()) f.setDefaultRequestProperties(IptvRepository.lastPlaybackHeaders)
    return f
  }
  fun buildExtractors(): DefaultExtractorsFactory = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
    .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)
    .setTsExtractorTimestampSearchBytes(1500 * TsExtractor.TS_PACKET_SIZE)

  fun build4kPlayer(ctx: Context, fast: Boolean = true): ExoPlayer {
    val app = ctx.applicationContext; val bm = SecurityVault.getBufferMode(app)
    val lc = DefaultLoadControl.Builder().setBufferDurationsMs(if (bm == 0 || fast) 4000 else 12000, if (bm == 2) 55000 else 35000, if (bm == 2) 1400 else if (fast) 850 else 1000, 2000).setPrioritizeTimeOverSizeThresholds(true).build()
    val rf = DefaultRenderersFactory(app).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER).setEnableDecoderFallback(true)
    val ts = DefaultTrackSelector(app).apply { parameters = buildUponParameters().clearVideoSizeConstraints().setExceedRendererCapabilitiesIfNecessary(true).build() }
    return ExoPlayer.Builder(app, rf).setTrackSelector(ts).setLoadControl(lc).setWakeMode(C.WAKE_MODE_NETWORK).setMediaSourceFactory(DefaultMediaSourceFactory(buildHttpFactory(app), buildExtractors())).build()
  }
  fun obtainSharedPlayer(ctx: Context): ExoPlayer = PlayerSession.sharedPlayer ?: build4kPlayer(ctx, true).also { PlayerSession.sharedPlayer = it }

  fun createSmartSource(ctx: Context, rawUrl: String, fmtMode: Int): Pair<MediaSource, String> {
    val hf = buildHttpFactory(ctx.applicationContext); var u = rawUrl.trim(); val lw = u.lowercase()
    val vod = lw.endsWith(".mp4") || lw.endsWith(".mkv") || lw.endsWith(".avi") || lw.endsWith(".mp3") || lw.contains("/movie/") || lw.contains("/series/")
    if (!vod) {
      if (fmtMode == 2) { if (u.endsWith(".ts")) u = u.removeSuffix(".ts") + ".m3u8"; return HlsMediaSource.Factory(hf).setAllowChunklessPreparation(true).createMediaSource(MediaItem.fromUri(Uri.parse(u))) to "4K HLS" }
      if (fmtMode == 1) { if (u.endsWith(".m3u8")) u = u.removeSuffix(".m3u8") + ".ts"; return ProgressiveMediaSource.Factory(hf, buildExtractors()).createMediaSource(MediaItem.fromUri(Uri.parse(u))) to "4K TS" }
    }
    if (u.contains(".m3u8")) return HlsMediaSource.Factory(hf).setAllowChunklessPreparation(true).createMediaSource(MediaItem.fromUri(Uri.parse(u))) to "4K HLS"
    return DefaultMediaSourceFactory(hf, buildExtractors()).createMediaSource(MediaItem.fromUri(Uri.parse(u))) to (if (lw.endsWith(".mp3")) "TAJWEED HD" else if (vod) "4K ULTRA" else "4K HLS/TS")
  }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MainTiviActivity : AppCompatActivity() {
  override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean { SoundHelper.onKey(event); return super.dispatchKeyEvent(event) }
  override fun startActivity(intent: android.content.Intent?, options: android.os.Bundle?) { SoundHelper.transition(); super.startActivity(intent, options) }

  private lateinit var miniView: PlayerView; private lateinit var liveThreePane: View
  private lateinit var rvChannels: RecyclerView; private lateinit var rvPosters: RecyclerView
  private lateinit var grpAdapter: GroupAdapter; private lateinit var chAdapter: ChannelEpgAdapter; private lateinit var posterAdapter: PosterGridAdapter
  private lateinit var tvHeader: TextView; private lateinit var tvTitle: TextView; private lateinit var tvTime: TextView; private lateinit var tvDesc: TextView; private lateinit var tvClock: TextView; private lateinit var tvExpiry: TextView
  private var expiryRequest = 0
  private var allList: List<StreamChannel> = emptyList(); private var curList: List<StreamChannel> = emptyList()
  private var mode = ContentMode.LIVE; private var previewId: String? = null; private var openingFull = false; private var haramIdx = 0
  private val h = Handler(Looper.getMainLooper())
  private val tick = object : Runnable { override fun run() { tvClock.text = SimpleDateFormat(if (SecurityVault.use24h(this@MainTiviActivity)) "HH:mm" else "hh:mm a", Locale.getDefault()).format(Date()); h.postDelayed(this, 15000L) } }
  private val errL = object : Player.Listener {
    override fun onRenderedFirstFrame(){showFrame14()}
    override fun onIsPlayingChanged(isPlaying: Boolean) {
      if (isPlaying && mode==ContentMode.LIVE && liveId07.isNotBlank()) TvLists07.lastPlayed=liveId07
    }
    override fun onPlayerError(error: PlaybackException) {
      val cur = curList.getOrNull(PlayerSession.currentIndex) ?: return
      if (cur.id == "q_makkah" && haramIdx + 1 < QuranLibrary.MAKKAH_URLS.size) playShared(QuranLibrary.MAKKAH_URLS[++haramIdx], true)
      else if (cur.id == "q_madinah" && haramIdx + 1 < QuranLibrary.MADINAH_URLS.size) playShared(QuranLibrary.MADINAH_URLS[++haramIdx], true)
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this); ImmersiveHelper.applyLandscapeFullscreen(this); setContentView(R.layout.activity_main_tivi)
    miniView = findViewById(R.id.miniPlayerView); liveThreePane = findViewById(R.id.liveThreePane)
    val rad = 15f * resources.displayMetrics.density; val rp = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, rad) } }
    miniView.outlineProvider = rp; miniView.clipToOutline = true
    findViewById<ImageView>(R.id.ivMiniQuranArt)?.apply { outlineProvider = rp; clipToOutline = true }
    tvHeader = findViewById(R.id.tvPlaylistHeader); tvTitle = findViewById(R.id.tvPreviewTitle); tvTime = findViewById(R.id.tvPreviewTime); tvDesc = findViewById(R.id.tvPreviewDesc); tvClock = findViewById(R.id.tvClockTop); tvExpiry = findViewById(R.id.tvSubscriptionExpiry)
    val rvG = findViewById<RecyclerView>(R.id.rvGroups); rvChannels = findViewById(R.id.rvChannelsEpg); rvPosters = findViewById(R.id.rvPosterGrid)
    rvG.setHasFixedSize(true); rvChannels.setHasFixedSize(true); rvPosters.setHasFixedSize(true)
    rvG.layoutManager = LinearLayoutManager(this); rvChannels.layoutManager = LinearLayoutManager(this); rvPosters.layoutManager = GridLayoutManager(this, SecurityVault.getPosterSpan(this))
    grpAdapter = GroupAdapter(emptyList()) { g ->
      val tap14=++stamp14;group14=if(g.name=="All") null else g.name;query14="";favorites14=false
      lifecycleScope.launch {
        curList = withContext(Dispatchers.Default) {
          val sub = if (g.name == "All") allList else allList.filter { it.groupName == g.name }
          sub
        }
        refreshLists()
      }
    }
    chAdapter = ChannelEpgAdapter(emptyList(), { ch, pos -> onPick(ch, pos) }, { fav(it) })
    posterAdapter = PosterGridAdapter(emptyList(), { ch, pos -> onPick(ch, pos) }, { fav(it) })
    rvG.adapter = grpAdapter; rvChannels.adapter = chAdapter; rvPosters.adapter = posterAdapter

    findViewById<View>(R.id.navHome).setOnClickListener { finish() }
    findViewById<View>(R.id.miniPlayerContainer).setOnClickListener { if (curList.isNotEmpty()) goFull(PlayerSession.currentIndex) }
    findViewById<View>(R.id.btnFullQuick).setOnClickListener { if (curList.isNotEmpty()) goFull(PlayerSession.currentIndex) }
    findViewById<View>(R.id.btnFavQuick).setOnClickListener { curList.getOrNull(PlayerSession.currentIndex)?.let { fav(it) } }
    findViewById<View>(R.id.btnMultiScreen)?.setOnClickListener {
      NeoDialogs.showList(this, "⊞ اختر وضع تعدد الشاشات", arrayOf("📺 شاشتان مستقلتان (2)", "📺 3 شاشات مستقلة (3)", "📺 4 شاشات مستقلة (4)")) { w ->
        openingFull = true; miniView.player = null; PlayerSession.sharedPlayer?.pause()
        startActivity(Intent(this, MultiScreenActivity::class.java).putExtra("screen_count", w + 2))
      }
    }
    findViewById<Button>(R.id.navTv).setOnClickListener { switchMode(ContentMode.LIVE) }
    findViewById<Button>(R.id.navMovies).setOnClickListener { switchMode(ContentMode.MOVIES) }
    findViewById<Button>(R.id.navSeries).setOnClickListener { switchMode(ContentMode.SERIES) }
    findViewById<View>(R.id.navQuran)?.visibility = View.GONE
    findViewById<Button>(R.id.navFav).setOnClickListener { stamp14++;favorites14=true;group14=null;query14="";val f = SecurityVault.getFavorites(this); curList = allList.filter { f.contains(it.streamUrl) }; refreshLists() }
    val etS = findViewById<EditText>(R.id.etTopSearch)
    etS.addTextChangedListener(object : TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
      private var searchJob: Job? = null
      override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
        val q = s?.toString()?.trim() ?: ""
      val search14=++stamp14;favorites14=false;group14=null;query14=q
        searchJob?.cancel()
        searchJob = lifecycleScope.launch {
          delay(220L)
          if(search14!=stamp14 || openingFull || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return@launch
        curList = withContext(Dispatchers.Default) {
            if (q.isEmpty()) allList else allList.asSequence().filter { it.name.contains(q, true) || it.groupName.contains(q, true) }.take(500).toList()
          }
          refreshLists()
        }
      }
      override fun afterTextChanged(s: Editable?) {}
    })
    findViewById<Button>(R.id.navSearch).setOnClickListener { etS.requestFocus() }
    findViewById<Button>(R.id.navSettings).setOnClickListener { UniversalSettingsCenter.open(this) { rvPosters.layoutManager = GridLayoutManager(this, SecurityVault.getPosterSpan(this)); chAdapter.notifyDataSetChanged(); tick.run(); loadStreams() } }
    when (intent.getStringExtra("start_mode")) {
      "MOVIES" -> switchMode(ContentMode.MOVIES); "SERIES" -> switchMode(ContentMode.SERIES); "QURAN" -> switchMode(ContentMode.QURAN)
      "FAV" -> { switchMode(ContentMode.LIVE); h.postDelayed({ findViewById<Button>(R.id.navFav).performClick() }, 700) }
      else -> switchMode(ContentMode.LIVE)
    }
  }

  private fun fav(ch: StreamChannel) = Toast.makeText(this, if (SecurityVault.toggleFavorite(this, ch.streamUrl)) "⭐ أضيفت للمفضلة" else "أزيلت", Toast.LENGTH_SHORT).show()
  private fun switchMode(m: ContentMode) {
    if(m!=mode){omigaAutoPlayed=false;resumeItem05=null;select09++;pending09=null}
    if(m==ContentMode.MOVIES || m==ContentMode.SERIES){
      miniRetry05.stop05(); OmigaViews05.leave(miniView)
    }else if(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)){
      val current09=InternalHlsTsEngine.obtainSharedPlayer(this)
      OmigaViews05.show(current09,miniView);miniRetry05.start05(current09)
    }
    mode = m; previewId = null; val p = (m == ContentMode.MOVIES || m == ContentMode.SERIES); liveThreePane.visibility = if (p) View.GONE else View.VISIBLE; rvPosters.visibility = if (p) View.VISIBLE else View.GONE; if (p) { PlayerSession.sharedPlayer?.stop(); PlayerSession.playingUrl = "" }; loadStreams() }
    private var omigaAutoPlayed = false
  private fun autoPlayOnce() {
    if (omigaAutoPlayed || isFinishing || mode != ContentMode.LIVE || curList.isEmpty()) return
    omigaAutoPlayed = true
    if (PlayerSession.sharedPlayer?.isPlaying == true) return
    val last = PlayerSession.playingUrl ?: ""
    var idx = if (last.isNotEmpty()) curList.indexOfFirst { it.streamUrl == last } else -1
    if (mode!=ContentMode.LIVE && idx<0)idx=0
    if (idx < 0) idx = curList.indexOfFirst { row14 ->
      val n14=row14.name.trim()
      row14.streamUrl.isNotBlank() && !n14.equals("Account Information",true) && !n14.equals("Accout Information",true) && !n14.equals("Account Info",true)
    }
    if(idx<0){omigaAutoPlayed=false;return}
    val ch = curList[idx]
    if (ch.surahNumber > 0) return
    PlayerSession.channelList = curList; PlayerSession.currentIndex = idx
    previewId = ch.id; haramIdx = 0; tvTitle.text = ch.name; tvTime.text = "الآن • ${ch.epgNow}"
    resolveMini09(ch)
  }
  private fun refreshLists() { h.post { autoPlayOnce() }; PlayerSession.channelList = curList; if (mode == ContentMode.MOVIES || mode == ContentMode.SERIES) posterAdapter.submit(curList) else chAdapter.submit(curList, PlayerSession.currentIndex) }

  private fun updateExpiryLabel(pl: PlaylistConfig?) {
    val request = ++expiryRequest
    tvExpiry.text = "📅 تاريخ انتهاء التفعيل: جاري التحقق..."
    lifecycleScope.launch {
      val expiry = IptvRepository.getPlaylistExpiry(pl)
      if (request == expiryRequest && !isFinishing) {
        tvExpiry.text = "📅 تاريخ انتهاء التفعيل: ${expiry?.takeUnless { it.isBlank() || it.contains("00-00-0000") || it.contains("0000-00-00") || it.contains("00/00/0000") } ?: "غير متاح من المصدر"}"
      }
    }
  }

  private var group14:String?=null
  private var query14=""
  private var favorites14=false
  private var stamp14=0L
  private var chosen14:StreamChannel?=null
  private var liveClock14=0L
  private var miniStart14=0L
  private var miniReady14=0L
  private var miniPending14=false
  private fun showFrame14(){
    if(!miniPending14 || mode!=ContentMode.LIVE || openingFull || isFinishing || isDestroyed)return
    miniPending14=false
    val begin14=miniStart14
    val t14=android.os.SystemClock.elapsedRealtime()
    if(liveClock14>0L){
      android.widget.Toast.makeText(this,"LIVE  ${(t14-liveClock14)/100/10.0}s   URL ${(miniReady14-begin14)/100/10.0}s   Video ${(t14-miniReady14)/100/10.0}s",android.widget.Toast.LENGTH_SHORT).show()
      liveClock14=0L
    }
  }
  private suspend fun apply14(list14:List<StreamChannel>,groups14:List<CategoryGroup>,ticket14:Long,first14:Boolean,final14:Boolean=false){
    while(ticket14==generation09 && !isFinishing && !isDestroyed){
      val token14=stamp14
      val selectedGroup14=group14
      val term14=query14
      val saved14=if(favorites14)SecurityVault.getFavorites(this).toSet() else null
      val visible14=withContext(Dispatchers.Default){
        when{
          saved14!=null->list14.filter{it.streamUrl in saved14}
          term14.isNotEmpty()->list14.asSequence().filter{it.name.contains(term14,true)||it.groupName.contains(term14,true)}.take(500).toList()
          selectedGroup14!=null->list14.filter{it.groupName==selectedGroup14}
          else->list14
        }
      }
      if(ticket14!=generation09 || isDestroyed || isFinishing)return
      if(token14!=stamp14)continue
      if(openingFull || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)){
        if(!final14)return
        kotlinx.coroutines.delay(200L);continue
      }
      val previous14=chosen14
      val active14=if(previous14==null)-1 else visible14.indexOfFirst{it===previous14 || (it.id==previous14.id && it.streamUrl==previous14.streamUrl)}
      stamp14++;allList=list14;curList=visible14;PlayerSession.allFetchedChannels=list14
      PlayerSession.channelList=visible14;PlayerSession.currentIndex=active14.coerceAtLeast(0)
      grpAdapter.progress14(groups14,selectedGroup14)
      if(mode==ContentMode.LIVE){
        chAdapter.progress14(visible14,active14)
        if(first14 && previous14==null)tvTitle.text=visible14.firstOrNull()?.name.orEmpty()
        if(!omigaAutoPlayed && visible14.isNotEmpty())h.post{if(!omigaAutoPlayed && generation09==ticket14 && !openingFull && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))autoPlayOnce()}
      }else posterAdapter.progress14(visible14,active14)
      return
    }
  }

  private var generation09=0L
  private var select09=0L
  private var pending09:StreamChannel?=null
  private fun resolveMini09(ch:StreamChannel){
    val serial09=++select09
    chosen14=ch;miniPending14=false;miniStart14=android.os.SystemClock.elapsedRealtime()
    pending09=ch
    if(openingFull || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return
    lifecycleScope.launch {
      val result14=try{IptvRepository.resolveStart14(ch)}catch(cancel14:kotlinx.coroutines.CancellationException){throw cancel14}catch(_:Exception){if(serial09==select09){pending09=null;android.widget.Toast.makeText(this@MainTiviActivity,"تعذّر تحضير الرابط",android.widget.Toast.LENGTH_SHORT).show()};return@launch}
      if(serial09!=select09 || previewId!=ch.id || openingFull || isFinishing || isDestroyed ||
        !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return@launch
      pending09=null
      IptvRepository.accept14(result14.second)
      miniReady14=android.os.SystemClock.elapsedRealtime();miniPending14=true
      playShared(result14.first,false)
    }
  }
  private fun loadStreams() {
    val generationNow09=++generation09
    group14=null;favorites14=false;query14="";stamp14++;select09++;pending09=null;miniPending14=false
    chosen14=null;omigaAutoPlayed=false
    val modeNow09=mode
    val vod10=modeNow09==ContentMode.MOVIES || modeNow09==ContentMode.SERIES
    val clock14=android.os.SystemClock.elapsedRealtime()
    val from14=intent.getLongExtra("omiga.start14",0L)
    intent.removeExtra("omiga.start14")
    val started09=if(from14 in 1L..clock14 && clock14-from14<120000L)from14 else clock14
    liveClock14=if(modeNow09==ContentMode.LIVE)started09 else 0L
    var firstAt09=-1L
    var early09:List<StreamChannel>?=null
    var lastUi14=0L
    val pls = SecurityVault.getPlaylists(this); if (mode != ContentMode.QURAN && pls.isEmpty()) { startActivity(Intent(this, ActivationActivity::class.java)); finish(); return }
    val pl = if (pls.isNotEmpty()) pls[SecurityVault.getActiveIndex(this).coerceIn(0, pls.lastIndex)] else null
    // OMIGA_V14_PATCH_01
    liveId07 = if(mode == ContentMode.LIVE) pl?.id.orEmpty() else ""
    val deferStalkerExpiry = mode == ContentMode.LIVE && pl != null
    if (deferStalkerExpiry) {
        ++expiryRequest
        tvExpiry.text = "تحميل القنوات..."
    } else {
        updateExpiryLabel(pl)
    }
    val omigaExpiryTicket = expiryRequest

    tvHeader.text = if (mode == ContentMode.QURAN) "📖 القرآن الكريم" else "${pl?.name} • ${mode.name}"
    lifecycleScope.launch {
      val fetched = IptvRepository.fetchStreams(pl, modeNow09, preview09 = { batch09 ->
        if(generationNow09==generation09 && mode==modeNow09 && (mode==ContentMode.LIVE || vod10) && !isFinishing && !isDestroyed &&
          !openingFull && batch09.isNotEmpty() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)){
          val now14=android.os.SystemClock.elapsedRealtime()
          if(lastUi14==0L || now14-lastUi14>=350L || batch09.size<=128){
            val groups14=withContext(Dispatchers.Default){
              val cnt = LinkedHashMap<String, Int>(256)
        for (item in batch09) { val g = item.groupName.ifBlank { "General" }; if (!g.equals("All", true)) cnt[g] = (cnt[g] ?: 0) + 1 }
        val gList = ArrayList<CategoryGroup>(cnt.size + 1)
        gList.add(CategoryGroup("all", "All", batch09.size))
        for ((k, v) in cnt) gList.add(CategoryGroup(k, k, v))
              gList
            }
            if(generationNow09==generation09 && !openingFull && !isFinishing && !isDestroyed && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)){
              apply14(batch09,groups14,generationNow09,early09==null)
              if(generationNow09==generation09 && !openingFull){
                lastUi14=now14;early09=batch09
                if(firstAt09<0L)firstAt09=android.os.SystemClock.elapsedRealtime()-started09
                if(!vod10)tvExpiry.text="جارٍ التحميل  •  ${batch09.size}"
              }
            }
          }
        }
      })
      if(generationNow09!=generation09 || mode!=modeNow09 || isFinishing || isDestroyed)return@launch
      val (grps, initialSlice) = withContext(Dispatchers.Default) {
        val cnt = LinkedHashMap<String, Int>(256)
        for (item in fetched) { val g = item.groupName.ifBlank { "General" }; if (!g.equals("All", true)) cnt[g] = (cnt[g] ?: 0) + 1 }
        val gList = ArrayList<CategoryGroup>(cnt.size + 1)
        gList.add(CategoryGroup("all", "All", fetched.size))
        for ((k, v) in cnt) gList.add(CategoryGroup(k, k, v))
        gList to (if (fetched.size > 1500) fetched.take(1500) else fetched)
      }
      if (deferStalkerExpiry &&
          omigaExpiryTicket != expiryRequest) return@launch

      if(generationNow09!=generation09 || mode!=modeNow09 || isFinishing || isDestroyed)return@launch
      if(modeNow09==ContentMode.LIVE || vod10){
        val elapsed09=android.os.SystemClock.elapsedRealtime()-started09
        if(firstAt09<0 && fetched.isNotEmpty())firstAt09=elapsed09
        if(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)){
          val firstText09=if(firstAt09<0)"--" else "${firstAt09/1000}.${firstAt09%1000/100}"
          android.widget.Toast.makeText(this@MainTiviActivity,"${modeNow09}  List ${firstText09}s   Total ${elapsed09/1000}.${elapsed09%1000/100}s   N ${fetched.size}",android.widget.Toast.LENGTH_LONG).show()
        }
        if(early09!=null && fetched.isEmpty()){tvExpiry.text="تعذّر إكمال القائمة، أعد التحديث";return@launch}
        if(early09!=null && !vod10 && openingFull){
          while(openingFull && !isDestroyed && !isFinishing && generationNow09==generation09)kotlinx.coroutines.delay(300L)
          if(generationNow09!=generation09 || isFinishing || isDestroyed)return@launch
        }
      }
      if(vod10 && early09!=null){
        while(!isFinishing && !isDestroyed && generationNow09==generation09 && !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))kotlinx.coroutines.delay(250L)
        if(generationNow09!=generation09 || mode!=modeNow09 || isFinishing || isDestroyed)return@launch
      }
      if(modeNow09==ContentMode.LIVE || vod10){
        while(generationNow09==generation09 && !isFinishing && !isDestroyed && (openingFull || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)))kotlinx.coroutines.delay(200L)
        if(generationNow09!=generation09 || isDestroyed || isFinishing)return@launch
        apply14(fetched,grps,generationNow09,early09==null,true)
        if(generationNow09!=generation09 || isDestroyed || isFinishing)return@launch
      }else{
        allList = fetched;PlayerSession.allFetchedChannels=fetched
        grpAdapter.submit(grps);curList=initialSlice;refreshLists()
      }
      findViewById<ImageView>(R.id.ivMiniQuranArt)?.apply { if (mode == ContentMode.QURAN) { setImageResource(R.drawable.quran_custom_logo); visibility = View.VISIBLE } else visibility = View.GONE }
      if(chosen14==null) tvTitle.text = allList.firstOrNull()?.name ?: "لا توجد عناصر"

      if (deferStalkerExpiry && !isFinishing) {
          if (fetched.isNotEmpty()) {
              updateExpiryLabel(pl)
          } else {
              tvExpiry.text =
                  "لم يتم تحميل القنوات - تحقق من الاتصال والتفعيل"
          }
      }
    }
  }

  private var liveId07 = ""
  private val miniRetry05 = OmigaRetry05 { p ->
    mode == ContentMode.LIVE && miniView.player === p && !openingFull &&
        !isFinishing && PlayerSession.sharedPlayer === p
  }
  private var resumeItem05: androidx.media3.common.MediaItem? = null
  private fun playShared(url: String, force: Boolean = false) {
    if(openingFull || isFinishing || isDestroyed || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return
    findViewById<ImageView>(R.id.ivMiniQuranArt)?.visibility = View.GONE
    val exo = SoundHelper.attach(InternalHlsTsEngine.obtainSharedPlayer(this)); if (!openingFull && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) OmigaViews05.show(exo, miniView)
    if (!force && PlayerSession.playingUrl == url && exo.playbackState != Player.STATE_IDLE && exo.playbackState != Player.STATE_ENDED) { exo.playWhenReady = true; return }
    PlayerSession.playingUrl = url; val (src, _) = InternalHlsTsEngine.createSmartSource(this, url, SecurityVault.getStreamFormatMode(this))
    exo.setMediaSource(src); exo.prepare(); exo.playWhenReady = true
  }

  private fun onPick(ch: StreamChannel, pos: Int) {
    if(mode==ContentMode.LIVE){chosen14=ch;omigaAutoPlayed=true}
    if (mode == ContentMode.MOVIES || mode == ContentMode.SERIES) { SecurityVault.saveVodHistory(this, ch); PlayerSession.selectedMediaItem = ch; startActivity(Intent(this, MediaDetailActivity::class.java)); overridePendingTransition(0, 0); return }
    PlayerSession.channelList = curList; PlayerSession.currentIndex = pos
    if (ch.surahNumber > 0 || previewId == ch.id) { goFull(pos); return }
    previewId = ch.id; haramIdx = 0; tvTitle.text = ch.name; tvTime.text = "الآن • ${ch.epgNow}"
    resolveMini09(ch)
  }

  private fun goFull(pos: Int) {
    select09++;pending09=null
    openingFull = true
    PlayerSession.currentIndex = pos
    startActivity(Intent(this, FullPlayerActivity::class.java).putExtra("omiga.content08",mode.toString()))
    overridePendingTransition(0, 0)
  }
  override fun onResume() {
    super.onResume()
    val returning05 = openingFull
    if(returning05 && mode==ContentMode.LIVE){
      val picked14=PlayerSession.channelList.getOrNull(PlayerSession.currentIndex)
      if(picked14!=null){chosen14=picked14;previewId=picked14.id;tvTitle.text=picked14.name}
    }
    openingFull = false
    ImmersiveHelper.applyLandscapeFullscreen(this)
    val exo = SoundHelper.attach(InternalHlsTsEngine.obtainSharedPlayer(this))
    exo.removeListener(errL); exo.addListener(errL)
    if (mode == ContentMode.LIVE || mode == ContentMode.QURAN) {
      OmigaViews05.show(exo, miniView)
      if (resumeItem05 != null && exo.currentMediaItem === resumeItem05) exo.playWhenReady = true
      if (returning05 && mode == ContentMode.LIVE && exo.playWhenReady &&
          exo.currentMediaItem != null && exo.playerError == null && exo.playbackState == Player.STATE_IDLE) {
        exo.seekToDefaultPosition()
        exo.prepare()
      }
    }
    resumeItem05 = null
    miniRetry05.start05(exo)
    pending09?.let{if(it.id==previewId)resolveMini09(it)}
    h.removeCallbacks(tick); h.post(tick)
  }
  override fun onPause() {
    select09++
    miniRetry05.stop05()
    h.removeCallbacks(tick)
    val p = PlayerSession.sharedPlayer
    p?.removeListener(errL)
    if (!openingFull && miniView.player === p) {
      resumeItem05 = if (p != null && p.playWhenReady && miniView.player === p) p.currentMediaItem else null
      OmigaViews05.leave(miniView)
      p?.pause()
    }
    super.onPause()
  }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MultiScreenActivity : AppCompatActivity() {
  private val players = arrayOfNulls<ExoPlayer>(4)
  private lateinit var slots: Array<FrameLayout>
  private lateinit var views: Array<PlayerView>
  private lateinit var labels: Array<TextView>
  private val slotTitles = arrayOf("شاشة 1", "شاشة 2", "شاشة 3", "شاشة 4")
  private var audioFocusSlot = 0
  private var lastCnt = 0

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    ImmersiveHelper.applyLandscapeFullscreen(this)
    setContentView(R.layout.activity_multiscreen)

    slots = arrayOf(findViewById(R.id.msSlot0), findViewById(R.id.msSlot1), findViewById(R.id.msSlot2), findViewById(R.id.msSlot3))
    views = arrayOf(findViewById(R.id.pvMs0), findViewById(R.id.pvMs1), findViewById(R.id.pvMs2), findViewById(R.id.pvMs3))
    labels = arrayOf(findViewById(R.id.tvMs0), findViewById(R.id.tvMs1), findViewById(R.id.tvMs2), findViewById(R.id.tvMs3))

    // بناء مشغل خفيف مخصص للـ Multi-Screen لتفادي استهلاك معالجات الأجهزة الضعيفة
    for (i in 0..3) {
      val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
        .setBufferDurationsMs(1500, 4000, 500, 1000)
        .build()

      val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(this).apply {
        setParameters(buildUponParameters().setMaxVideoSize(1280, 720))
      }

      val p = ExoPlayer.Builder(this)
        .setLoadControl(loadControl)
        .setTrackSelector(trackSelector)
        .build()

      p.volume = if (i == 0) 1f else 0f
      players[i] = p
      views[i].player = p

      slots[i].setOnFocusChangeListener { _, hasFocus ->
        if (hasFocus) switchAudioToSlot(i)
      }
      slots[i].setOnClickListener {
        switchAudioToSlot(i)
        openContentPickerForSlot(i)
      }
    }

    findViewById<Button>(R.id.btnMs2).setOnClickListener { applyLayoutCount(2) }
    findViewById<Button>(R.id.btnMs3).setOnClickListener { applyLayoutCount(3) }
    findViewById<Button>(R.id.btnMs4).setOnClickListener { applyLayoutCount(4) }
    findViewById<Button>(R.id.btnMsBack).setOnClickListener { finish() }

    val startCnt = intent.getIntExtra("screen_count", 4).coerceIn(2, 4)
    applyLayoutCount(startCnt)

    val initList = PlayerSession.channelList
    if (initList.isNotEmpty()) {
      for (i in 0 until startCnt) {
        val ch = initList[(PlayerSession.currentIndex + i) % initList.size]
        playStreamInSlot(i, ch)
      }
    }
    slots[0].requestFocus()
  }

  private fun playStreamInSlot(idx: Int, ch: StreamChannel) {
    if (idx !in 0..3) return
    lifecycleScope.launch {
      try {
        val targetUrl = IptvRepository.resolvePlayableUrl(ch)
        val p = players[idx] ?: return@launch
        labels[idx].text = "${if (audioFocusSlot == idx) "🔊" else "🔇"} ${ch.name}"
        p.setMediaItem(androidx.media3.common.MediaItem.fromUri(targetUrl))
        p.prepare()
        p.playWhenReady = true
      } catch (_: Exception) {}
    }
  }

  private fun switchAudioToSlot(idx: Int) {
    audioFocusSlot = idx
    for (i in 0..3) {
      players[i]?.volume = if (i == idx) 1f else 0f
      val currentName = labels[i].text.toString().replace("🔊", "").replace("🔇", "").trim()
      labels[i].text = "${if (i == idx) "🔊" else "🔇"} $currentName"
      labels[i].setTextColor(if (i == idx) Color.parseColor("#FFE885") else Color.WHITE)
    }
  }

  private fun applyLayoutCount(cnt: Int) {
    val target = cnt.coerceIn(2, 4)
    if (target == lastCnt) return
    lastCnt = target

    val rowTop = findViewById<android.widget.LinearLayout>(R.id.msRowTop)
    val rowBottom = findViewById<android.widget.LinearLayout>(R.id.msRowBottom)

    fun off(idx: Int) {
      players[idx]?.stop()
      slots[idx].visibility = View.GONE
      slots[idx].isFocusable = false
      slots[idx].isClickable = false
    }

    fun on(idx: Int) {
      slots[idx].visibility = View.VISIBLE
      slots[idx].isFocusable = true
      slots[idx].isClickable = true
      slots[idx].alpha = 1f
    }

    rowTop.removeAllViews()
    rowBottom.removeAllViews()

    val mp = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.MATCH_PARENT, 1f)
    for (i in 0..3) {
      (slots[i].parent as? android.view.ViewGroup)?.removeView(slots[i])
      slots[i].layoutParams = mp
    }

    when (target) {
      2 -> {
        on(0); on(1); off(2); off(3)
        rowTop.addView(slots[0]); rowTop.addView(slots[1])
        rowBottom.visibility = View.GONE
      }
      3 -> {
        on(0); on(1); on(2); off(3)
        rowTop.addView(slots[0]); rowTop.addView(slots[1])
        rowBottom.visibility = View.VISIBLE
        rowBottom.addView(android.widget.Space(this), android.widget.LinearLayout.LayoutParams(0, 1, 1f))
        rowBottom.addView(slots[2], android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.MATCH_PARENT, 2f))
        rowBottom.addView(android.widget.Space(this), android.widget.LinearLayout.LayoutParams(0, 1, 1f))
      }
      else -> {
        on(0); on(1); on(2); on(3)
        rowTop.addView(slots[0]); rowTop.addView(slots[1])
        rowBottom.visibility = View.VISIBLE
        rowBottom.addView(slots[2]); rowBottom.addView(slots[3])
      }
    }
  }

  private fun openContentPickerForSlot(slotIdx: Int) {
    NeoDialogs.showList(this, "📺 شاشة رقم ${slotIdx + 1}: اختر نوع المحتوى", arrayOf("📺 القنوات المباشرة (Live TV)", "🎬 مكتبة الأفلام (Movies)", "🎞️ مكتبة المسلسلات (Series)")) { typeIdx ->
      val pls = SecurityVault.getPlaylists(this)
      if (pls.isEmpty()) {
        Toast.makeText(this, "يرجى إضافة أو تفعيل اشتراك أولاً", Toast.LENGTH_SHORT).show()
        return@showList
      }
      val pl = pls[SecurityVault.getActiveIndex(this).coerceIn(0, pls.lastIndex)]
      val mode = when (typeIdx) {
        1 -> ContentMode.MOVIES
        2 -> ContentMode.SERIES
        else -> ContentMode.LIVE
      }

      val loadingToast = Toast.makeText(this, "⏳ جاري جلب قائمة ${mode.name}...", Toast.LENGTH_SHORT)
      loadingToast.show()

      lifecycleScope.launch {
        val all = IptvRepository.fetchStreams(pl, mode)
        if (all.isEmpty()) {
          Toast.makeText(this@MultiScreenActivity, "لا توجد عناصر متوفرة في هذا القسم", Toast.LENGTH_SHORT).show()
          return@launch
        }

        val groups = withContext(Dispatchers.Default) {
          all.map { it.groupName.ifBlank { "General" } }.distinct()
        }

        NeoDialogs.showList(this@MultiScreenActivity, "📂 اختر الباقة (${groups.size} باقة)", groups.toTypedArray()) { gIdx ->
          val chosenGrp = groups.getOrNull(gIdx) ?: return@showList
          val channelsInGroup = all.filter { it.groupName == chosenGrp || (chosenGrp == "General" && it.groupName.isBlank()) }
          val channelNames = channelsInGroup.map { it.name }.take(300).toTypedArray()

          NeoDialogs.showList(this@MultiScreenActivity, "▶️ اختر القناة/المحتوى للتشغيل", channelNames) { chIdx ->
            val selected = channelsInGroup.getOrNull(chIdx) ?: return@showList
            playStreamInSlot(slotIdx, selected)
          }
        }
      }
    }
  }

  override fun finish() {
    super.finish()
    try {
      overridePendingTransition(R.anim.cinematic_pop_enter, R.anim.cinematic_pop_exit)
    } catch (_: Exception) {}
  }

  override fun onDestroy() {
    super.onDestroy()
    for (p in players) {
      try {
        p?.stop()
        p?.release()
      } catch (_: Exception) {}
    }
  }
}
class MediaDetailActivity : AppCompatActivity() {
  override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean { SoundHelper.onKey(event); return super.dispatchKeyEvent(event) }
  override fun startActivity(intent: android.content.Intent?, options: android.os.Bundle?) { SoundHelper.transition(); super.startActivity(intent, options) }

  private var currentSeasonEps: List<EpisodeUiItem> = emptyList()
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this); ImmersiveHelper.applyLandscapeFullscreen(this); setContentView(R.layout.activity_media_detail)
    val item = PlayerSession.selectedMediaItem ?: run { finish(); return }
    val ivBg = findViewById<ImageView>(R.id.ivDetailBackdrop); val tvTitle = findViewById<TextView>(R.id.tvDetailTitle)
    val tvTag = findViewById<TextView>(R.id.tvDetailTag); val tvGenre = findViewById<TextView>(R.id.tvDetailGenre)
    val tvRating = findViewById<TextView>(R.id.tvDetailRating); val tvPlot = findViewById<TextView>(R.id.tvDetailPlot)
    val rvSeasons = findViewById<RecyclerView>(R.id.rvSeasons); val rvEpisodes = findViewById<RecyclerView>(R.id.rvEpisodes)
    rvSeasons.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
    rvEpisodes.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
    tvTitle.text = item.name.uppercase()
    if (item.logo.isNotEmpty()) Glide.with(this).load(item.logo).format(DecodeFormat.PREFER_ARGB_8888).into(ivBg)
    findViewById<Button>(R.id.btnDetailBack).setOnClickListener { finish() }

    lifecycleScope.launch {
      val meta = IptvRepository.fetchMediaDetails(item)
      tvPlot.text = meta.plot; tvGenre.text = meta.genre; tvRating.text = meta.rating
      val bgs = if (meta.backdrop.isNotEmpty()) listOf(meta.backdrop) else emptyList()
      if (meta.backdrop.isNotEmpty()) Glide.with(this@MediaDetailActivity).load(meta.backdrop).format(DecodeFormat.PREFER_ARGB_8888).override(1920, 1080).into(ivBg)
      val epAdapter = EpisodeCardAdapter(emptyList(), item.logo, bgs) { launchEp(item, it) }
      rvEpisodes.adapter = epAdapter
      findViewById<Button>(R.id.btnDetailPlayMain).setOnClickListener { if (currentSeasonEps.isNotEmpty()) launchEp(item, 0) }
      if (!item.isSeriesItem) {
        tvTag.text = "MOVIE 4K"; rvSeasons.visibility = View.GONE
        currentSeasonEps = meta.seasons.values.firstOrNull() ?: listOf(EpisodeUiItem("1", 1, item.name, item.logo, item.streamUrl))
        epAdapter.submit(currentSeasonEps)
      } else {
        val sKeys = meta.seasons.keys.toList(); tvTag.text = "Seasons: ${sKeys.size}"
        if (sKeys.isNotEmpty()) {
          currentSeasonEps = meta.seasons[sKeys.first()] ?: emptyList(); epAdapter.submit(currentSeasonEps)
          rvSeasons.adapter = SeasonTabAdapter(sKeys) { s -> tvTag.text = "Season $s"; currentSeasonEps = meta.seasons[s] ?: emptyList(); epAdapter.submit(currentSeasonEps) }
        }
      }
    }
  }
  private fun launchEp(base: StreamChannel, idx: Int) {
    if(idx !in currentSeasonEps.indices || isFinishing)return
    val clicked14=android.os.SystemClock.elapsedRealtime()
    PlayerSession.playingUrl = ""
    PlayerSession.channelList = currentSeasonEps.mapIndexed { i, ep -> base.copy(id = "ep_$i", num = ep.epNum, name = "${base.name} • S${ep.season}E${String.format("%02d", ep.epNum)} - ${ep.title}", streamUrl = ep.url, isSeriesItem = false) }
    PlayerSession.currentIndex = idx
    Opening14.start(PlayerSession.channelList[idx],lifecycleScope)
    startActivity(Intent(this, FullPlayerActivity::class.java)
      .putExtra("omiga.start14",clicked14)
      .putExtra("omiga.content08",if(base.isSeriesItem)"SERIES" else "MOVIES")); overridePendingTransition(0, 0)
  }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class FullPlayerActivity : AppCompatActivity() {
  private var own09:ExoPlayer?=null
  private var ownUrl09=""
  private var playing09:String
    get()=if(own09!=null)ownUrl09 else PlayerSession.playingUrl
    set(value){if(own09!=null)ownUrl09=value else PlayerSession.playingUrl=value}
  private fun player09():ExoPlayer {
    val ch=PlayerSession.channelList.getOrNull(PlayerSession.currentIndex)
    val kind09=intent.getStringExtra("omiga.content08").orEmpty()
    if(ch!=null && !standaloneHaram06 && ch.surahNumber==0 && kind09!="LIVE" && kind09!="QURAN" && !ch.id.startsWith("q_")){
      val lw=ch.streamUrl.lowercase()
      if(kind09=="MOVIES" || kind09=="SERIES" || (ch.surahNumber > 0 || lw.endsWith(".mp4") || lw.endsWith(".mkv") || lw.endsWith(".avi") || lw.contains("/movie/") || lw.contains("/series/") || ch.epgNow.contains("VOD", true))){
        PlayerSession.sharedPlayer?.let { it.pause();it.stop();it.clearMediaItems() }
        PlayerSession.playingUrl="";ownUrl09=""
        val fresh09=InternalHlsTsEngine.build4kPlayer(this,false)
        own09=fresh09
        return fresh09
      }
    }
    return InternalHlsTsEngine.obtainSharedPlayer(this)
  }
  private var cinema08:Cinema08?=null
  private var indicator14:android.widget.ProgressBar?=null
  private var began14=0L
  private var ready14=0L
  private var armed14=false
  private var urlTime14=0L
  private fun clearLoad14(){
    armed14=false
    indicator14?.let{(it.parent as? android.view.ViewGroup)?.removeView(it)}
    indicator14=null
  }
  private fun startLoad14(){
    clearLoad14()
    val now14=android.os.SystemClock.elapsedRealtime()
    val launch14=intent.getLongExtra("omiga.start14",0L)
    intent.removeExtra("omiga.start14")
    began14=if(launch14 in 1L..now14 && now14-launch14<120000L)launch14 else now14
    val ring14=android.widget.ProgressBar(this).apply{
      isIndeterminate=true;isFocusable=false;isClickable=false
      indeterminateTintList=android.content.res.ColorStateList.valueOf(0xffffd454.toInt())
      contentDescription="جارٍ تشغيل الفيديو"
    }
    indicator14=ring14
    val d14=(resources.displayMetrics.density*34f).toInt()
    val holder14=findViewById<android.widget.FrameLayout>(android.R.id.content)
    holder14.addView(ring14,android.widget.FrameLayout.LayoutParams(d14,d14,android.view.Gravity.CENTER))
  }
  private fun frame14(){
    if(!armed14 || cinema08==null || isFinishing || isDestroyed)return
    clearLoad14()
    val frame14=android.os.SystemClock.elapsedRealtime()
    android.widget.Toast.makeText(this,"VOD  ${(frame14-began14)/100/10.0}s   URL ${urlTime14/100/10.0}s   Video ${(frame14-ready14)/100/10.0}s",android.widget.Toast.LENGTH_SHORT).show()
  }

  private var request08=0L
  override fun dispatchKeyEvent(event:android.view.KeyEvent):Boolean {
    if(cinema08?.key(event)==true)return true
    return super.dispatchKeyEvent(event)
  }
  private fun stopCinema08(){
    clearLoad14()
    request08++
    cinema08?.close();cinema08=null
  }

  private var player: ExoPlayer? = null
  private lateinit var pv: PlayerView; private lateinit var hud: RelativeLayout; private lateinit var quranBox: View
  private lateinit var liveOsdBar: View; private lateinit var netflixOsdBox: View
  private lateinit var ivMushafPage: ImageView; private lateinit var tvMushafBadge: TextView
  private lateinit var tvQuranTitle: TextView; private lateinit var tvQuranSub: TextView; private lateinit var tvQuranAyah: TextView
  private lateinit var leftDrawer: View; private lateinit var rvLeftQuick: RecyclerView; private lateinit var tvDrawerTitle: TextView
  private lateinit var tvGrp: TextView; private lateinit var tvClk: TextView; private lateinit var tvCh: TextView; private lateinit var tvBadge: TextView
  private lateinit var tvPos: TextView; private lateinit var tvDur: TextView; private lateinit var sbSeek: SeekBar; private lateinit var btnPlayPause: Button
  private var surahAyahs: List<AyahPageItem> = emptyList()
  private var displayedPage = -1; private var haramIdx = 0; private var isVodOrSurah = false
  private val hh = Handler(Looper.getMainLooper())
  private val hideRun = Runnable { hud.visibility = View.GONE }
  private val hideDrawerRun = Runnable { leftDrawer.visibility = View.GONE }
  private val modes = listOf(AspectRatioFrameLayout.RESIZE_MODE_FILL, AspectRatioFrameLayout.RESIZE_MODE_ZOOM, AspectRatioFrameLayout.RESIZE_MODE_FIT)
  private var mIdx = 2; private var fallbackTried = false; private var curUrl = ""

  private val progRun = object : Runnable {
    override fun run() {
      val p = player
      if (p != null) {
        val dur = p.duration; val pos = p.currentPosition.coerceAtLeast(0L)
        if (dur > 0 && dur != C.TIME_UNSET) {
          if (hud.visibility == View.VISIBLE) {
            tvPos.text = fmt(pos); tvDur.text = fmt(dur)
            sbSeek.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
            sbSeek.secondaryProgress = ((p.bufferedPosition * 1000L) / dur).toInt().coerceIn(0, 1000)
          }
          if (quranBox.visibility == View.VISIBLE && surahAyahs.isNotEmpty()) {
            val it = surahAyahs[((pos.toDouble() / dur.toDouble()) * surahAyahs.size).toInt().coerceIn(0, surahAyahs.lastIndex)]
            tvQuranAyah.text = TajweedFormatter.colorizeAyah(it.text)
            if (it.page != displayedPage) {
              displayedPage = it.page; tvMushafBadge.text = "📖 مصحف التجويد الملون • صفحة $displayedPage"
              Glide.with(this@FullPlayerActivity).load(QuranLibrary.getMushafPageImageUrl(displayedPage)).format(DecodeFormat.PREFER_ARGB_8888).override(Target.SIZE_ORIGINAL).into(ivMushafPage)
            }
          }
        }
        if (hud.visibility == View.VISIBLE) btnPlayPause.text = if (p.isPlaying) "⏸" else "▶"
      }
      cinema08?.tick()
      hh.postDelayed(this, 1000L)
    }
  }

  private val errL = object : Player.Listener {
    override fun onRenderedFirstFrame(){frame14()}
    override fun onTimelineChanged(timeline:androidx.media3.common.Timeline, reason:Int){
      if(armed14)cinema08?.resumeEarly14()
    }
    override fun onPlayerError(error: PlaybackException) {
      if(cinema08!=null && (fallbackTried || curUrl.isEmpty())){
        clearLoad14()
        android.widget.Toast.makeText(this@FullPlayerActivity,"تعذّر التشغيل • ${error.errorCode}",android.widget.Toast.LENGTH_SHORT).show()
      }
      val cur = PlayerSession.channelList.getOrNull(PlayerSession.currentIndex)
      if ((cur?.id == "q_makkah" || cur?.id == "quran_makkah_live") && haramIdx + 1 < QuranLibrary.MAKKAH_URLS.size) { curUrl = QuranLibrary.MAKKAH_URLS[++haramIdx]; loadExo(curUrl, 2, true); return }
      if ((cur?.id == "q_madinah" || cur?.id == "sunnah_madinah_live") && haramIdx + 1 < QuranLibrary.MADINAH_URLS.size) { curUrl = QuranLibrary.MADINAH_URLS[++haramIdx]; loadExo(curUrl, 2, true); return }
      if (!isVodOrSurah && (retryable05(error) || error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)) return
      if (!fallbackTried && curUrl.isNotEmpty()) {
        fallbackTried = true
        if (curUrl.endsWith(".mp4")) { curUrl = curUrl.removeSuffix(".mp4") + ".mkv"; loadExo(curUrl, 0, true) }
        else loadExo(curUrl, if (curUrl.endsWith(".ts")) 2 else 1, true)
      }
    }
  }

  private fun fmt(ms: Long): String { val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; val sc = s % 60; return if (h > 0) String.format("%02d:%02d:%02d", h, m, sc) else String.format("%02d:%02d", m, sc) }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); ImmersiveHelper.applyLandscapeFullscreen(this); setContentView(R.layout.activity_full_player)
    pv = findViewById(R.id.fullPlayerView); pv.keepScreenOn = true; hud = findViewById(R.id.hudOverlay); quranBox = findViewById(R.id.quranVisualBox)
    liveOsdBar = findViewById(R.id.liveOsdBar); netflixOsdBox = findViewById(R.id.netflixOsdBox)
    ivMushafPage = findViewById(R.id.ivMushafPage); tvMushafBadge = findViewById(R.id.tvMushafPageBadge)
    tvQuranTitle = findViewById(R.id.tvQuranSurahHeader); tvQuranSub = findViewById(R.id.tvQuranReciterSub); tvQuranAyah = findViewById(R.id.tvQuranAyahLive)
    leftDrawer = findViewById(R.id.leftChannelDrawer); rvLeftQuick = findViewById(R.id.rvLeftQuickChannels); tvDrawerTitle = findViewById(R.id.tvDrawerGroupTitle)
    rvLeftQuick.layoutManager = LinearLayoutManager(this)
    tvGrp = findViewById(R.id.tvHudGroup); tvClk = findViewById(R.id.tvHudClock); tvCh = findViewById(R.id.tvHudChannelName); tvBadge = findViewById(R.id.tvEngineBadge)
    val ivHudLogo = findViewById<ImageView>(R.id.ivHudChannelLogo)
    val tvHudNum = findViewById<TextView>(R.id.tvHudChNumber)
    val tvEpgNow = findViewById<TextView>(R.id.tvHudEpgNow)
    val tvEpgNext = findViewById<TextView>(R.id.tvHudEpgNext)
    val pbEpg = findViewById<ProgressBar>(R.id.pbHudEpgTimeline)
    val btnLiveFav = findViewById<Button>(R.id.btnLiveFavToggle)
    btnLiveFav?.setOnClickListener {
      val l = PlayerSession.channelList
      val cur = l.getOrNull(PlayerSession.currentIndex) ?: return@setOnClickListener
      val isFav = SecurityVault.toggleFavorite(this, cur.streamUrl)
      btnLiveFav.text = if (isFav) "★ بالمفضلة" else "⭐ المفضلة"
      Toast.makeText(this, if (isFav) "⭐ أضيفت للمفضلة" else "أزيلت من المفضلة", Toast.LENGTH_SHORT).show()
    }
    tvPos = findViewById(R.id.tvCurPos); tvDur = findViewById(R.id.tvTotalDur); sbSeek = findViewById(R.id.sbVodSeek); btnPlayPause = findViewById(R.id.btnHudPlayPause)

    pv.setOnClickListener { if (leftDrawer.visibility == View.VISIBLE) leftDrawer.visibility = View.GONE else toggleHud() }
    quranBox.setOnClickListener { toggleHud() }
    val cycleAsp: (View) -> Unit = { mIdx = (mIdx + 1) % modes.size; pv.resizeMode = modes[mIdx]; showHud() }

    findViewById<Button>(R.id.btnTopBack).setOnClickListener { finish() }
    findViewById<Button>(R.id.btnHudGuide).setOnClickListener { finish() }
    findViewById<Button>(R.id.btnLiveAspect).setOnClickListener(cycleAsp)
    findViewById<Button>(R.id.btnLivePrevCh).setOnClickListener { val l = PlayerSession.channelList; if (l.isNotEmpty()) { PlayerSession.currentIndex = (PlayerSession.currentIndex - 1 + l.size) % l.size; playCur(true) } }
    findViewById<Button>(R.id.btnLiveNextCh).setOnClickListener { val l = PlayerSession.channelList; if (l.isNotEmpty()) { PlayerSession.currentIndex = (PlayerSession.currentIndex + 1) % l.size; playCur(true) } }
    findViewById<Button>(R.id.btnHudEngine).setOnClickListener { val nf = (SecurityVault.getStreamFormatMode(this) + 1) % 3; SecurityVault.setStreamFormatMode(this, nf); if (curUrl.isNotEmpty()) loadExo(curUrl, nf, true); showHud() }

    btnPlayPause.setOnClickListener { player?.let { if (it.isPlaying) it.pause() else it.play(); showHud() } }
    findViewById<Button>(R.id.btnHudRew).setOnClickListener { seekBy(-15000L) }
    findViewById<Button>(R.id.btnHudFwd).setOnClickListener { seekBy(15000L) }
    findViewById<Button>(R.id.btnHudAspect).setOnClickListener(cycleAsp)
    findViewById<Button>(R.id.btnHudNextEp).setOnClickListener { val l = PlayerSession.channelList; if (l.isNotEmpty()) { PlayerSession.currentIndex = (PlayerSession.currentIndex + 1) % l.size; playCur(true) } }
    findViewById<Button>(R.id.btnHudSubs).setOnClickListener { showSubs() }
    findViewById<Button>(R.id.btnHudAudio).setOnClickListener { showAudio() }

    sbSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
      override fun onProgressChanged(s: SeekBar?, pr: Int, u: Boolean) { if (u) player?.let { p -> if (p.duration > 0 && p.duration != C.TIME_UNSET) { p.seekTo((p.duration * pr) / 1000L); showHud() } } }
      override fun onStartTrackingTouch(s: SeekBar?) { hh.removeCallbacks(hideRun) }
      override fun onStopTrackingTouch(s: SeekBar?) { showHud() }
    })
  }

  private fun openLeftDrawer() {
    val all = PlayerSession.allFetchedChannels.ifEmpty { PlayerSession.channelList }; if (all.isEmpty()) return
    hud.visibility = View.GONE
    val rvGrp = findViewById<RecyclerView>(R.id.rvLeftQuickGroups)
    if (rvGrp.layoutManager == null) rvGrp.layoutManager = LinearLayoutManager(this)
    val cnt = LinkedHashMap<String, Int>(); all.forEach { cnt[it.groupName] = (cnt[it.groupName] ?: 0) + 1 }
    val groups = mutableListOf(CategoryGroup("all", "All", all.size)); cnt.forEach { (k, v) -> groups.add(CategoryGroup(k, k, v)) }

    fun bindCh(list: List<StreamChannel>, title: String) {
      tvDrawerTitle.text = "📺 $title"
      val qa = ChannelEpgAdapter(list, { ch, _ -> PlayerSession.channelList = list; PlayerSession.currentIndex = list.indexOfFirst { it.id == ch.id && it.streamUrl == ch.streamUrl }.coerceAtLeast(0); leftDrawer.visibility = View.GONE; playCur(true) }, { SecurityVault.toggleFavorite(this, it.streamUrl) })
      val aIdx = list.indexOfFirst { it.streamUrl == PlayerSession.playingUrl }
      qa.submit(list, aIdx); rvLeftQuick.adapter = qa; if (aIdx >= 0) rvLeftQuick.scrollToPosition(aIdx)
    }
    rvGrp.adapter = GroupAdapter(groups) { g -> bindCh(if (g.name == "All") all else all.filter { it.groupName == g.name }, g.name) }
    bindCh(PlayerSession.channelList.ifEmpty { all }, PlayerSession.channelList.getOrNull(PlayerSession.currentIndex)?.groupName ?: "All")
    leftDrawer.setBackgroundColor(Color.TRANSPARENT); leftDrawer.visibility = View.VISIBLE; rvLeftQuick.post { rvLeftQuick.requestFocus() }
    hh.removeCallbacks(hideDrawerRun); hh.postDelayed(hideDrawerRun, 10000L)
  }

  private fun showAudio() {
    val p = player ?: return; val groups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    val opts = groups.mapIndexed { i, g -> val f = g.getTrackFormat(0); "🔊 مسار ${i + 1}: ${f.label ?: f.language ?: "Audio"}" }.toMutableList()
    if (opts.isEmpty()) opts.add("🔊 الصوت الأصلي (Original)")
    NeoDialogs.showList(this, "🔊 مسار الصوت (FR / EN / AR)", opts.toTypedArray()) { w ->
      if (w < groups.size) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(groups[w].mediaTrackGroup, 0)).build()
    }
  }

  private fun showSubs() {
    val p = player ?: return; val groups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
    val opts = mutableListOf("🚫 إيقاف الترجمة", "🇸🇦 العربية", "🇫🇷 الفرنسية", "🇬🇧 الإنجليزية")
    groups.forEachIndexed { i, g -> opts.add("💬 مدمج ${i + 1}: ${g.getTrackFormat(0).language ?: "Sub"}") }
    NeoDialogs.showList(this, "💬 الترجمة (Subtitles)", opts.toTypedArray()) { w ->
      if (w == 0) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
      else if (w in 1..3) {
        val code = arrayOf("", "ar", "fr", "en")[w]; val lbl = opts[w]
        val curTitle = PlayerSession.channelList.getOrNull(PlayerSession.currentIndex)?.name ?: ""
        lifecycleScope.launch {
          val generation08=request08
        val sf = IptvRepository.downloadRealSubtitle(this@FullPlayerActivity, curTitle, code)
        if(generation08!=request08 || isFinishing || isDestroyed)return@launch
          val pos = p.currentPosition
          p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setPreferredTextLanguage(code).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
          if (sf != null) {
            val sc = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(sf)).setMimeType(if (sf.name.endsWith(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP).setLanguage(code).setLabel(lbl).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            val resume08=p.playWhenReady; p.setMediaItem(MediaItem.Builder().setUri(curUrl).setSubtitleConfigurations(listOf(sc)).build(), pos); p.prepare(); p.playWhenReady = resume08
          }
        }
      } else { val g = groups[w - 4]; p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0)).build() }
    }
  }

  private fun seekBy(d: Long) { player?.let { p -> if (p.duration > 0 && p.duration != C.TIME_UNSET) p.seekTo((p.currentPosition + d).coerceIn(0L, p.duration)) }; showHud() }

  // OMIGA_QURAN_06: a standalone stream has no mini-view to return to.
  private val standaloneHaram06: Boolean by lazy {
    intent.getBooleanExtra("com.omiga.proplayer.STANDALONE_HARAM_LIVE", false)
  }
  private var quality07: androidx.media3.common.TrackSelectionParameters? = null
  private var showingHaram06 = false
  private fun closeHaram06() {
    if (!standaloneHaram06) return
    showingHaram06 = false
    val active = player ?: return
    // Never interrupt a new owner after the shared player was handed off.
    if (PlayerSession.sharedPlayer === active && pv.player === active) {
      quality07?.let { active.trackSelectionParameters = it }
      quality07 = null
      active.pause()
      active.stop()
      active.clearMediaItems()
      PlayerSession.playingUrl = ""
    }
    player = null
  }

  private val fullRetry05 = OmigaRetry05 { p ->
    !isVodOrSurah && !isFinishing && pv.player === p && PlayerSession.sharedPlayer === p
  }
  private fun loadExo(url: String, fmt: Int, force: Boolean) {
    if (standaloneHaram06 && (!showingHaram06 || isFinishing || isDestroyed)) return
    val exo = player ?: return
    if (!force && playing09 == url && exo.playbackState != Player.STATE_IDLE && exo.playbackState != Player.STATE_ENDED) { tvBadge.text = "4K LIVE"; exo.playWhenReady = true; return }
    playing09 = url; val (src, badge) = InternalHlsTsEngine.createSmartSource(this, url, fmt)
    tvBadge.text = badge; exo.setMediaSource(src); exo.prepare(); exo.playWhenReady = true
  }

  private fun playCur(force: Boolean) {
    stopCinema08()
    val l = PlayerSession.channelList; if (l.isEmpty()) { finish(); return }
    val ch = l[PlayerSession.currentIndex.coerceIn(0, l.lastIndex)]
    fallbackTried = false; haramIdx = 0; tvGrp.text = ch.groupName; tvCh.text = ch.name
    findViewById<ImageView>(R.id.ivHudChannelLogo)?.let { iv ->
      val isQ = ch.surahNumber > 0 || ch.id.startsWith("q_")
      if (!isQ && ch.logo.isNotBlank()) {
        Glide.with(this).load(ch.logo).override(120, 80).placeholder(R.drawable.custom_logo).into(iv)
      } else {
        iv.setImageResource(if (isQ) R.drawable.quran_custom_logo else R.drawable.custom_logo)
      }
    }
    findViewById<TextView>(R.id.tvHudChNumber)?.let { numV ->
      numV.visibility = if (SecurityVault.showChNums(this)) View.VISIBLE else View.GONE
      numV.text = "${ch.num}"
    }
    findViewById<TextView>(R.id.tvHudEpgNow)?.let { en ->
      en.text = if (ch.epgNow.isNotBlank()) "▶ ${ch.epgNow}" else "▶ ${ch.name}"
    }
    findViewById<TextView>(R.id.tvHudEpgNext)?.let { enx ->
      if (ch.epgNext.isNotBlank()) {
        enx.visibility = View.VISIBLE
        enx.text = "التالي: ${ch.epgNext}"
      } else {
        enx.visibility = View.GONE
      }
    }
    findViewById<Button>(R.id.btnLiveFavToggle)?.let { bf ->
      val isF = SecurityVault.getFavorites(this).contains(ch.streamUrl)
      bf.text = if (isF) "★ بالمفضلة" else "⭐ المفضلة"
    }
    val lw = ch.streamUrl.lowercase()
    isVodOrSurah = ch.surahNumber > 0 || lw.endsWith(".mp4") || lw.endsWith(".mkv") || lw.endsWith(".avi") || lw.contains("/movie/") || lw.contains("/series/") || ch.epgNow.contains("VOD", true)
    val serial08=request08
    val kind08=intent.getStringExtra("omiga.content08").orEmpty()
    val movie08=kind08=="MOVIES" || kind08=="SERIES"
    if(movie08 && ch.surahNumber==0 && !standaloneHaram06)isVodOrSurah=true
    val cinemaMode08=isVodOrSurah && ch.surahNumber==0 && !standaloneHaram06 && kind08!="LIVE" && kind08!="QURAN" && !ch.id.startsWith("q_")
    if(cinemaMode08){
      val engine08=player ?: return
      startLoad14()
      hh.removeCallbacks(hideRun);hud.visibility=View.GONE;leftDrawer.visibility=View.GONE
      val epPattern08=Regex("""(?i)(?:s\s*\d+\s*[-. ]*e\s*\d+|episode\s*\d+|الحلقة\s*[0-9٠-٩]+|\bep\.?\s*\d+)""")
      val series08=kind08=="SERIES" || lw.contains("/series/") || epPattern08.containsMatchIn(ch.name)
      val queue08=if(series08 && l.size in 2..3000 && l.all{it.surahNumber==0 && it.streamUrl.isNotBlank() &&
        (it.streamUrl.contains("/series/",true) || epPattern08.containsMatchIn(it.name) || (kind08=="SERIES" && !it.isSeriesItem))}) l.map{it.name} else emptyList()
      val cur08=PlayerSession.currentIndex
      val identity08=listOf(ch.playlist?.id.orEmpty(),ch.id,ch.name,ch.streamUrl.substringBefore('?')).joinToString("\u0000")
      cinema08=Cinema08(this,pv,engine08,ch.name,identity08,queue08,cur08,{i->
        if(request08==serial08 && PlayerSession.channelList===l && i in queue08.indices && i in l.indices && !isFinishing){
          PlayerSession.currentIndex=i;playCur(true)
        }
      },{showSubs()})
    }
    liveOsdBar.visibility = if (isVodOrSurah) View.GONE else View.VISIBLE
    netflixOsdBox.visibility = if (isVodOrSurah) View.VISIBLE else View.GONE

    if (ch.surahNumber > 0) {
      quranBox.visibility = View.VISIBLE; tvQuranTitle.text = ch.name.substringBefore(" ("); tvQuranSub.text = "${ch.groupName} • مصحف التجويد الملون"
      val spg = QuranLibrary.SURAH_START_PAGE[(ch.surahNumber - 1).coerceIn(0, 113)]; displayedPage = spg
      tvMushafBadge.text = "📖 أحمر: مد | أخضر: غنة | أزرق: قلقلة • صفحة $spg"
      Glide.with(this).load(QuranLibrary.getMushafPageImageUrl(spg)).format(DecodeFormat.PREFER_ARGB_8888).override(Target.SIZE_ORIGINAL).into(ivMushafPage)
      tvQuranAyah.text = TajweedFormatter.colorizeAyah("بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ ﴿1﴾")
      surahAyahs = emptyList(); lifecycleScope.launch { surahAyahs = IptvRepository.fetchSurahAyahsWithPages(ch.surahNumber) }
    } else quranBox.visibility = View.GONE

    showHud()
    lifecycleScope.launch {
      val linkStart14=android.os.SystemClock.elapsedRealtime()
      val pair14=try{if(cinema08!=null)Opening14.take(ch) else IptvRepository.resolveStart14(ch)}
        catch(cancel14:kotlinx.coroutines.CancellationException){throw cancel14}
        catch(_:Exception){
          if(serial08==request08 && !isFinishing && !isDestroyed){
            clearLoad14();android.widget.Toast.makeText(this@FullPlayerActivity,"تعذّر تحضير الرابط",android.widget.Toast.LENGTH_SHORT).show()
          }
          return@launch
        }
      val resolved08=pair14.first
      if(serial08!=request08 || isFinishing || isDestroyed)return@launch
      curUrl=resolved08
      IptvRepository.accept14(pair14.second)
      if(cinema08!=null){
        ready14=android.os.SystemClock.elapsedRealtime();urlTime14=ready14-linkStart14;armed14=true
        if(curUrl.isBlank()){
          clearLoad14();android.widget.Toast.makeText(this@FullPlayerActivity,"تعذّر الحصول على رابط التشغيل",android.widget.Toast.LENGTH_SHORT).show();return@launch
        }
      }
      val format = if (ch.id in setOf("q_makkah", "q_madinah", "quran_makkah_live", "sunnah_madinah_live")) 2 else SecurityVault.getStreamFormatMode(this@FullPlayerActivity)
      loadExo(curUrl, format, force)
      cinema08?.ready()
    }
  }

  private fun toggleHud() { cinema08?.let { it.tap(); return }; if (hud.visibility == View.VISIBLE) hud.visibility = View.GONE else showHud() }
  private fun showHud() {
    cinema08?.let { hud.visibility=View.GONE;it.show();return }
    tvClk.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()); hud.visibility = View.VISIBLE
    if (isVodOrSurah) btnPlayPause.requestFocus() else findViewById<Button>(R.id.btnLiveNextCh).requestFocus()
    hh.removeCallbacks(hideRun); hh.postDelayed(hideRun, 5000L)
  }

  override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
    val l = PlayerSession.channelList
    if (leftDrawer.visibility == View.VISIBLE) { if (keyCode == KeyEvent.KEYCODE_BACK) { leftDrawer.visibility = View.GONE; return true }; return super.onKeyDown(keyCode, event) }
    when (keyCode) {
      KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
        if (isVodOrSurah && quranBox.visibility != View.VISIBLE) { seekBy(-15000L); return true }
        else if (hud.visibility != View.VISIBLE) { openLeftDrawer(); return true }
      }
      KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
        if (isVodOrSurah && quranBox.visibility != View.VISIBLE) { seekBy(15000L); return true }
      }
      KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MENU -> if (hud.visibility != View.VISIBLE) { showHud(); return true }
      KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> if (hud.visibility != View.VISIBLE && l.isNotEmpty()) { PlayerSession.currentIndex = (PlayerSession.currentIndex - 1 + l.size) % l.size; playCur(true); return true }
      KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> if (hud.visibility != View.VISIBLE && l.isNotEmpty()) { PlayerSession.currentIndex = (PlayerSession.currentIndex + 1) % l.size; playCur(true); return true }
    }
    return super.onKeyDown(keyCode, event)
  }

  override fun onStart() { super.onStart(); showingHaram06 = standaloneHaram06; player = SoundHelper.attach(player09()).also { it.removeListener(errL); it.addListener(errL); if(own09===it)pv.player=it else OmigaViews05.show(it, pv)
      if (standaloneHaram06) {
        quality07 = it.trackSelectionParameters
        it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setMinVideoSize(1280,720).build()
      }
      fullRetry05.start05(it) }; playCur(false); hh.post(progRun) }
  override fun onStop() { stopCinema08(); super.onStop(); hh.removeCallbacks(hideRun); hh.removeCallbacks(hideDrawerRun); hh.removeCallbacks(progRun); fullRetry05.stop05(); player?.removeListener(errL); closeHaram06(); OmigaViews05.leave(pv); val private09=own09
    if(private09!=null){
      private09.pause();private09.release();own09=null;ownUrl09="";player=null
    }else if (!standaloneHaram06 && isVodOrSurah && player===PlayerSession.sharedPlayer) { player?.pause(); PlayerSession.playingUrl = "" } }
}

// OMIGA_PLAYER_05. All calls come from the main looper. Never hold an Activity globally.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private object OmigaViews05 {
  private var previous: java.lang.ref.WeakReference<androidx.media3.ui.PlayerView>? = null
  fun show(p: Player, target: androidx.media3.ui.PlayerView) {
    val from = previous?.get()?.takeIf { it.player === p }
    if (from !== target) androidx.media3.ui.PlayerView.switchTargetView(p, from, target)
    else if (target.player !== p) target.player = p
    previous = java.lang.ref.WeakReference(target)
  }
  fun leave(view: androidx.media3.ui.PlayerView) {
    if (previous?.get() === view) previous = null
    view.player = null
  }
}

private fun retryable05(error: PlaybackException): Boolean {
  if (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) {
    val code = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
    return code == 408 || code == 500 || code == 502 || code == 503 || code == 504
  }
  return when (error.errorCode) {
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    PlaybackException.ERROR_CODE_TIMEOUT,
    PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> true
    else -> false
  }
}

// Observe only the current media item. Never queue a previous channel's URL.
private class OmigaRetry05(private val enabled: (Player) -> Boolean) : Runnable {
  private val queue = android.os.Handler(android.os.Looper.getMainLooper())
  private var player05: Player? = null
  private var item05: androidx.media3.common.MediaItem? = null
  private val waits = longArrayOf(1000L, 2000L, 4000L, 8000L, 16000L)
  private var attempts = 0
  private var failedAt = -1L
  private var bufferingAt = -1L
  private var stableAt = -1L
  private fun reset05() {
    attempts = 0; failedAt = -1L; bufferingAt = -1L; stableAt = -1L
  }
  fun stop05() {
    queue.removeCallbacks(this); player05 = null; item05 = null; reset05()
  }
  fun start05(p: Player) {
    stop05(); player05 = p; queue.postDelayed(this, 500L)
  }
  override fun run() {
    val p = player05 ?: return
    if (enabled(p) && p.playWhenReady && p.currentMediaItem != null) {
      val item = p.currentMediaItem
      if (item05 !== item) { item05 = item; reset05() }
      val now = android.os.SystemClock.elapsedRealtime()
      val state = p.playbackState
      if (state == Player.STATE_READY && p.isPlaying) {
        failedAt = -1L; bufferingAt = -1L
        if (stableAt < 0L) stableAt = now
        if (now - stableAt >= 15000L) attempts = 0
      } else {
        stableAt = -1L
        if (state == Player.STATE_BUFFERING) {
          if (bufferingAt < 0L) bufferingAt = now
        } else bufferingAt = -1L
        val error = p.playerError
        val interrupted = when {
          error != null -> retryable05(error)
          state == Player.STATE_ENDED -> true
          state == Player.STATE_BUFFERING -> now - bufferingAt >= 28000L
          else -> false
        }
        if (!interrupted) failedAt = -1L
        else if (attempts < waits.size) {
          if (failedAt < 0L) failedAt = now
          if (now - failedAt >= waits[attempts] && p.currentMediaItem === item && p.playWhenReady && enabled(p)) {
            attempts++; failedAt = -1L; bufferingAt = -1L
            if (state == Player.STATE_BUFFERING) p.stop()
            p.seekToDefaultPosition()
            p.prepare()
          }
        }
      }
    } else { item05 = null; reset05() }
    if (player05 === p) queue.postDelayed(this, 1000L)
  }
}

// One-shot overlap of Stalker link resolution with the transition into the player.
// Called only from the main thread. Never write a media URL or authentication data to disk.
private object Opening14 {
  private var owner:StreamChannel?=null
  private var warm:kotlinx.coroutines.CompletableDeferred<Pair<String,Map<String,String>>?>?=null
  private var at=0L
  fun start(ch:StreamChannel,scope:kotlinx.coroutines.CoroutineScope){
    owner=null;warm=null
    if(!ch.isStalkerCmd)return
    val task=kotlinx.coroutines.CompletableDeferred<Pair<String,Map<String,String>>?>()
    owner=ch;warm=task;at=android.os.SystemClock.elapsedRealtime()
    val job14=scope.launch {
      try{task.complete(IptvRepository.resolveStart14(ch))}
      catch(cancel14:kotlinx.coroutines.CancellationException){throw cancel14}
      catch(_:Exception){task.complete(null)}
      finally{task.complete(null)}
    }
    job14.invokeOnCompletion {task.complete(null)}
    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
      if(warm===task){owner=null;warm=null}
    },15000L)
  }
  suspend fun take(ch:StreamChannel):Pair<String,Map<String,String>>{
    val active=warm
    if(ch===owner && active!=null && android.os.SystemClock.elapsedRealtime()-at<15000L){
      warm=null;owner=null
      val resolved=active.await()
      if(resolved!=null)return resolved
    }
    return IptvRepository.resolveStart14(ch)
  }
}

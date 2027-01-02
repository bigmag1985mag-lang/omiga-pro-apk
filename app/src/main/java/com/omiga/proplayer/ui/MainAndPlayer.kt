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
  // Preserve the stream's native SDR/HDR colors; do not add app-side saturation or contrast.
  fun applyNaturalColors(player: ExoPlayer) {
    player.setVideoEffects(emptyList())
  }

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
    return ExoPlayer.Builder(app, rf).setTrackSelector(ts).setLoadControl(lc).setWakeMode(C.WAKE_MODE_NETWORK).setMediaSourceFactory(DefaultMediaSourceFactory(buildHttpFactory(app), buildExtractors())).build().also { applyNaturalColors(it) }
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
    PhoneFit17.tivi(this)
    miniView = findViewById(R.id.miniPlayerView); liveThreePane = findViewById(R.id.liveThreePane)
    val rad = 18f * resources.displayMetrics.density; val rp = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, rad) } }
    miniView.outlineProvider = rp; miniView.clipToOutline = true
    val miniBox = findViewById<View>(R.id.miniPlayerContainer)
    miniBox.outlineProvider = rp; miniBox.clipToOutline = true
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
    val last = PlayerSession.playingUrl ?: ""
    var idx = if (last.isNotEmpty()) curList.indexOfFirst { it.streamUrl == last } else -1
    val sess07 = PlayerSession.sharedPlayer
    if (sess07 != null && sess07.playbackState != Player.STATE_IDLE && idx < 0) {
      sess07.stop(); sess07.clearMediaItems()
      PlayerSession.playingUrl = ""
      PlayerSession.channelList = emptyList()
      PlayerSession.currentIndex = 0
    } else if (sess07?.isPlaying == true) return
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
    val newPlId07 = pl?.id.orEmpty()
    if (newPlId07.isNotEmpty() && newPlId07 != loadedPlId07 && PlayerSession.playingUrl.isNotBlank()) {
      PlayerSession.sharedPlayer?.stop()
      PlayerSession.sharedPlayer?.clearMediaItems()
      PlayerSession.playingUrl = ""
      PlayerSession.channelList = emptyList()
      PlayerSession.currentIndex = 0
      previewId = null
    }
    loadedPlId07 = newPlId07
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
  private var loadedPlId07 = ""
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
    if (mode != ContentMode.QURAN && loadedPlId07.isNotEmpty()) {
      val plsNow = SecurityVault.getPlaylists(this)
      val activeNow = if (plsNow.isEmpty()) null else plsNow[SecurityVault.getActiveIndex(this).coerceIn(0, plsNow.lastIndex)]
      if (activeNow != null && activeNow.id != loadedPlId07) {
        loadStreams()
      }
    }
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

      InternalHlsTsEngine.applyNaturalColors(p)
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
    val isHaram = standaloneHaram06 || (ch != null && (ch.id == "q_makkah" || ch.id == "q_madinah"))
    if(isHaram || (ch!=null && ch.surahNumber==0 && kind09!="LIVE" && kind09!="QURAN" && !ch.id.startsWith("q_"))){
      val lw=ch?.streamUrl.orEmpty().lowercase()
      if(isHaram || kind09=="MOVIES" || kind09=="SERIES" || (ch != null && (ch.surahNumber > 0 || lw.endsWith(".mp4") || lw.endsWith(".mkv") || lw.endsWith(".avi") || lw.contains("/movie/") || lw.contains("/series/") || ch.epgNow.contains("VOD", true)))){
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
    val reading15=spread15
    if(reading15!=null && hud.visibility!=View.VISIBLE && leftDrawer.visibility!=View.VISIBLE && event.action==android.view.KeyEvent.ACTION_DOWN){
      when(event.keyCode){
        android.view.KeyEvent.KEYCODE_DPAD_LEFT,android.view.KeyEvent.KEYCODE_DPAD_RIGHT->{
          if(event.repeatCount==0)reading15.turn(if(event.keyCode==android.view.KeyEvent.KEYCODE_DPAD_LEFT)1 else -1)
          return true
        }
        android.view.KeyEvent.KEYCODE_MENU->{if(event.repeatCount==0)reading15.turn(0);return true}
        android.view.KeyEvent.KEYCODE_MEDIA_REWIND->{openLeftDrawer();return true}
      }
    }
    return super.dispatchKeyEvent(event)
  }
  private fun stopCinema08(){
    clearLoad14()
    request08++
    spread15?.close();spread15=null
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
  private var spread15:Spread15?=null
  private var haramIdx = 0; private var isVodOrSurah = false
  private val hh = Handler(Looper.getMainLooper())
  private val hideRun = Runnable { hud.visibility = View.GONE }
  private val hideDrawerRun = Runnable { leftDrawer.visibility = View.GONE }
  private val modes = listOf(AspectRatioFrameLayout.RESIZE_MODE_FILL, AspectRatioFrameLayout.RESIZE_MODE_ZOOM)
  private var mIdx = 0; private var fallbackTried = false; private var curUrl = ""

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
          spread15?.tick(pos,dur)
        }
        if (hud.visibility == View.VISIBLE) btnPlayPause.text = if (p.isPlaying) "⏸" else "▶"
      }
      cinema08?.tick()
      hh.postDelayed(this, if(spread15!=null)180L else 1000L)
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
    pv = findViewById(R.id.fullPlayerView); pv.keepScreenOn = true; pv.resizeMode = modes[mIdx]; hud = findViewById(R.id.hudOverlay); quranBox = findViewById(R.id.quranVisualBox)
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
    val cycleAsp: (View) -> Unit = { mIdx = (mIdx + 1) % modes.size; pv.resizeMode = modes[mIdx]; val pl065 = pv.player; if (pl065 != null) { pv.player = null; pv.player = pl065 }; pv.requestLayout(); pv.post { pv.requestLayout() }; showHud() }

    findViewById<Button>(R.id.btnTopBack).setOnClickListener { finish() }
    findViewById<Button>(R.id.btnHudGuide).setOnClickListener { finish() }
    findViewById<Button>(R.id.btnHudChannels)?.setOnClickListener { openLeftDrawer() }
    PhoneFit17.player(this)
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

    if (ch.surahNumber in 1..114) {
      player?.pause()
      quranBox.visibility=View.VISIBLE
      spread15=Spread15(this,quranBox as android.widget.LinearLayout,ch)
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
      val reader15=spread15
      if(reader15!=null){
        reader15.match(resolved08)
        reader15.beforeAudio()
        if(serial08!=request08 || spread15!==reader15 || isFinishing || isDestroyed)return@launch
      }
      curUrl=resolved08
      IptvRepository.accept14(pair14.second)
      if(cinema08!=null){
        ready14=android.os.SystemClock.elapsedRealtime();urlTime14=ready14-linkStart14;armed14=true
        if(curUrl.isBlank()){
          clearLoad14();android.widget.Toast.makeText(this@FullPlayerActivity,"تعذّر الحصول على رابط التشغيل",android.widget.Toast.LENGTH_SHORT).show();return@launch
        }
      }
      val format = if (ch.id in setOf("q_makkah", "q_madinah", "quran_makkah_live", "sunnah_madinah_live")) 2 else SecurityVault.getStreamFormatMode(this@FullPlayerActivity)
      loadExo(curUrl, if(reader15!=null)0 else format, force)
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
        val old = previous?.get()
        previous = java.lang.ref.WeakReference(target)
        if (old === target && target.player === p) return
        val reload = old != null && old !== target && p.currentMediaItem != null && p.playbackState != Player.STATE_IDLE
        if (reload) p.stop()
        if (old != null && old !== target) old.player = null
        target.player = null
        target.player = p
        if (reload) {
            if (p.isCurrentMediaItemLive) p.seekToDefaultPosition()
            p.prepare()
        }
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

// Q15: current 604-page Hafs player. Never apply this index to Warsh.
private object Index15 {
  // Page boundaries and surah counts: api.alquran.cloud/v1/meta
  val starts=intArrayOf(1001,2001,2006,2017,2025,2030,2038,2049,2058,2062,2070,2077,2084,2089,2094,2102,2106,2113,2120,2127,2135,2142,2146,2154,2164,2170,2177,2182,2187,2191,2197,2203,2211,2216,2220,2225,2231,2234,2238,2246,2249,2253,2257,2260,2265,2270,2275,2282,2283,3001,3010,3016,3023,3030,3038,3046,3053,3062,3071,3078,3084,3092,3101,3109,3116,3122,3133,3141,3149,3154,3158,3166,3174,3181,3187,3195,4001,4007,4012,4015,4020,4024,4027,4034,4038,4045,4052,4060,4066,4075,4080,4087,4092,4095,4102,4106,4114,4122,4128,4135,4141,4148,4155,4163,4171,4176,5003,5006,5010,5014,5018,5024,5032,5037,5042,5046,5051,5058,5065,5071,5077,5083,5090,5096,5104,5109,5114,6001,6009,6019,6028,6036,6045,6053,6060,6069,6074,6082,6091,6095,6102,6111,6119,6125,6132,6138,6143,6147,6152,6158,7001,7012,7023,7031,7038,7044,7052,7058,7068,7074,7082,7088,7096,7105,7121,7131,7138,7144,7150,7156,7160,7164,7171,7179,7188,7196,8001,8009,8017,8026,8034,8041,8046,8053,8062,8070,9001,9007,9014,9021,9027,9032,9037,9041,9048,9055,9062,9069,9073,9080,9087,9094,9100,9107,9112,9118,9123,10001,10007,10015,10021,10026,10034,10043,10054,10062,10071,10079,10089,10098,10107,11006,11013,11020,11029,11038,11046,11054,11063,11072,11082,11089,11098,11109,11118,12005,12015,12023,12031,12038,12044,12053,12064,12070,12079,12087,12096,12104,13001,13006,13014,13019,13029,13035,13043,14006,14011,14019,14025,14034,14043,15001,15016,15032,15052,15071,15091,16007,16015,16027,16035,16043,16055,16065,16073,16080,16088,16094,16103,16111,16119,17001,17008,17018,17028,17039,17050,17059,17067,17076,17087,17097,17105,18005,18016,18021,18028,18035,18046,18054,18062,18075,18084,18098,19001,19012,19026,19039,19052,19065,19077,19096,20013,20038,20052,20065,20077,20088,20099,20114,20126,21001,21011,21025,21036,21045,21058,21073,21082,21091,21102,22001,22006,22016,22024,22031,22039,22047,22056,22065,22073,23001,23018,23028,23043,23060,23075,23090,23105,24001,24011,24021,24028,24032,24037,24044,24054,24059,24062,25003,25012,25021,25033,25044,25056,25068,26001,26020,26040,26061,26084,26112,26137,26160,26184,26207,27001,27014,27023,27036,27045,27056,27064,27077,27089,28006,28014,28022,28029,28036,28044,28051,28060,28071,28078,28085,29007,29015,29024,29031,29039,29046,29053,29064,30006,30016,30025,30033,30042,30051,31001,31012,31020,31029,32001,32012,32021,33001,33007,33016,33023,33031,33036,33044,33051,33055,33063,34001,34008,34015,34023,34032,34040,34049,35004,35012,35019,35031,35039,35045,36013,36028,36041,36055,36071,37001,37025,37052,37077,37103,37127,37154,38001,38017,38027,38043,38062,38084,39006,39011,39022,39032,39041,39048,39057,39068,39075,40008,40017,40026,40034,40041,40050,40059,40067,40078,41001,41012,41021,41030,41039,41047,42001,42011,42016,42023,42032,42045,42052,43011,43023,43034,43048,43061,43074,44001,44019,44040,45001,45014,45023,45033,46006,46015,46021,46029,47001,47012,47020,47030,48001,48010,48016,48024,48029,49005,49012,50001,50016,50036,51007,51031,51052,52015,52032,53001,53027,53045,54007,54028,54050,55017,55041,55068,56017,56051,56077,57004,57012,57019,57025,58001,58007,58012,58022,59004,59010,59017,60001,60006,60012,61006,62001,62009,63005,64001,64010,65001,65006,66001,66008,67001,67013,67027,68016,68043,69009,69035,70011,70040,71011,72001,72014,73001,73020,74018,74048,75020,76006,76026,77020,78001,78031,79016,80001,81001,82001,83007,83035,85001,86001,87016,89001,89024,91001,92015,95001,97001,98008,100010,103001,106001,109001,112001)
  val counts=intArrayOf(7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6)
  fun page(s:Int,a:Int):Int { val k=starts.binarySearch(1000*s+a);return if(k>=0)k+1 else -k-1 }
  // Exact recording folders, not reciter name matches: MP3Quran v3 ayat_timing/reads
  val recordings=mapOf(
    "/audio/ibrahim-akhdar/r1/" to 1,
    "/audio/ibrahim-asiri/r1/" to 3,
    "/audio/abubakr-shatri/r1/" to 4,
    "/audio/ahmad-ajmi/r1/" to 5,
    "/audio/ahmad-hawashi/r1/" to 6,
    "/audio/ahmad-saber/r1/" to 8,
    "/audio/ahmad-naina/r1/" to 9,
    "/audio/akram-alaqmi/r1/" to 10,
    "/audio/idrees-abkar/r1/" to 12,
    "/audio/zain-ahmad/r1/" to 13,
    "/audio/tawfeeq-sayegh/r1/" to 17,
    "/audio/khalid-jalil/r1/" to 20,
    "/audio/khalid-qahtani/r1/" to 21,
    "/audio/khalid-abdulkafi/r1/" to 22,
    "/audio/khalifa-tunaiji/r1/" to 24,
    "/audio/dawood-hamza/r1/" to 25,
    "/audio/saad-ghamdi/r1/" to 30,
    "/audio/saud-shuraim/r1/" to 31,
    "/audio/sahl-yassin/r1/" to 32,
    "/audio/zaki-daghistani/r1/" to 33,
    "/audio/shirzad-taher/r1/" to 38,
    "/audio/saber-abdulhakam/r1/" to 39,
    "/audio/saleh-sahood/r1/" to 40,
    "/audio/saleh-habdan/r1/" to 42,
    "/audio/salah-budair/r1/" to 43,
    "/audio/salah-hashim/r1/" to 44,
    "/audio/salah-bukhatir/r1/" to 46,
    "/audio/adel-rayyan/r1/" to 48,
    "/audio/abdulbari-thubaiti/r1/" to 49,
    "/audio/abdulbari-muhammad/r1/" to 50,
    "/audio/abdulbasit-abdulsamad/r1/" to 51,
    "/audio/abdulbasit-abdulsamad/r3/" to 53,
    "/audio/abdulrahman-sudais/r1/" to 54,
    "/audio/abdulaziz-ahmad/r1/" to 55,
    "/audio/abdulaziz-zahrani/r1/" to 56,
    "/audio/abdullah-buaijan/r1/" to 58,
    "/audio/abdullah-matrood/r1/" to 59,
    "/audio/abdullah-basfar/r1/" to 60,
    "/audio/abdullah-khayyat/r1/" to 61,
    "/audio/abdullah-juhani/r1/" to 62,
    "/audio/abdulmohsen-harthi/r1/" to 66,
    "/audio/abdulmohsen-qasim/r1/" to 67,
    "/audio/abdulmohsen-obaikan/r1/" to 69,
    "/audio/abdulhadi-kanakeri/r1/" to 70,
    "/audio/abdulwadood-haneef/r1/" to 71,
    "/audio/abdulwali-arkani/r1/" to 72,
    "/audio/ali-hudhaifi/r1/" to 74,
    "/audio/ali-jaber/r1/" to 76,
    "/audio/ali-souissi/r1/" to 77,
    "/audio/imad-hafez/r1/" to 78,
    "/audio/fares-abbad/r1/" to 81,
    "/audio/nasser-qatami/r1/" to 86,
    "/audio/nabil-rifai/r1/" to 87,
    "/audio/neama-hassan/r1/" to 88,
    "/audio/hani-rifai/r1/" to 89,
    "/audio/yasser-dosari/r1/" to 92,
    "/audio/muhammad-tablawi/r1/" to 106,
    "/audio/muhammad-ayyub/r1/" to 109,
    "/audio/muhammad-shah/r1/" to 110,
    "/audio/muhammad-minshawi/r1/" to 112,
    "/audio/muhammad-abdulkareem/r1/" to 115,
    "/audio/mahmoud-husary/r1/" to 118,
    "/audio/mahmoud-husary/r2/" to 119,
    "/audio/mahmoud-banna/r2/" to 122,
    "/audio/mishary-alafasy/r1/" to 123,
    "/audio/maher-muaiqly/r3/" to 133,
    "/audio/abdulrahman-suwayid/r1/" to 135,
    "/audio/ahmad-humaid/r1/" to 137,
    "/audio/majed-zamil/r1/" to 139,
    "/audio/khalid-mohanna/r1/" to 159,
    "/audio/jamaan-osaimi/r1/" to 181,
    "/audio/yousef-ahmad/r1/" to 193,
    "/audio/muhammad-shareef/r1/" to 198,
    "/audio/ahmad-tarabulsi/r2/" to 201,
    "/audio/ahmad-amer/r1/" to 203,
    "/audio/bandar-baleela/r1/" to 217,
    "/audio/wadee-yamani/r1/" to 219,
    "/audio/raad-kurdi/r1/" to 221,
    "/audio/abdulrahman-oosi/r1/" to 225,
    "/audio/muhammad-khalil/r1/" to 229,
    "/audio/ibrahim-dosari/r2/" to 232,
    "/audio/abdulrahman-majed/r1/" to 236,
    "/audio/abdullah-mousa/r1/" to 243,
    "/audio/abdullah-khalaf/r1/" to 244,
    "/audio/mansour-salimi/r1/" to 245,
    "/audio/muhammad-bukhait/r1/" to 250,
    "/audio/ahmad-shaheen/r1/" to 256,
    "/audio/abdulrasheed-sufi/r3/" to 258,
    "/audio/ahmad-nufais/r1/" to 259,
    "/audio/ahmad-deeban/r1/" to 265,
    "/audio/peshawa-kurdi/r1/" to 268,
    "/audio/haitham-dukhain/r1/" to 273,
    "/audio/abdulaziz-turki/r1/" to 282,
    "/audio/mustafa-ismail/r2/" to 288,
    "/audio/ahmad-masarawi/r1/" to 289,
    "/audio/sayed-hashemi/r1/" to 294,
    "/audio/khalid-mohammadi/r1/" to 295,
    "/audio/hassan-saleh/r1/" to 299,
    "/audio/saleh-shamrani/r1/" to 300,
    "/audio/issa-sanankoua/r1/" to 303,
    "/audio/anas-emadi/r1/" to 314,
    "/audio/muhammad-burhaji/r1/" to 340,
    "/audio/hassan-daghriri/r1/" to 10905,
    "/audio/ayman-rushdi-swaid/r1/" to 10925
  )
  val http=okhttp3.OkHttpClient.Builder().callTimeout(7,java.util.concurrent.TimeUnit.SECONDS)
    .followRedirects(false).followSslRedirects(false).build()
  val images=android.util.LruCache<Int,android.graphics.Bitmap>(4)
  val tracks=android.util.LruCache<Int,Track>(12)
  class Track(val times:LongArray,val end:Long){
    fun index(pos:Long):Int{val n=times.binarySearch(pos);return if(n>=0)n else -n-2}
  }
  fun parse(raw:String,s:Int):Track? {
    val arr=org.json.JSONArray(raw);val times=LongArray(counts[s-1]);var count=0;var end=0L
    for(i in 0 until arr.length()){
      val v=arr.getJSONObject(i);val a=v.getInt("ayah");if(a==0 && count==0)continue
      val t=v.getLong("start_time");end=v.getLong("end_time")
      if(a!=count+1 || a>times.size || t<0 || end<=t || (count>0 && times[count-1]>=t))return null
      times[count++]=t
    }
    return if(count==times.size)Track(times,end) else null
  }
  fun timing(source:String,s:Int):Track? {
    val file=s.toString().padStart(3,'0')+".mp3"
    var uri=java.net.URI(source)
    for(step in 0..2){
      val host=uri.host?.lowercase() ?: return null
      if(uri.userInfo!=null || uri.port !in listOf(-1,443) || uri.query!=null || uri.fragment!=null || !uri.path.endsWith("/"+file))return null
      if(host=="cdn.mp3quran.net"){
        val read=recordings[uri.path.removeSuffix(file)] ?: return null
        val key=read*1000+s;tracks.get(key)?.let{return it}
        val req=okhttp3.Request.Builder().url("https://www.mp3quran.net/api/v3/ayat_timing?surah=$s&read=$read").build()
        return http.newCall(req).execute().use{res->
          if(!res.isSuccessful)return null
          val raw=res.body?.string() ?: return null
          parse(raw,s)?.also{tracks.put(key,it)}
        }
      }
      if(!host.matches(Regex("server[0-9]+[.]mp3quran[.]net")) || !uri.path.matches(Regex("/[a-zA-Z0-9_/-]+/[0-9]{3}[.]mp3")))return null
      val req=okhttp3.Request.Builder().url("https://"+host+uri.path).head().build()
      uri=http.newCall(req).execute().use{res->if(!res.isRedirect)return null;uri.resolve(res.header("Location") ?: return null)}
    }
    return null
  }
  @Volatile private var pageClient15:okhttp3.OkHttpClient?=null
  @Synchronized private fun pages15(ctx:android.content.Context):okhttp3.OkHttpClient {
    pageClient15?.let{return it}
    val builder=http.newBuilder().followRedirects(true).followSslRedirects(false)
      .callTimeout(10,java.util.concurrent.TimeUnit.SECONDS)
    try{
      val dir=java.io.File(ctx.applicationContext.cacheDir,"hafs15png")
      builder.cache(okhttp3.Cache(dir,48L*1024L*1024L))
    }catch(_:Exception){}
    return builder.build().also{pageClient15=it}
  }
  fun image(ctx:android.content.Context,n:Int):android.graphics.Bitmap? {
    if(n !in 1..604)return null
    images.get(n)?.let{return it}
    val file="page"+n.toString().padStart(3,'0')+".png"
    for(w in listOf(1024,1260)){
      if(Thread.currentThread().isInterrupted)return null
      try{
        val req=okhttp3.Request.Builder().url("https://files.quran.app/hafs/madani/width_$w/$file").build()
        pages15(ctx).newCall(req).execute().use{res->
          if(res.isSuccessful){
            val bmp=res.body?.byteStream()?.use{android.graphics.BitmapFactory.decodeStream(it)}
            if(bmp!=null && bmp.width==w && bmp.height in w..w*3){images.put(n,bmp);return bmp}
          }
        }
      }catch(_:java.io.IOException){}
    }
    return null
  }
}
private class Spread15(val ctx:android.app.Activity,val box:android.widget.LinearLayout,val ch:StreamChannel){
  private val scope=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()+kotlinx.coroutines.Dispatchers.Main.immediate)
  private val s=ch.surahNumber
  private val first=Index15.page(s,1)
  private val last=Index15.page(s,Index15.counts[s-1])
  private var right=first.coerceAtMost(603)
  private var manual=false
  private var active=-1
  private var state="جارٍ مطابقة التسجيل"
  private var track:Index15.Track?=null
  private var verses=emptyList<AyahPageItem>()
  private var frame=0
  private var loading:kotlinx.coroutines.Job?=null
  private var warm:kotlinx.coroutines.Job?=null
  private var bad=false
  private val shown=kotlinx.coroutines.CompletableDeferred<Unit>()
  private val density=ctx.resources.displayMetrics.density
  private fun d(n:Int)=(n*density+0.5f).toInt()
  private fun label(size:Float)=android.widget.TextView(ctx).apply{gravity=17;textSize=size;setTextColor(0xfff4dd9a.toInt());textDirection=android.view.View.TEXT_DIRECTION_RTL}
  private val head=label(14f)
  private val line=label(16f).apply{setTextColor(0xfffcf8ea.toInt());maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
  private val root=android.widget.LinearLayout(ctx).apply{orientation=1;setBackgroundColor(0xff082a25.toInt());setPadding(d(6),0,d(6),0)}
  private val row=android.widget.LinearLayout(ctx).apply{orientation=0;layoutDirection=android.view.View.LAYOUT_DIRECTION_LTR}
  private inner class Leaf{
    val holder=android.widget.FrameLayout(ctx)
    val pic=android.widget.ImageView(ctx).apply{scaleType=android.widget.ImageView.ScaleType.FIT_CENTER}
    val note=label(15f).apply{setTextColor(0xff143a30.toInt())}
    init{
      holder.setPadding(d(6),d(5),d(6),d(5));holder.addView(pic,-1,-1);holder.addView(note,-1,-1)
      row.addView(holder,android.widget.LinearLayout.LayoutParams(0,-1,1f).apply{setMargins(d(2),0,d(2),0)})
    }
    fun paint(n:Int){holder.background=android.graphics.drawable.GradientDrawable().apply{
      setColor(0xfffcf4dc.toInt());cornerRadius=d(7).toFloat();setStroke(d(if(n==active)4 else 2),if(n==active)0xffffb828.toInt() else 0xffa4874b.toInt())}}
    fun prepare(n:Int){pic.setImageDrawable(null);note.text="تحميل الصفحة $n …";paint(n)}
    fun display(n:Int,b:android.graphics.Bitmap?){
      pic.setImageBitmap(b);note.text=if(b==null)"تعذّر عرض الصفحة $n\nاضغط على زر القائمة لإعادة المحاولة" else ""
      if(b==null)bad=true
    }
  }
  private val leftLeaf=Leaf();private val rightLeaf=Leaf()
  private var lastVerse=-2
  init{
    box.removeAllViews();box.setPadding(0,0,0,0);box.addView(root,-1,-1)
    root.addView(head,-1,d(30));root.addView(row,android.widget.LinearLayout.LayoutParams(-1,0,1f));root.addView(line,-1,d(54))
    render();status()
    scope.launch{
      val v=IptvRepository.fetchSurahAyahsWithPages(s)
      if(v.size==Index15.counts[s-1] && v.indices.all{v[it].page==Index15.page(s,it+1)}){verses=v;lastVerse=-2}
    }
  }
  private fun status(){
    head.text="${ch.groupName}  •  ${ch.name}   |   يمين $right   •   يسار ${right+1}   |   "+if(manual)"تقليب يدوي" else state
    if(manual || lastVerse<0)line.text=if(manual)"الأسهم لتقليب الصفحات  •  زر القائمة للعودة إلى المتابعة" else "الأسهم لتقليب الصفحات عند اختفاء شريط التشغيل  •  القائمة للمتابعة أو إعادة التحميل"
  }
  fun match(url:String){
    scope.launch{
      val t=try{kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){Index15.timing(url,s)}}
        catch(c:kotlinx.coroutines.CancellationException){throw c}catch(_:Exception){null}
      track=t;state=if(t==null)"لا يوجد توقيت مطابق • تقليب يدوي" else "التحقق من المدة";status()
    }
  }
  suspend fun beforeAudio(){kotlinx.coroutines.withTimeoutOrNull(3200L){shown.await()}}
  private fun render(){
    val tag=++frame;val p=right;bad=false;loading?.cancel();warm?.cancel()
    rightLeaf.prepare(p);leftLeaf.prepare(p+1);status()
    loading=scope.launch{
      kotlinx.coroutines.coroutineScope{
        for((leaf,n) in listOf(rightLeaf to p,leftLeaf to (p+1)))launch{
          val b=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){Index15.image(ctx,n)}
          if(frame==tag){leaf.display(n,b);if(n==p && b!=null)shown.complete(Unit)}
        }
      }
      if(frame==tag){shown.complete(Unit);warm=scope.launch(kotlinx.coroutines.Dispatchers.IO){if(p+2<=last){Index15.image(ctx,p+2);kotlinx.coroutines.yield();Index15.image(ctx,p+3)}}}
    }
  }
  fun turn(delta:Int){
    if(delta==0){manual=false;lastVerse=-2;if(bad)render();status();return}
    val n=(right+delta*2).coerceIn(1,603)
    if(n!=right){manual=true;right=n;render()}
  }
  fun tick(pos:Long,dur:Long){
    if(manual || dur<=0)return
    val t=track?:return
    if(kotlin.math.abs(t.end-dur)>maxOf(2500L,minOf(7000L,dur/150))){
      if(state!="المدة غير مطابقة • تقليب يدوي"){state="المدة غير مطابقة • تقليب يدوي";active=-1;lastVerse=-2;rightLeaf.paint(right);leftLeaf.paint(right+1);status()};return
    }
    val i=t.index(pos);if(i==lastVerse)return
    lastVerse=i;val pg=Index15.page(s,maxOf(1,i+1));active=pg
    state=if(i<0)"بداية التلاوة" else "الآية ${i+1}  •  ص $pg"
    if(pg !in right..right+1){right=(first+2*((pg-first)/2)).coerceIn(1,603);render()}
    rightLeaf.paint(right);leftLeaf.paint(right+1);status()
    if(i>=0)line.text=verses.getOrNull(i)?.text ?: "${ch.name}  •  الآية ${i+1}"
  }
  fun close(){loading?.cancel();warm?.cancel();scope.coroutineContext[kotlinx.coroutines.Job]?.cancel();shown.complete(Unit);box.removeView(root)}
}

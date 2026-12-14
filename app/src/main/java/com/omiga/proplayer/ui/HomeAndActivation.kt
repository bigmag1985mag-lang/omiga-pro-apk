package com.omiga.proplayer.ui

import android.animation.ObjectAnimator
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.*
import android.text.*
import android.view.*
import android.view.animation.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.RawResourceDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.*
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.request.target.Target
import com.omiga.proplayer.R
import kotlinx.coroutines.*
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*

class SplashIntroActivity : AppCompatActivity() {
  private var splashPlayer: ExoPlayer? = null
  private var navigated = false
  private val watchdog = Handler(Looper.getMainLooper())

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this); IptvRepository.prefetchActive(this)
    ImmersiveHelper.applyLandscapeFullscreen(this)
    setContentView(R.layout.activity_splash)

    val pv = findViewById<PlayerView>(R.id.pvSplashIntro)
    val fallback = findViewById<LinearLayout>(R.id.splashFallbackBox)

    pv.setOnClickListener { proceedToHome() }
    watchdog.postDelayed({ proceedToHome() }, 10500L)

    try {
      splashPlayer = ExoPlayer.Builder(this).build().also { exo ->
        pv.player = exo
        val uri = RawResourceDataSource.buildRawResourceUri(R.raw.omiga_intro)
        exo.setMediaItem(MediaItem.fromUri(uri))
        exo.addListener(object : Player.Listener {
          override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) proceedToHome()
          }
          override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            pv.visibility = View.GONE
            showFallbackAndProceed(fallback)
          }
        })
        exo.prepare()
        exo.playWhenReady = true
      }
    } catch (_: Throwable) {
      pv.visibility = View.GONE
      showFallbackAndProceed(fallback)
    }
  }

  private fun showFallbackAndProceed(fallback: LinearLayout) {
    if (navigated || isFinishing) return
    fallback.visibility = View.VISIBLE
    val logo = findViewById<ImageView>(R.id.ivSplashLogo)
    val title = findViewById<TextView>(R.id.tvSplashTitle)
    val pb = findViewById<ProgressBar>(R.id.pbSplash)
    logo.scaleX = 0.35f; logo.scaleY = 0.35f; logo.alpha = 0f; title.alpha = 0f
    logo.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(800).start()
    title.animate().alpha(1f).setStartDelay(250).setDuration(700).start()
    ObjectAnimator.ofInt(pb, "progress", 0, 100).setDuration(1500).start()
    watchdog.removeCallbacksAndMessages(null)
    watchdog.postDelayed({ proceedToHome() }, 1650L)
  }

  private fun proceedToHome() {
    if (navigated || isFinishing) return
    navigated = true
    watchdog.removeCallbacksAndMessages(null)
    try { splashPlayer?.stop() } catch (_: Throwable) {}
    startActivity(Intent(this, HomeActivity::class.java))
    overridePendingTransition(R.anim.cinematic_enter, R.anim.cinematic_exit)
    finish()
  }

  override fun dispatchKeyEvent(event: KeyEvent): Boolean {
    if (event.action == KeyEvent.ACTION_DOWN) {
      when (event.keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_SPACE,
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_ESCAPE -> {
          proceedToHome()
          return true
        }
      }
    }
    return super.dispatchKeyEvent(event)
  }

  override fun onPause() {
    super.onPause()
    try { splashPlayer?.pause() } catch (_: Throwable) {}
  }

  override fun onResume() {
    super.onResume()
    if (!navigated) {
      try { splashPlayer?.play() } catch (_: Throwable) {}
    }
  }

  override fun onDestroy() {
    watchdog.removeCallbacksAndMessages(null)
    try {
      splashPlayer?.release()
      splashPlayer = null
    } catch (_: Throwable) {}
    super.onDestroy()
  }
}

class HomeActivity : AppCompatActivity() {
  override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean { SoundHelper.onKey(event); return super.dispatchKeyEvent(event) }
  override fun startActivity(intent: android.content.Intent?, options: android.os.Bundle?) { SoundHelper.transition(); super.startActivity(intent, options) }

  private lateinit var tvStatus: TextView
  private lateinit var tvClock: TextView
  private lateinit var tvHeroBanner: TextView
  private lateinit var ivBg1: ImageView
  private lateinit var ivBg2: ImageView
  private lateinit var histAdapter: GtvHistoryAdapter
  private lateinit var rvHist: RecyclerView
  private lateinit var tvHistLabel: TextView
  private var showingBg1 = true
  private var heroIdx = 0

  private val heroMovies = listOf(
    "Ice Sword" to R.drawable.hero_4k_1,
    "AVATAR • Pandora 4K IMAX" to R.drawable.hero_4k_2,
    "Rome" to R.drawable.hero_4k_6,
    "AVATAR: THE WAY OF WATER • 4K UHD" to R.drawable.hero_4k_7,
    "Ice Sword" to R.drawable.hero_4k_10,
    "AVATAR: FIRE & ASH • 4K HDR" to R.drawable.hero_4k_11,
    "Rome" to R.drawable.hero_4k_12
  )
  private val h = Handler(Looper.getMainLooper())
  private val clockRun = object : Runnable {
    override fun run() {
      val fmt = if (SecurityVault.use24h(this@HomeActivity)) "HH:mm" else "hh:mm a"
      tvClock.text = SimpleDateFormat(fmt, Locale.getDefault()).format(Date())
      h.postDelayed(this, 15000L)
    }
  }

  private val heroSlideRun = object : Runnable {
    override fun run() {
      if (!isFinishing && heroMovies.isNotEmpty()) {
        val (title, bgUrl) = heroMovies[heroIdx % heroMovies.size]
        heroIdx++
        tvHeroBanner.text = "🔥 $title"
        val target = if (showingBg1) ivBg2 else ivBg1
        val current = if (showingBg1) ivBg1 else ivBg2
        Glide.with(this@HomeActivity).load(bgUrl).format(DecodeFormat.PREFER_ARGB_8888).into(target)
        target.animate().alpha(1f).scaleX(1.04f).scaleY(1.04f).setDuration(1200).start()
        current.animate().alpha(0f).scaleX(1f).scaleY(1f).setDuration(1200).start()
        showingBg1 = !showingBg1
        h.postDelayed(this, 30000L) // تتبدل خلفية أحدث الأفلام كل 30 ثانية بجودة فائقة
      }
    }
  }

  private fun bindGtvFocusPop(view: View, action: () -> Unit) {
    view.setOnFocusChangeListener { v, hasFocus ->
      v.animate().scaleX(if (hasFocus) 1.13f else 1f).scaleY(if (hasFocus) 1.13f else 1f).setDuration(160).start()
    }
    view.setOnClickListener { v ->
      v.animate().scaleX(0.90f).scaleY(0.90f).setDuration(75).withEndAction {
        val s = if (v.isFocused) 1.13f else 1f
        v.animate().scaleX(s).scaleY(s).setInterpolator(OvershootInterpolator(2.5f)).setDuration(160).withEndAction { action() }.start()
      }.start()
    }
  }

  private fun loadCircleLogo(ivId: Int, primaryRes: Int, fallbackVec: Int) {
    Glide.with(this).load(primaryRes).format(DecodeFormat.PREFER_ARGB_8888).override(512, 512).circleCrop().error(fallbackVec).into(findViewById(ivId))
  }

  private fun openSection(modeName: String) {
    if (modeName != "QURAN" && SecurityVault.getPlaylists(this).isEmpty()) {
      startActivity(Intent(this, ActivationActivity::class.java))
    } else {
      startActivity(Intent(this, MainTiviActivity::class.java).putExtra("start_mode", modeName))
    }
  }

  private fun openHub(brand: String) {
    startActivity(Intent(this, PlatformHubActivity::class.java).putExtra("hub_brand", brand))
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this)
    ImmersiveHelper.applyLandscapeFullscreen(this)
    setContentView(R.layout.activity_home)
    fitOmigaPhone16(this)

    onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() { NeoDialogs.showExitConfirm(this@HomeActivity) }
    })

    tvStatus = findViewById(R.id.tvHomeServerStatus)
    tvClock = findViewById(R.id.tvHomeClock)
    tvHeroBanner = findViewById(R.id.tvHeroMovieBanner)
    tvHistLabel = findViewById(R.id.tvHistLabel)
    rvHist = findViewById(R.id.rvHomeHistory)
    ivBg1 = findViewById(R.id.ivHeroBg1); ivBg2 = findViewById(R.id.ivHeroBg2)
    ivBg1.setImageResource(R.drawable.hero_4k_1)

    // لوغو القرآن الكريم الذهبي في أعلى اليسار
    Glide.with(this).load(R.drawable.quran_custom_logo).circleCrop().into(findViewById(R.id.ivQuranTopLeft))
    bindGtvFocusPop(findViewById(R.id.cardQuran8k)) { startActivity(Intent(this, QuranActivity::class.java)) }

    // قائمة Google TV العلوية
    findViewById<Button>(R.id.pillForYou).apply { isSelected = true; setOnClickListener { refreshHistoryRow() } }
    findViewById<Button>(R.id.cardMainEnter).apply { setOnClickListener { openSection("LIVE") }; requestFocus() }
    findViewById<Button>(R.id.cardMovies8k).setOnClickListener { openSection("MOVIES") }
    findViewById<Button>(R.id.cardSeries8k).setOnClickListener { openSection("SERIES") }
    findViewById<Button>(R.id.btnPlaylistSwitch).setOnClickListener { showQuickPlaylistsPopup() }
    findViewById<Button>(R.id.cardFav8k).setOnClickListener { openSection("FAV") }

    rvHist.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
    histAdapter = GtvHistoryAdapter(emptyList()) { ch ->
      PlayerSession.selectedMediaItem = ch
      startActivity(Intent(this, MediaDetailActivity::class.java))
    }
    rvHist.adapter = histAdapter

    // اللوغو الأصلي الرسمي لجميع التطبيقات الستة بما فيها HBO Max و شاهد VIP!
    loadCircleLogo(R.id.ivGtvNetflix, R.drawable.logo_netflix_raw, R.drawable.ic_hub_netflix)
    loadCircleLogo(R.id.ivGtvPrime, R.drawable.logo_prime_raw, R.drawable.ic_hub_prime)
    loadCircleLogo(R.id.ivGtvDisney, R.drawable.logo_disney_raw, R.drawable.ic_hub_disney)
    loadCircleLogo(R.id.ivGtvHbo, R.drawable.logo_hbo_raw, R.drawable.ic_official_hbomax)
    loadCircleLogo(R.id.ivGtvShahid, R.drawable.logo_shahid_raw, R.drawable.ic_official_shahid)
    loadCircleLogo(R.id.ivGtvCrunchy, R.drawable.logo_crunchy_raw, R.drawable.ic_hub_crunchy)

    bindGtvFocusPop(findViewById(R.id.hubNetflix)) { openHub("NETFLIX") }
    bindGtvFocusPop(findViewById(R.id.hubPrime)) { openHub("PRIME") }
    bindGtvFocusPop(findViewById(R.id.hubDisney)) { openHub("DISNEY") }
    bindGtvFocusPop(findViewById(R.id.hubHbo)) { openHub("HBO") }
    bindGtvFocusPop(findViewById(R.id.hubShahid)) { openHub("SHAHID") }
    bindGtvFocusPop(findViewById(R.id.hubCrunchy)) { openHub("CRUNCHY") }

    findViewById<View>(R.id.cardActHub).setOnClickListener { startActivity(Intent(this, ActivationActivity::class.java)) }
    findViewById<View>(R.id.btnHomeSettings)?.setOnClickListener { Public16.settings(this) { UniversalSettingsCenter.open(this) { updateLabel(); refreshHistoryRow() } } }; findViewById<View>(R.id.cardOwnerInfo).setOnClickListener {
      NeoDialogs.showInfo(this, "👑 ${getString(R.string.owner_title)}", "الدعم والاشتراكات:\n📞 ${getString(R.string.owner_phone)}\n\n📟 MAC: ${SecurityVault.getVirtualMac(this)}\n🔑 Device Key: ${SecurityVault.getDeviceKey(this)}")
    }
    findViewById<View>(R.id.cardReloadAll).setOnClickListener {
      tvStatus.text = "🔄 جاري التحديث..."
      IptvRepository.clearAllCache()
      lifecycleScope.launch {
        val gotNew = IptvRepository.checkGlobalCloudActivation(this@HomeActivity)
        updateLabel(); refreshHistoryRow()
        Toast.makeText(this@HomeActivity, if (gotNew) "✅ تم استلام تفعيل سحابي جديد!" else "✅ تم التحديث بنجاح!", Toast.LENGTH_SHORT).show()
      }
    }

    // Sci-Fi 4K Active
  }

  private fun refreshHistoryRow() {
    val hist = SecurityVault.getVodHistory(this)
    if (hist.isNotEmpty()) {
      tvHistLabel.visibility = View.VISIBLE
      rvHist.visibility = View.VISIBLE
      tvHistLabel.text = "متابعة المشاهدة • Watch History (${hist.size})"
      histAdapter.submit(hist)
    } else {
      // جلب أحدث الأفلام من الاشتراك تلقائياً بصورها الحقيقية لملء الشريط عند عدم وجود هستوريك بعد
      val pls = SecurityVault.getPlaylists(this)
      if (pls.isNotEmpty()) {
        val pl = pls[SecurityVault.getActiveIndex(this).coerceIn(0, pls.lastIndex)]
        lifecycleScope.launch {
          kotlinx.coroutines.delay(4000L)
          if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@launch
          val latest = IptvRepository.fetchStreams(pl, ContentMode.MOVIES).asSequence().filter { it.logo.startsWith("http") }.take(14).toList()
          if (latest.isNotEmpty()) {
            tvHistLabel.visibility = View.VISIBLE; rvHist.visibility = View.VISIBLE
            tvHistLabel.text = "أحدث الإضافات في اشتراكك • Recently Added"
            histAdapter.submit(latest)
          } else {
            tvHistLabel.visibility = View.INVISIBLE; rvHist.visibility = View.INVISIBLE
          }
        }
      } else {
        tvHistLabel.visibility = View.INVISIBLE; rvHist.visibility = View.INVISIBLE
      }
    }
  }

  private fun editPlaylist(pls: MutableList<PlaylistConfig>, idx: Int) {
    val p = pls[idx]
    val isX = p.type.equals("xtream", true)
    val isS = p.type.equals("stalker", true)
    fun finish(name: String, url: String, user: String, pass: String, mac: String) {
      pls[idx] = p.copy(name = name.ifEmpty { p.name }, serverUrl = url.ifEmpty { p.serverUrl }, username = user, password = pass, macAddress = mac)
      SecurityVault.savePlaylists(this, pls)
      IptvRepository.clearAllCache(); updateLabel(); refreshHistoryRow()
      Toast.makeText(this, "✅ تم حفظ التعديل", Toast.LENGTH_SHORT).show()
    }
    NeoDialogs.showInput(this, "✏️ تعديل الاسم", "اسم القائمة", p.name) { name ->
      NeoDialogs.showInput(this, "🔗 تعديل الرابط أو البوابة", "الرابط", p.serverUrl) { url ->
        if (isX) {
          NeoDialogs.showInput(this, "👤 اسم المستخدم", "المستخدم", p.username) { user ->
            NeoDialogs.showSecretInput(this, "🔑 كلمة المرور", "كلمة المرور", p.password) { pass -> finish(name, url, user, pass, p.macAddress) }
          }
        } else if (isS) {
          NeoDialogs.showInput(this, "📟 ماك اشتراك Stalker", "00:1A:79:XX:XX:XX", p.macAddress) { mac -> finish(name, url, p.username, p.password, mac) }
        } else finish(name, url, p.username, p.password, p.macAddress)
      }
    }
  }

  private fun showQuickPlaylistsPopup() {
    val pls = SecurityVault.getPlaylists(this).toMutableList()
    if (pls.isEmpty()) { askPinIfLocked { startActivity(Intent(this, ActivationActivity::class.java)) }; return }
    val curIdx = SecurityVault.getActiveIndex(this).coerceIn(0, pls.lastIndex)
    val labels = pls.mapIndexed { idx, p ->
      val badge08 = if(idx!=curIdx) "⚪" else if(TvLists07.lastPlayed==p.id) "🟢 [نشط]" else "◉ [محدد]"
      "$badge08 ${p.name} • ${p.type.uppercase()}"
    }.toTypedArray()
    NeoDialogs.showList(this, "📂 إدارة القوائم (اضغط للتفعيل أو الحذف أو التعديل)", labels, "➕ إضافة قائمة جديدة", { askPinIfLocked { startActivity(Intent(this, ActivationActivity::class.java)) } }) { picked ->
      val chosen = pls[picked]
      NeoDialogs.showList(this, "⚙️ القائمة: ${chosen.name}", arrayOf("✅ تفعيل وتشغيل القائمة", "🗑️ حذف هذه القائمة نهائياً", "✏️ تعديل هذه القائمة")) { actIdx ->
        if (actIdx == 2) { askPinIfLocked { editPlaylist(pls, picked) } } else if (actIdx == 0) { SecurityVault.setActiveIndex(this, picked); TvLists07.lastPlayed = ""; if (picked != curIdx) IptvRepository.clearAllCache(); updateLabel(); refreshHistoryRow(); Toast.makeText(this, "✅ تم التفعيل: ${chosen.name}", Toast.LENGTH_SHORT).show(); openSection("LIVE") }
        else if (actIdx == 1) {
          android.app.AlertDialog.Builder(this).setTitle("حذف التفعيل؟").setMessage(chosen.name)
            .setNegativeButton("إلغاء", null).setPositiveButton("حذف") { _, _ ->
              val items08=SecurityVault.getPlaylists(this).toMutableList()
              val index08=items08.indexOf(chosen)
              if(index08<0 || items08.count{it.id==chosen.id}!=1){
                Toast.makeText(this,"تغيرت القائمة. أعد فتحها",Toast.LENGTH_SHORT).show()
              }else{
                val prev08=SecurityVault.getActiveIndex(this).coerceIn(0,items08.lastIndex)
                items08.removeAt(index08)
                val next08=if(items08.isEmpty())0 else (if(index08<prev08)prev08-1 else prev08).coerceIn(0,items08.lastIndex)
                SecurityVault.savePlaylists(this,items08);SecurityVault.setActiveIndex(this,next08)
                IptvRepository.clearAllCache();updateLabel();refreshHistoryRow()
              }
            }.show()
        }
      }
    }
  }

  private fun updateLabel() {
    val pls = SecurityVault.getPlaylists(this)
    tvStatus.text = if (pls.isNotEmpty()) {
      val p = pls[SecurityVault.getActiveIndex(this).coerceIn(0, pls.lastIndex)]
      "🟢 ${p.name} (${p.type.uppercase()})   •   MAC: ${SecurityVault.getVirtualMac(this)}"
    } else "🟡 MAC: ${SecurityVault.getVirtualMac(this)} • Key: ${SecurityVault.getDeviceKey(this)}"
  }

  override fun onResume() {
    super.onResume(); IptvRepository.prefetchActive(this) /* OMIGA-TURBO-V35 */; ImmersiveHelper.applyLandscapeFullscreen(this); updateLabel(); refreshHistoryRow()
    h.removeCallbacks(clockRun); h.post(clockRun)
    h.removeCallbacks(heroSlideRun); h.postDelayed(heroSlideRun, 600L)
    lifecycleScope.launch { if (IptvRepository.checkGlobalCloudActivation(this@HomeActivity)) { updateLabel(); refreshHistoryRow() } }
  }

  override fun onPause() { super.onPause(); h.removeCallbacks(clockRun); h.removeCallbacks(heroSlideRun) }
  override fun onStop() { if(android.os.Build.VERSION.SDK_INT>=28)com.omiga.proplayer.torrentexperiment.TorrentPilot.stopFor(this); super.onStop() }

  private fun askPinIfLocked(ok: () -> Unit) {
    if (SecurityVault.getPinHash(this).isEmpty()) { ok(); return }
    NeoDialogs.showInput(this, "🔒 حماية التفعيل بكود PIN", "أدخل كود PIN (4 أرقام)", "", true) { pin ->
      if (SecurityVault.verifyPin(this, pin)) ok() else Toast.makeText(this, "كود PIN خاطئ!", Toast.LENGTH_SHORT).show()
    }
  }
}

// ================================================================================
// التطبيقات الستة: تبدأ بفيديو الجنيريك الحقيقي من روابطك بالصوت والصورة الأصلية،
// ثم تعرض قوائم الأفلام وحدها وقوائم المسلسلات وحدها تماماً مثل قائمة الاشتراك!
// ================================================================================
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlatformHubActivity : AppCompatActivity() {
  override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean { SoundHelper.onKey(event); return super.dispatchKeyEvent(event) }
  override fun startActivity(intent: android.content.Intent?, options: android.os.Bundle?) { SoundHelper.transition(); super.startActivity(intent, options) }

  private var introPlayer: ExoPlayer? = null
  private lateinit var catAdapter: GroupAdapter
  private lateinit var posterAdapter: PosterGridAdapter
  private lateinit var loadingBox: View
  private var allModeStreams: List<StreamChannel> = emptyList()
  private var displayedStreams: List<StreamChannel> = emptyList()
  private var isSeriesMode = false
  private var brandCode = "NETFLIX"

  data class HubSpec(val title: String, val logoRes: Int, val rawVideoRes: Int, val matchKeys: List<String>)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this)
    ImmersiveHelper.applyLandscapeFullscreen(this)
    setContentView(R.layout.activity_platform_hub)

    brandCode = intent.getStringExtra("hub_brand") ?: "NETFLIX"
    val spec = when (brandCode) {
      "PRIME" -> HubSpec("PRIME VIDEO", R.drawable.logo_prime_raw, R.raw.intro_prime, listOf("prime", "amazon", "amz", "برايم", "امازون"))
      "DISNEY" -> HubSpec("DISNEY+", R.drawable.logo_disney_raw, R.raw.intro_disney, listOf("disney", "marvel", "pixar", "star wars", "ديزني", "مارفل", "kids", "cartoon", "اطفال", "أطفال", "عائلي"))
      "HBO" -> HubSpec("HBO MAX", R.drawable.logo_hbo_raw, R.raw.intro_hbo, listOf("hbo", "max", "osn", "warner", "dc", "home box"))
      "SHAHID" -> HubSpec("SHAHID VIP • شاهد", R.drawable.logo_shahid_raw, R.raw.intro_shahid, listOf("shahid", "شاهد", "mbc", "arab", "عربي", "مصري", "خليجي", "سوري", "رمضان", "تركي", "مدبلج"))
      "CRUNCHY" -> HubSpec("CRUNCHYROLL", R.drawable.logo_crunchy_raw, R.raw.intro_crunchy, listOf("crunchy", "anime", "انمي", "أنمي", "مانغا", "anim", "japan"))
      else -> HubSpec("NETFLIX", R.drawable.logo_netflix_raw, R.raw.intro_netflix, listOf("netflix", "nf", "نتفلكس", "نتفليكس"))
    }

    val introOverlay = findViewById<View>(R.id.hubIntroOverlay)
    val pvIntro = findViewById<PlayerView>(R.id.pvHubIntroVideo)
    val contentBox = findViewById<View>(R.id.hubContentBox)
    loadingBox = findViewById(R.id.boxHubLoading)

    Glide.with(this).load(spec.logoRes).circleCrop().into(findViewById(R.id.ivHubHeaderIcon))
    findViewById<TextView>(R.id.tvHubHeaderTitle).text = spec.title

    // تشغيل فيديو الجنيريك الحقيقي بالصوت والصورة الأصلية بملء الشاشة عند فتح التطبيق!
    var closing16=false
    fun finishIntroAndShowApp() {
      if(closing16 || isFinishing || isDestroyed)return
      closing16=true
      if (introOverlay.visibility == View.VISIBLE) {
        introPlayer?.stop(); introPlayer?.release(); introPlayer = null
        pvIntro.player = null
        introOverlay.animate().alpha(0f).setDuration(300).withEndAction {
          introOverlay.visibility = View.GONE
          contentBox.visibility = View.VISIBLE
          findViewById<View>(R.id.btnHubTabSeries).requestFocus()
        }.start()
      }
    }

    try {
      introPlayer = ExoPlayer.Builder(this).build().also { exo ->
        pvIntro.player = exo
        val uri = RawResourceDataSource.buildRawResourceUri(spec.rawVideoRes)
        exo.setMediaItem(MediaItem.fromUri(uri))
        exo.addListener(object : Player.Listener {
          override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) finishIntroAndShowApp()
          }
          override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            finishIntroAndShowApp()
          }
        })
        exo.prepare()
        exo.playWhenReady = true
      }
    } catch (_: Exception) { finishIntroAndShowApp() }

    introOverlay.setOnClickListener { finishIntroAndShowApp() }
    // Timeout managed by the attached intro view below.

    // No subscription reads, VOD history or IPTV session writes from these six destinations.
    val area16=findViewById<android.view.View>(R.id.rvHubCategories)
    val host16=area16.parent as android.widget.FrameLayout
    area16.visibility=android.view.View.GONE
    findViewById<android.view.View>(R.id.rvHubPosters).visibility=android.view.View.GONE
    loadingBox.visibility=android.view.View.GONE
    val shelves16=Shelf16(this,brandCode,host16)
    shelf16=shelves16; shelves16.mount()
    introOverlay.postDelayed({if(!isFinishing && !isDestroyed && introOverlay.visibility==android.view.View.VISIBLE)finishIntroAndShowApp()},10000L)
  }

  private var shelf16:Shelf16?=null
  override fun onStop(){shelf16?.leave();introPlayer?.pause();super.onStop()}
  override fun onDestroy() {
    shelf16?.leave();shelf16=null
    introPlayer?.release(); introPlayer = null
    super.onDestroy()
  }
}

class ActivationActivity : AppCompatActivity() {
  private var selectedType = "qr"
  private var pollJob: Job? = null

  override fun onResume() {
    super.onResume()
    if (selectedType == "qr") startCloudAutoPoll()
  }

  override fun onPause() {
    pollJob?.cancel()
    super.onPause()
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this)
    ImmersiveHelper.applyLandscapeFullscreen(this)
    setContentView(R.layout.activity_activation)

    val formBox = findViewById<View>(R.id.formActBox); val qrBox = findViewById<View>(R.id.qrActBox)
    val tvHead = findViewById<TextView>(R.id.tvActHeader)
    val etName = findViewById<EditText>(R.id.etActName); val etHost = findViewById<EditText>(R.id.etActHost)
    val etUser = findViewById<EditText>(R.id.etActUser); val etPass = findViewById<EditText>(R.id.etActPass)
    val etMac = findViewById<EditText>(R.id.etActMac); val etPin = findViewById<EditText>(R.id.etActPin)

    val mac = SecurityVault.getVirtualMac(this)
    val dkey = SecurityVault.getDeviceKey(this)
    val portal = getString(R.string.global_portal_url)
    val fullQrUrl = "$portal/?mac=${URLEncoder.encode(mac, "UTF-8")}&key=$dkey"

    findViewById<TextView>(R.id.tvMacAddr).text = "MAC Address:  $mac"
    findViewById<TextView>(R.id.tvPairingCode).text = "Device Key:  $dkey"
    findViewById<TextView>(R.id.tvDeviceId).text = "الموقع العالمي للتفعيل من أي شبكة:\n$portal"
    findViewById<ImageView>(R.id.ivQrCode).setImageBitmap(QrHelper.makeQr(fullQrUrl))

    fun fixFocus(type: String) {
      etName.nextFocusDownId = R.id.etActHost; etHost.nextFocusUpId = R.id.etActName
      when (type) {
        "xtream" -> {
          etHost.nextFocusDownId = R.id.etActUser; etUser.nextFocusUpId = R.id.etActHost
          etUser.nextFocusDownId = R.id.etActPass; etPass.nextFocusUpId = R.id.etActUser
          etPass.nextFocusDownId = R.id.etActPin; etPin.nextFocusUpId = R.id.etActPass
        }
        "stalker" -> {
          etHost.nextFocusDownId = R.id.etActMac; etMac.nextFocusUpId = R.id.etActHost
          etMac.nextFocusDownId = R.id.etActPin; etPin.nextFocusUpId = R.id.etActMac
        }
        else -> { etHost.nextFocusDownId = R.id.etActPin; etPin.nextFocusUpId = R.id.etActHost }
      }
      etPin.nextFocusDownId = R.id.btnSaveServer
      findViewById<Button>(R.id.btnSaveServer).nextFocusUpId = R.id.etActPin
    }

    fun setTab(type: String) {
      selectedType = type
      findViewById<Button>(R.id.tabActQr).isSelected = (type == "qr")
      findViewById<Button>(R.id.tabActXtream).isSelected = (type == "xtream")
      findViewById<Button>(R.id.tabActM3u).isSelected = (type == "m3u")
      findViewById<Button>(R.id.tabActStalker).isSelected = (type == "stalker")
      val verifyButton = findViewById<Button>(R.id.btnCheckActivation)
      if (type == "qr") {
        verifyButton.visibility = View.VISIBLE
        formBox.visibility = View.GONE
        qrBox.visibility = View.VISIBLE
        startCloudAutoPoll()
        return
      }
      pollJob?.cancel()
      verifyButton.visibility = View.GONE
      formBox.visibility = View.VISIBLE; qrBox.visibility = View.GONE
      etUser.visibility = if (type == "xtream") View.VISIBLE else View.GONE
      etPass.visibility = if (type == "xtream") View.VISIBLE else View.GONE
      etMac.visibility = if (type == "stalker") View.VISIBLE else View.GONE
      if (type == "stalker" && etMac.text.isEmpty()) etMac.setText(mac)
      tvHead.text = when (type) { "stalker" -> "📟 تفعيل Stalker Portal MAC"; "m3u" -> "📂 تفعيل رابط M3U"; else -> "⚡ تفعيل Xtream Codes" }
      etHost.hint = when (type) { "stalker" -> "🌐 رابط البورتال (http://portal.com/c/)"; "m3u" -> "🔗 رابط ملف M3U الكامل"; else -> "🌐 الهوست (http://host.com:8080)" }
      fixFocus(type)
    }

    findViewById<Button>(R.id.tabActQr).setOnClickListener { setTab("qr") }
    findViewById<Button>(R.id.tabActXtream).setOnClickListener { setTab("xtream"); etHost.requestFocus() }
    findViewById<Button>(R.id.tabActM3u).setOnClickListener { setTab("m3u"); etHost.requestFocus() }
    findViewById<Button>(R.id.tabActStalker).setOnClickListener { setTab("stalker"); etHost.requestFocus() }

    findViewById<Button>(R.id.btnCheckActivation).setOnClickListener {
      lifecycleScope.launch {
        if (IptvRepository.checkGlobalCloudActivation(this@ActivationActivity)) {
          Toast.makeText(this@ActivationActivity, "✅ تم استلام التفعيل السحابي بنجاح!", Toast.LENGTH_LONG).show()
          val accepted14=android.os.SystemClock.elapsedRealtime();IptvRepository.prefetchActive(this@ActivationActivity)
          startActivity(Intent(this@ActivationActivity, MainTiviActivity::class.java).putExtra("omiga.start14",accepted14)); finish()
        } else Toast.makeText(this@ActivationActivity, "بانتظار إرسال الباقة من الموقع...", Toast.LENGTH_SHORT).show()
      }
    }

    findViewById<Button>(R.id.btnSaveServer).setOnClickListener {
      val host = etHost.text.toString().trim(); val pin = etPin.text.toString().trim()
      if (host.isEmpty()) { Toast.makeText(this, "⚠️ أدخل الرابط أو الهوست أولاً!", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
      if (pin.isNotEmpty() && pin.length != 4) { Toast.makeText(this, "⚠️ كود الـ PIN اختياري: اتركه فارغاً أو 4 أرقام!", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
      SecurityVault.setPinHash(this, if (pin.length == 4) SecurityVault.sha256(pin) else "")
      val list = SecurityVault.getPlaylists(this).toMutableList()
      list.add(PlaylistConfig(UUID.randomUUID().toString(), etName.text.toString().ifEmpty { "OMIGA 8K VIP" }, selectedType, host, etUser.text.toString().trim(), etPass.text.toString().trim(), etMac.text.toString().trim().ifEmpty { mac }))
      SecurityVault.savePlaylists(this, list); SecurityVault.setActiveIndex(this, list.lastIndex)
      IptvRepository.clearAllCache()
      Toast.makeText(this, "✅ تم التفعيل بنجاح!", Toast.LENGTH_SHORT).show()
      val accepted14=android.os.SystemClock.elapsedRealtime();IptvRepository.prefetchActive(this)
      startActivity(Intent(this, MainTiviActivity::class.java).putExtra("omiga.start14",accepted14)); finish()
    }

    setTab("qr")
  }

  private fun startCloudAutoPoll() {
    pollJob?.cancel()
    pollJob = lifecycleScope.launch {
      while (isActive) {
        if (IptvRepository.checkGlobalCloudActivation(this@ActivationActivity)) {
          Toast.makeText(this@ActivationActivity, "✅ تم تفعيل الجهاز عن بعد بنجاح!", Toast.LENGTH_LONG).show()
          val accepted14=android.os.SystemClock.elapsedRealtime();IptvRepository.prefetchActive(this@ActivationActivity)
          startActivity(Intent(this@ActivationActivity, MainTiviActivity::class.java).putExtra("omiga.start14",accepted14)); finish()
          break
        }
        delay(900L)
      }
    }
  }

  override fun onDestroy() { pollJob?.cancel(); super.onDestroy() }
}

internal object TvLists07 { @Volatile var lastPlayed = "" }

private object Public16 {
  const val title="إدارة الإضافات — Add-ons"
  private const val sc="https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club"
  private val codes=mapOf("NETFLIX" to "nfx","PRIME" to "amp","HBO" to "hbm","DISNEY" to "dnp","SHAHID" to "sha","CRUNCHY" to "cru")
  data class Item(val id:String,val movie:Boolean,val title:String,val image:String,val year:String,val info:String,val rating:String){val type get()=if(movie)"movie" else "series"}
  data class Link(val name:String,val url:String,val direct:Boolean,val torrent:Boolean=false,val fileIndex:Int?=null)
  data class Add(val key:String,val root:String,val name:String,val version:String,val resources:String,val on:Boolean,val cats:List<String>){
    fun has(tag:String)=tag in resources.split(',')
    fun encode()=org.json.JSONObject().put("key",key).put("root",root).put("name",name).put("version",version).put("resources",resources).put("enabled",on).put("cats",org.json.JSONArray(cats))
  }
  private val built=listOf(Add("pw.ers.netflix-catalog",sc,"Streaming Catalogs","1.1.1","catalog",true,emptyList()),Add("com.linvo.cinemeta","https://v3-cinemeta.strem.io","Cinemeta","3.0.14","meta",true,emptyList()),Add("org.stremio.watchhub","https://watchhub.strem.io","WatchHub","1.15.0","stream",true,emptyList()))
  private fun prefs(a:android.content.Context)=a.getSharedPreferences("omiga_addons16",0)
  fun list(a:android.content.Context):List<Add>{
    val raw=prefs(a).getString("config",null)?:return built
    return try{val arr=org.json.JSONArray(raw);(0 until arr.length()).map{i->val r=arr.getJSONObject(i);val c=r.getJSONArray("cats");Add(r.getString("key"),r.getString("root"),r.getString("name"),r.getString("version"),r.getString("resources"),r.getBoolean("enabled"),(0 until c.length()).map{c.getString(it)})}}catch(_:Exception){emptyList()}
  }
  private fun save(a:android.app.Activity,l:List<Add>){val arr=org.json.JSONArray();l.forEach{arr.put(it.encode())};prefs(a).edit().clear().putString("config",arr.toString()).putString("generation",java.util.UUID.randomUUID().toString()).apply();manage(a)}
  fun safe(raw:String):Boolean=try{
    val u=java.net.URI(raw);val h=u.host.orEmpty().lowercase();u.scheme=="https" && u.rawAuthority==u.host && u.userInfo==null && u.fragment==null && raw.length<=2048 && !raw.contains('\\') && h.matches(Regex("[a-z0-9-]+(?:[.][a-z0-9-]+)*[.][a-z]{2,}")) && !h.endsWith(".local") && !h.endsWith(".internal") && !h.endsWith(".localhost") && u.normalize()==u
  }catch(_:Exception){false}
  private val net=okhttp3.OkHttpClient.Builder().dns(object:okhttp3.Dns{
    override fun lookup(hostname:String):List<java.net.InetAddress>{
      val ips=okhttp3.Dns.SYSTEM.lookup(hostname).filter{ip->val b=ip.address;val x=b[0].toInt() and 255;val y=b[1].toInt() and 255
        !ip.isAnyLocalAddress && !ip.isLoopbackAddress && !ip.isLinkLocalAddress && !ip.isSiteLocalAddress && !ip.isMulticastAddress && (if(b.size==16)x in 32..63 else x in 1..223 && !(x==100 && y in 64..127) && !(x==198 && y in 18..19))}
      if(ips.isEmpty())throw java.net.UnknownHostException();return ips
    }
  }).followRedirects(false).followSslRedirects(false).callTimeout(12,java.util.concurrent.TimeUnit.SECONDS).build()
  private fun get(url:String):org.json.JSONObject{
    require(safe(url));val req=okhttp3.Request.Builder().url(url).header("Accept","application/json").build()
    return net.newCall(req).execute().use{r->check(r.isSuccessful);val body=r.body!!;require(body.contentLength()<=4194304L);val src=body.source();require(!src.request(4194305L));org.json.JSONObject(src.readUtf8())}
  }
  private fun clean(s:String)=s.replace(Regex("[\\p{Cc}\\p{Cf}]")," ").trim()
  private fun mapped(name:String):String?{
    val t=name.lowercase().replace(Regex("[^a-z0-9ء-ي]"),"")
    return when(t){"netflix","نتفليكس"->"nfx";"primevideo","amazonprimevideo"->"amp";"disney","disneyplus"->"dnp";"hbomax","hbo"->"hbm";"شاهد","shahid","shahidvip"->"sha";"crunchyroll"->"cru";else->null}
  }
  private fun inspect(root:String):Add{
    require(safe(root) && !root.contains('?') && !root.contains('#'));val m=get("$root/manifest.json");val key=m.getString("id");val n=clean(m.getString("name")).take(50);require(key.matches(Regex("[a-zA-Z0-9_.-]{2,120}")) && n.isNotBlank() && m.optJSONObject("behaviorHints")?.optBoolean("configurationRequired")!=true)
    val resources=m.getJSONArray("resources");val types=m.optJSONArray("types")?.toString().orEmpty();require(types.contains("movie")||types.contains("series"))
    val tags=(0 until resources.length()).map{resources.optJSONObject(it)?.optString("name")?:resources.optString(it)}.filter{it in listOf("catalog","stream","meta")}.distinct().toMutableList()
    val c=m.optJSONArray("catalogs")?:org.json.JSONArray();val cats=ArrayList<String>()
    for(i in 0 until minOf(c.length(),120)){
      val o=c.getJSONObject(i);val code=mapped(o.optString("name"))?:continue;val type=o.optString("type");val id=o.optString("id");if(type in listOf("movie","series") && id.matches(Regex("[A-Za-z0-9_.-]{1,90}")))cats.add("$code:$type:$id")
    }
    if(cats.isEmpty() && root!=sc)tags.remove("catalog");require(tags.isNotEmpty());return Add(key,root,n,clean(m.optString("version")).take(22),tags.joinToString(","),true,cats)
  }
  fun note(a:android.app.Activity,s:String){android.widget.Toast.makeText(a,s,1).show()}
  fun menu(a:android.app.Activity,t:String,items:List<String>,choose:(Int)->Unit){
    if(items.isEmpty()){note(a,"لا توجد نتائج");return}
    val dlg=android.app.AlertDialog.Builder(a,android.R.style.Theme_Material_Dialog_Alert).setTitle(t).setItems(items.toTypedArray()){_,i->choose(i)}.setNegativeButton("رجوع",null).show()
    dlg.listView.selector=android.graphics.drawable.GradientDrawable().apply{setColor(0x553d4727);setStroke(3,0xffffc84a.toInt());cornerRadius=12f};dlg.listView.requestFocus();dlg.listView.setSelection(0)
  }
  fun <T> wait(a:android.app.Activity,title:String,job:()->T,done:(T)->Unit){
    val dialog=android.app.AlertDialog.Builder(a).setMessage(title).setNegativeButton("إلغاء",null).show()
    kotlin.concurrent.thread(isDaemon=true){val res=runCatching{job()};a.runOnUiThread{if(dialog.isShowing && !a.isDestroyed && !a.isFinishing){dialog.dismiss();res.fold({done(it)},{note(a,"تعذّر الاتصال أو أن المصدر غير متوافق. لم يتم تغيير الإعدادات.")})}}}
  }
  private fun verify(a:android.app.Activity,root:String,old:Add?){
    wait(a,"فحص ملف الإضافة…",{val add=inspect(root);require(old==null||old.key==add.key);add}){add->
      val l=list(a);if(l.any{it.root!=root && it.key==add.key}){note(a,"هذه الإضافة مسجلة بعنوان آخر");return@wait}
      val description="${java.net.URI(root).host}\n${add.resources}   •   ${add.version}\nتستقبل الإضافة عنوان IP ومعرّفات الأعمال المطلوبة. لا تُرسل لها قوائم IPTV. أضف فقط مصدرًا موثوقًا ومرخّصًا."
      android.app.AlertDialog.Builder(a).setTitle(add.name).setMessage(description).setPositiveButton("تأكيد وحفظ"){_,_->save(a,l.filterNot{it.root==root}+add.copy(on=old?.on?:true))}.setNegativeButton("إلغاء",null).show()
    }
  }
  fun settings(a:android.app.Activity,normal:()->Unit){menu(a,"إعدادات OMIGA PRO",listOf("الإعدادات العامة",title)){if(it==0)normal() else manage(a)}}
  fun manage(a:android.app.Activity){
    val l=list(a);val actions=listOf("＋ إضافة رابط manifest.json","تحديث بيانات المكتبات عند فتحها","استعادة الإضافات الافتراضية","حول المصادر والخصوصية","اختبار التورنت — فيلم حر")
    menu(a,title,actions+l.map{(if(it.on)"●  " else "○  ")+it.name+"   •   "+it.version}){i->when(i){
      0->{if(l.size>=10){note(a,"الحد الأقصى عشر إضافات");return@menu};val field=android.widget.EditText(a).apply{hint="https://…/manifest.json";inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI;setSingleLine(true);textDirection=3}
        android.app.AlertDialog.Builder(a).setTitle("إضافة عامة موثوقة • دون كلمات مرور أو مفاتيح").setView(field).setPositiveButton("فحص"){_,_->val url=field.text.toString().trim();if(!url.endsWith("/manifest.json") || !safe(url) || '?' in url)note(a,"أدخل رابط HTTPS عامًا ينتهي بـ /manifest.json") else verify(a,url.removeSuffix("/manifest.json"),null)}.setNegativeButton("رجوع",null).show()}
      1->{save(a,l);note(a,"سيتم التحديث عند فتح المنصة")}
      2->android.app.AlertDialog.Builder(a).setMessage("حذف الإضافات المخصّصة وإعادة الإضافات الثلاث؟").setPositiveButton("استعادة"){_,_->save(a,built)}.setNegativeButton("إلغاء",null).show()
      3->android.app.AlertDialog.Builder(a).setTitle(title).setMessage("Streaming Catalogs • فهارس حسب المنصة وليست اشتراكًا.\nCinemeta • بيانات المواسم والحلقات.\nWatchHub • البحث عن عروض مجانية معلنة حسب البلد.\nتتصل هذه الخدمات بالإنترنت وقد تستقبل عنوان الشبكة ومعرّف العمل. يمكن تعطيلها أو حذفها.\nدعم جزئي لـ Stremio: IMDb، فهارس المنصات الست، meta، stream عبر HTTPS. لا يُثبّت كود خارجي.\nبيانات التوفر والصور بحسب المصدر • JustWatch / TMDB / Cinemeta. هذا التطبيق غير معتمد من هذه الخدمات.").setPositiveButton("حسنًا",null).show()
      4->{if(android.os.Build.VERSION.SDK_INT<28)note(a,"تجربة التورنت تتطلب Android 9 أو أحدث") else android.app.AlertDialog.Builder(a).setTitle("اختبار التشغيل فقط")
        .setMessage("سنختبر فيلم Big Buck Bunny الحر، من إنتاج Blender Foundation ورخصة CC BY 3.0. هذا اختبار تقني وليس إضافة إلى مكتبات المنصات. قد يفشل إذا لم يتوفر أقران.")
        .setNegativeButton("رجوع",null).setPositiveButton("متابعة"){_,_->com.omiga.proplayer.torrentexperiment.TorrentPilot.start(a,"0e876ce2a1a504f849ca72a5e2bc07347b3bc957",null){}}.show()}
      else->{val v=l[i-actions.size];menu(a,v.name+" • "+v.resources,listOf(if(v.on)"تعطيل" else "تفعيل","فحص وتحديث الإضافة","حذف")){k->when(k){
        0->save(a,l.map{if(it==v)v.copy(on=!v.on)else it});1->verify(a,v.root,v)
        else->android.app.AlertDialog.Builder(a).setMessage("حذف ${v.name}؟").setPositiveButton("حذف"){_,_->save(a,l-v)}.setNegativeButton("إلغاء",null).show()
      }}}
    }}
  }
  private fun item(o:org.json.JSONObject,type:String):Item?{
    val id=o.optString("id");val name=clean(o.optString("name")).take(130);if(!id.matches(Regex("tt[0-9]{5,12}")) || name.isBlank() || o.optString("type",type)!=type || o.optBoolean("adult"))return null
    val poster=o.optString("poster");val image=if(safe(poster)&&java.net.URI(poster).host in listOf("images.justwatch.com","image.tmdb.org","images.metahub.space","m.media-amazon.com"))poster else ""
    val year=o.optString("year",o.optString("releaseInfo")).take(4).toIntOrNull()?:0
    return Item(id,type=="movie",name,image,if(year in 1880..2100)year.toString() else "",clean(o.optString("description")).take(550),clean(o.optString("imdbRating")).take(4))
  }
  fun fetch(ctx:android.content.Context,brand:String,type:String):Pair<List<Item>,Boolean>{
    val code=codes.getValue(brand);val p=prefs(ctx);val gen=p.getString("generation","");val all=ArrayList<Item>();var failed=false
    for(v in list(ctx).filter{it.on && it.has("catalog")}){
      val id=if(v.root==sc)code else v.cats.firstOrNull{it.startsWith("$code:$type:")}?.substringAfterLast(':')?:continue
      val key="${v.key}:$brand:$type";val now=System.currentTimeMillis();var raw=p.getString(key,"").orEmpty()
      if(raw.isEmpty() || now-p.getLong("time$key",0) !in 0L..14400000L){
        try{val arr=get("${v.root}/catalog/$type/$id.json").getJSONArray("metas");val tiny=org.json.JSONArray()
          for(i in 0 until minOf(arr.length(),200)){val x=item(arr.optJSONObject(i)?:continue,type)?:continue;tiny.put(org.json.JSONObject().put("id",x.id).put("name",x.title).put("poster",x.image).put("year",x.year).put("description",x.info).put("imdbRating",x.rating))}
          raw=tiny.toString();if(p.getString("generation","")==gen)p.edit().putString(key,raw).putLong("time$key",now).apply()
        }catch(_:Exception){failed=true}
      }
      if(raw.isNotEmpty()){val arr=org.json.JSONArray(raw);for(i in 0 until arr.length())item(arr.getJSONObject(i),type)?.let{all.add(it)}}
    }
    val ok=FamilyShield.filterCleanStreams(all.mapIndexed{i,x->StreamChannel(x.id,i+1,x.title,x.image,brand,x.id)}).map{it.id}.toSet()
    return all.filter{it.id in ok}.distinctBy{it.id}.sortedByDescending{it.year} to failed
  }
  fun episodes(a:android.app.Activity,x:Item):List<Pair<String,String>>{
    for(v in list(a).filter{it.on&&it.has("meta")})try{
      val arr=get("${v.root}/meta/series/${x.id}.json").getJSONObject("meta").getJSONArray("videos");val out=ArrayList<Pair<String,String>>()
      for(i in 0 until minOf(arr.length(),5000)){val e=arr.getJSONObject(i);val s=e.optInt("season");val n=e.optInt("episode",e.optInt("number"));if(s>0 && n>0)out.add("${x.id}:$s:$n" to clean(e.optString("name")).take(70))}
      if(out.isNotEmpty())return out.distinctBy{it.first}
    }catch(_:Exception){}
    error("no episodes")
  }
  fun links(a:android.app.Activity,type:String,id:String):List<Link>{
    val out=ArrayList<Link>();var success=false
    for(v in list(a).filter{it.on && it.has("stream")})try{
      val arr=get("${v.root}/stream/$type/$id.json").getJSONArray("streams");success=true
      if(v.root!=built.last().root) for(t in com.omiga.proplayer.torrentexperiment.AddonTorrentParser.parse(org.json.JSONObject().put("streams",arr)))
        out.add(Link("تورنت • ${t.name} • ${t.description}".take(240),t.infoHash,false,true,t.fileIndex))
      for(i in 0 until minOf(80,arr.length())){
        val r=arr.getJSONObject(i);val label=clean(r.optString("name",v.name)).take(60);val desc=r.optString("title")+" "+r.optString("description")
        if(Regex("(?i)rent|buy|subscription|trial|premium|اشتراك|شراء|تأجير").containsMatchIn(desc))continue
        if(v.root==built.last().root && !Regex("(?i)\\bfree\\b|\\bads\\b").containsMatchIn(desc))continue
        val u=r.optString("url");val ext=r.optString("externalUrl");val yt=r.optString("ytId")
        if(safe(u) && v.root!=built.last().root && r.optJSONObject("behaviorHints")?.has("proxyHeaders")!=true){val uri=java.net.URI(u);if(uri.path.lowercase().endsWith(".mp4")||uri.path.lowercase().endsWith(".m3u8")){net.dns.lookup(uri.host);out.add(Link("OMIGA • $label • ${uri.host}",u,true))}}
        if(safe(ext)){val host=java.net.URI(ext).host;net.dns.lookup(host);out.add(Link("خارجي • $label • $host",ext,false))}
        if(yt.matches(Regex("[a-zA-Z0-9_-]{11}")))out.add(Link("YouTube • $label","https://www.youtube.com/watch?v=$yt",false))
      }
    }catch(_:Exception){}
    check(success);return out.distinctBy{it.url+":"+it.fileIndex}.sortedByDescending{it.direct}
  }
}
private class Shelf16(val a:android.app.Activity,val brand:String,val host:android.widget.FrameLayout){
  private val prefs=a.getSharedPreferences("omiga_public16_"+brand,0)
  private val grid=android.widget.GridView(a)
  private val movies=a.findViewById<android.widget.Button>(R.id.btnHubTabMovies)
  private val series=a.findViewById<android.widget.Button>(R.id.btnHubTabSeries)
  private val search=a.findViewById<android.widget.EditText>(R.id.etHubSearch)
  private val note=label(13f);private val empty=label(16f);private val fav=label(14f);private val recent=label(14f);private val all=label(14f)
  private var library=emptyList<Public16.Item>()
  private var visible=listOf<Public16.Item>();private var tab=0;private var busy=true;private var offline=false
  private val gold=0xffffd261.toInt();private val white=0xfff0f3fa.toInt()
  private fun dp(n:Int)=(a.resources.displayMetrics.density*n+0.5f).toInt()
  private fun label(n:Float)=android.widget.TextView(a).apply{gravity=17;textSize=n;setTextColor(-1);maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
  private fun shape(fill:Int,stroke:Int,width:Int)=android.graphics.drawable.GradientDrawable().apply{cornerRadius=dp(8).toFloat();setColor(fill);setStroke(dp(width),stroke)}
  private fun frame(on:Boolean=false)=android.graphics.drawable.StateListDrawable().apply{
    addState(intArrayOf(android.R.attr.state_pressed),shape(0xff554120.toInt(),gold,3))
    addState(intArrayOf(android.R.attr.state_focused),shape(0xff40351e.toInt(),gold,3))
    addState(intArrayOf(android.R.attr.state_selected),shape(0xff40351e.toInt(),gold,3))
    addState(intArrayOf(),shape(if(on)0xff283346.toInt() else 0xff111a29.toInt(),if(on)gold else 0xff263446.toInt(),1))
  }
  private fun weight()=android.widget.LinearLayout.LayoutParams(0,-1,1f).apply{setMargins(dp(3),0,dp(3),0)}
  private fun marked(x:Public16.Item)=prefs.getBoolean("fav_"+x.id,false)
  private fun visited(x:Public16.Item)=prefs.getLong("open_"+x.id,0L)
  private inner class Tile:android.widget.LinearLayout(a){
    val cover=android.widget.ImageView(a).apply{scaleType=android.widget.ImageView.ScaleType.CENTER_CROP}
    val name=label(14f);val badge=label(11f).apply{setTextColor(gold);maxLines=1}
    init{
      orientation=1;setPadding(dp(5),dp(5),dp(5),dp(5));background=frame();isFocusable=false
      val w=(a.resources.displayMetrics.widthPixels-dp(55))/grid.numColumns.coerceAtLeast(2)
      addView(cover,-1,(w*3/2).coerceIn(dp(108),dp(225)));addView(name,-1,dp(40));addView(badge,-1,dp(21))
    }
    fun paint(item:Public16.Item){
      name.text=item.title;val k=if(item.movie)"فيلم" else "مسلسل";badge.text=(if(marked(item))"★   " else "")+k+"  •  "+item.year+"   "+item.rating
      com.bumptech.glide.Glide.with(a).load(item.image).centerCrop().placeholder(R.drawable.custom_logo).into(cover)
    }
  }
  private val adapter=object:android.widget.BaseAdapter(){
    override fun getCount()=visible.size
    override fun getItem(i:Int)=visible[i]
    override fun getItemId(i:Int)=i.toLong()
    override fun getView(i:Int,view:android.view.View?,parent:android.view.ViewGroup):android.view.View=(view as? Tile ?: Tile()).also{it.paint(visible[i])}
  }
  private fun show(reset:Boolean=true){
    val q=search.text.toString().trim();val row=library.filter{(it.title.contains(q,true)||it.year.contains(q)) && when(tab){1->it.movie;2->!it.movie;3->marked(it);4->visited(it)>0L;else->true}}
    visible=if(tab==4)row.sortedByDescending{visited(it)} else row
    movies.text="أفلام ${library.count{it.movie}}";series.text="مسلسلات ${library.count{!it.movie}}"
    listOf(all,movies,series,fav,recent).forEachIndexed{i,v->v.background=frame(i==tab);v.setTextColor(if(i==tab)gold else white)}
    note.text="${visible.size}  •  عمل  "+when{busy->" • تحديث…";offline->" • اتصال جزئي";else->" • فهرس"}
    empty.visibility=if(visible.isEmpty())0 else 8
    empty.text=when{busy->"جارٍ تحميل الفهرس…";q.isNotEmpty()->"لا توجد نتيجة في هذا القسم";tab==1->"لا توجد أفلام في الفهرس الحالي";tab==3->"اضغط مطولًا على عمل لحفظه هنا";tab==4->"لم تفتح أي عمل بعد";else->"لا توجد نتائج • تحقق من إضافات الفهرسة والاتصال"}
    adapter.notifyDataSetChanged();if(reset && visible.isNotEmpty())grid.setSelection(0)
  }
  private fun star(item:Public16.Item){val b=!marked(item);prefs.edit().putBoolean("fav_"+item.id,b).apply();show(false);android.widget.Toast.makeText(a,if(b)"حُفظ في مفضلة المنصة" else "أُزيل من مفضلة المنصة",0).show()}
  private var dialog16:android.app.Dialog?=null
  fun leave(){if(android.os.Build.VERSION.SDK_INT>=28)com.omiga.proplayer.torrentexperiment.TorrentPilot.stopFor(a);dialog16?.dismiss();dialog16=null}
  private fun native16(item:Public16.Item,url:String){
    leave()
    val z=android.app.Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen)
    val surface=androidx.media3.ui.PlayerView(a);val player=androidx.media3.exoplayer.ExoPlayer.Builder(a).build()
    z.setContentView(surface);dialog16=z
    var closed=false
    fun release(){if(!closed){closed=true;surface.player=null;player.release();if(dialog16===z)dialog16=null}}
    z.setOnDismissListener{release()}
    fun failure(){if(!closed){z.dismiss();release();if(!a.isFinishing && !a.isDestroyed)Public16.note(a,"تعذّر تشغيل الرابط. اختر مصدرًا آخر.")}}
    try{
      surface.player=player;surface.useController=true;surface.keepScreenOn=true
      surface.setShowBuffering(androidx.media3.ui.PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
      player.addListener(object:androidx.media3.common.Player.Listener{
        override fun onPlayerError(error:androidx.media3.common.PlaybackException){surface.post{failure()}}
        override fun onIsPlayingChanged(isPlaying:Boolean){if(isPlaying)remember(item)}
      })
      z.show();z.window?.decorView?.systemUiVisibility=5894;surface.requestFocus()
      player.setMediaItem(androidx.media3.common.MediaItem.fromUri(url))
      player.prepare();player.playWhenReady=true
    }catch(_:Exception){failure()}
  }
  private fun remember(item:Public16.Item){prefs.edit().putLong("open_"+item.id,System.currentTimeMillis()).apply();show(false)}
  private fun choose(item:Public16.Item,id:String){
    if(Public16.list(a).none{it.on&&it.has("stream")}){Public16.note(a,"فعّل مصدر مشاهدة من إدارة الإضافات");return}
    Public16.wait(a,"البحث عن مصادر مشاهدة…",{Public16.links(a,item.type,id)}){links->
      if(links.isEmpty())Public16.note(a,"لم تُرجع المصادر عرضًا مجانيًا متوافقًا لهذا العنوان")
      else Public16.menu(a,"اختر المصدر • تحقّق من التوفر في بلدك",links.map{it.name}){i->val link=links[i]
        if(link.torrent){if(android.os.Build.VERSION.SDK_INT<28)Public16.note(a,"تجربة التورنت تتطلب Android 9 أو أحدث") else com.omiga.proplayer.torrentexperiment.TorrentPilot.start(a,link.url,link.fileIndex){remember(item)}}
        else if(link.direct)native16(item,link.url) else try{a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(link.url)));remember(item)}catch(_:Exception){Public16.note(a,"يتطلب هذا المصدر تطبيقًا أو متصفحًا")}
      }
    }
  }
  private fun open(item:Public16.Item){
    val msg="${item.year}    ${if(item.rating.isBlank())"" else "★ "+item.rating}\n${item.info}\n\nالفهرسة لا تعني أن المشاهدة متاحة مجانًا."
    android.app.AlertDialog.Builder(a).setTitle(item.title).setMessage(msg).setNegativeButton("رجوع",null)
      .setNeutralButton(if(marked(item))"إزالة ★" else "حفظ ★"){_,_->star(item)}
      .setPositiveButton(if(item.movie)"بحث عن مصدر" else "المواسم"){_,_->
        if(item.movie)choose(item,item.id) else Public16.wait(a,"جلب الحلقات…",{Public16.episodes(a,item)}){rows->
          val seasons=rows.groupBy{it.first.split(':')[1].toInt()}.toSortedMap();val keys=seasons.keys.toList()
          Public16.menu(a,item.title,keys.map{"الموسم $it"}){j->val seq=seasons.getValue(keys[j]).sortedBy{it.first.substringAfterLast(':').toInt()}
            Public16.menu(a,"الموسم ${keys[j]}",seq.map{"الحلقة ${it.first.substringAfterLast(':')}   •   ${it.second}"}){k->choose(item,seq[k].first)}
          }
        }
      }.show()
  }
  fun mount(){
    val box=android.widget.LinearLayout(a).apply{orientation=1;setPadding(dp(10),dp(2),dp(10),dp(4))}
    val tools=android.widget.LinearLayout(a).apply{orientation=0;layoutDirection=1}
    all.text="الكل";fav.text="★ المفضلة";recent.text="فُتح مؤخرًا";note.setTextColor(0xffc1c9d5.toInt())
    for(v in listOf(all,fav,recent,note))tools.addView(v,weight())
    box.addView(tools,-1,dp(34));host.addView(box,-1,-1)
    val body=android.widget.FrameLayout(a);body.addView(grid,-1,-1);body.addView(empty,-1,-1);box.addView(body,android.widget.LinearLayout.LayoutParams(-1,0,1f))
    grid.apply{numColumns=if(a.resources.configuration.screenWidthDp>=920)6 else 5;verticalSpacing=dp(9);horizontalSpacing=dp(9);setPadding(dp(4),dp(7),dp(4),dp(7));clipToPadding=false;isFocusable=true;selector=android.graphics.drawable.ColorDrawable(0);adapter=this@Shelf16.adapter}
    grid.setOnItemClickListener{_,_,i,_->visible.getOrNull(i)?.let{open(it)}}
    grid.setOnItemLongClickListener{_,_,i,_->visible.getOrNull(i)?.let{star(it)};true}
    listOf(all,movies,series,fav,recent).forEachIndexed{i,v->v.isFocusable=true;v.setOnClickListener{tab=i;show();if(visible.isNotEmpty())grid.requestFocus()}}
    a.findViewById<android.view.View>(R.id.btnHubBack).setOnClickListener{a.finish()}
    search.hint="بحث في المنصة";search.addTextChangedListener(object:android.text.TextWatcher{
      override fun beforeTextChanged(s:CharSequence?,st:Int,c:Int,after:Int){}
      override fun afterTextChanged(s:android.text.Editable?){}
      override fun onTextChanged(s:CharSequence?,st:Int,b:Int,c:Int){show()}
    });show()
    var pending=2
    for(kind in listOf("movie","series"))kotlin.concurrent.thread(isDaemon=true,name="Catalog16"){
      val res=try{Public16.fetch(a.applicationContext,brand,kind)}catch(_:Exception){emptyList<Public16.Item>() to true}
      a.runOnUiThread{if(!a.isFinishing && !a.isDestroyed){
        val focus=if(grid.hasFocus())visible.getOrNull(grid.selectedItemPosition)else null
        pending--;busy=pending>0;offline=offline||res.second
        library=(library+res.first).sortedByDescending{it.year};show(false)
        if(focus!=null)visible.indexOf(focus).takeIf{it>=0}?.let{grid.setSelection(it)}
      }}
    }
  }
}

// Compact only the phone header. Leave the original TV hierarchy and resources untouched.
private fun fitOmigaPhone16(activity:android.app.Activity){
  val cfg=activity.resources.configuration
  val pm=activity.packageManager
  val service=activity.getSystemService(android.content.Context.UI_MODE_SERVICE) as? android.app.UiModeManager
  val tv=android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
  if((cfg.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK)==tv || service?.currentModeType==tv ||
     pm.hasSystemFeature("android.software.leanback") || pm.hasSystemFeature("android.hardware.type.television") ||
     !pm.hasSystemFeature("android.hardware.touchscreen") || cfg.smallestScreenWidthDp>=600)return
  val settings=activity.findViewById<android.view.View>(R.id.btnHomeSettings) ?: return
  val row=settings.parent as? android.widget.LinearLayout ?: return
  val parent=row.parent as? android.widget.LinearLayout ?: return
  if(parent.orientation!=1 || row.orientation!=0 || row.childCount!=13)return
  val expected=intArrayOf(R.id.cardQuran8k,R.id.pillForYou,R.id.cardMainEnter,R.id.cardMovies8k,R.id.cardSeries8k,R.id.btnPlaylistSwitch,R.id.cardFav8k,0,R.id.cardActHub,R.id.cardReloadAll,R.id.cardOwnerInfo,R.id.btnHomeSettings,R.id.tvHomeClock)
  val views=(0..12).map{row.getChildAt(it)}
  if(views.indices.any{expected[it]!=0 && views[it].id!=expected[it]})return
  val labels=(1..6).map{views[it] as android.widget.TextView}
  val density=activity.resources.displayMetrics.density
  fun px(dp:Int)=(dp*density+0.5f).toInt()
  val textSizes=labels.map{it.textSize}
  val tail=android.widget.LinearLayout(activity).apply{orientation=0;gravity=android.view.Gravity.CENTER_VERTICAL;visibility=8}
  parent.addView(tail,parent.indexOfChild(row)+1,android.widget.LinearLayout.LayoutParams(-1,px(44)))
  val clock=views[12] as android.widget.TextView
  clock.setSingleLine(true);clock.ellipsize=android.text.TextUtils.TruncateAt.END
  clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,minOf(clock.textSize,13f*density))
  clock.gravity=android.view.Gravity.CENTER
  val stamp=kotlin.math.ceil(clock.paint.measureText("00:00 PM").toDouble()).toInt()+px(6)
  val timeWidth=stamp.coerceIn(px(62),px(84))
  fun size(v:android.view.View,w:Int,h:Int,end:Int,weight:Float=0f){
    val lp=android.widget.LinearLayout.LayoutParams(w,h,weight);lp.marginEnd=end;v.layoutParams=lp
  }
  val sizes=labels.mapIndexed{i,t->
    t.minimumWidth=0;t.minWidth=0;t.setSingleLine(true);t.ellipsize=android.text.TextUtils.TruncateAt.END
    t.setPadding(0,0,0,0);t.gravity=android.view.Gravity.CENTER
    val s=t.transformationMethod?.getTransformation(t.text,t)?:t.text
    val natural=android.text.Layout.getDesiredWidth(s,t.paint)
    maxOf(px(48),kotlin.math.ceil(natural.toDouble()).toInt()+px(if(i>=4)10 else 8))
  }
  var lastWidth=-1
  fun layoutPhone(width:Int){
    val free=width-row.paddingLeft-row.paddingRight
    if(free<=0 || free==lastWidth)return
    lastWidth=free
    val gap=px(2);val q=px(44);val icon=px(40)
    val usable=free-q-px(4)-gap*6-px(3)
    val one=usable-4*(icon+gap)-timeWidth
    val sum=sizes.sum()
    val split=one<sum*0.92f || one<6*px(48)
    if(split && settings.parent===row){
      for(i in 7..12){row.removeView(views[i]);tail.addView(views[i])}
    }else if(!split && settings.parent===tail){
      for(i in 7..12){tail.removeView(views[i]);row.addView(views[i])}
    }
    tail.visibility=if(split)0 else 8
    size(views[0],q,q,px(4))
    val room=if(split)usable else one
    val ratio=(room.toFloat()/sum).coerceIn(0.01f,1f)
    labels.forEachIndexed{i,t->
      t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,textSizes[i]*ratio.coerceAtLeast(0.86f))
      size(t,(sizes[i]*ratio).toInt(),px(42),gap,1f)
    }
    size(views[7],0,1,0,if(split)1f else 0f)
    val compact=if(split)minOf(icon,((free-timeWidth-gap*4)/4).coerceAtLeast(1)) else icon
    for(i in 8..11){
      val v=views[i];v.minimumWidth=0;v.setPadding(0,0,0,0)
      if(v is android.widget.TextView){v.minWidth=0;v.gravity=17;v.setSingleLine(true)}
      size(v,compact,px(40),gap)
    }
    size(clock,timeWidth,-2,0)
  }
  row.addOnLayoutChangeListener{_,l,_,r,_,_,_,_,_->if(r-l>0 && r-l!=lastWidth+row.paddingLeft+row.paddingRight)row.post{layoutPhone(row.width)}}
  row.post{layoutPhone(row.width)}
}

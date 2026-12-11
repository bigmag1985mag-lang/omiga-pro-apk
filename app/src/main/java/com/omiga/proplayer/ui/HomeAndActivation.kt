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
  private var endCardScheduled = false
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
            if (state == Player.STATE_READY && !endCardScheduled) {
              endCardScheduled = true
              val dur = exo.duration
              val at = if (dur > 0) (dur - 2000L).coerceAtLeast(0L) else 8000L
              watchdog.postDelayed({ showEndCard() }, at)
            }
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

  private fun showEndCard() {
    if (navigated || isFinishing) return
    try {
      val card = findViewById<android.view.View>(R.id.splashEndCard) ?: return
      card.visibility = View.VISIBLE
      card.alpha = 0f
      card.animate().alpha(1f).setDuration(650).start()
      val logo = findViewById<android.view.View>(R.id.ivEndLogo)
      logo?.scaleX = 0.86f; logo?.scaleY = 0.86f
      logo?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(650)?.start()
    } catch (_: Throwable) {}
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
    "MÁQUINAS MORTAIS • 4K UHD Cinema" to R.drawable.hero_4k_1,
    "AVATAR • Pandora 4K IMAX" to R.drawable.hero_4k_2,
    "AVENGERS: ENDGAME • 4K Ultra HD" to R.drawable.hero_4k_4,
    "MÁQUINAS MORTAIS • Action Sci-Fi 4K" to R.drawable.hero_4k_5,
    "THE DARK KNIGHT • Batman 4K" to R.drawable.hero_4k_6,
    "AVATAR: THE WAY OF WATER • 4K UHD" to R.drawable.hero_4k_7,
    "THE BATMAN RISES • 4K Cinema" to R.drawable.hero_4k_9,
    "MÁQUINAS MORTAIS • Epic 4K" to R.drawable.hero_4k_10,
    "AVATAR: FIRE & ASH • 4K HDR" to R.drawable.hero_4k_11,
    "THE AVENGERS • Marvel 4K UHD" to R.drawable.hero_4k_12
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
    findViewById<View>(R.id.btnHomeSettings)?.setOnClickListener { UniversalSettingsCenter.open(this) { updateLabel(); refreshHistoryRow() } }; findViewById<View>(R.id.cardOwnerInfo).setOnClickListener {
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
          val latest = IptvRepository.fetchStreams(pl, ContentMode.MOVIES).filter { it.logo.startsWith("http") }.take(14)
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
    val labels = pls.mapIndexed { idx, p -> "${if (idx == curIdx) "🟢 [نشط] " else "⚪ "}${p.name} • ${p.type.uppercase()}" }.toTypedArray()
    NeoDialogs.showList(this, "📂 إدارة القوائم (اضغط للتفعيل أو الحذف أو التعديل)", labels, "➕ إضافة قائمة جديدة", { askPinIfLocked { startActivity(Intent(this, ActivationActivity::class.java)) } }) { picked ->
      val chosen = pls[picked]
      NeoDialogs.showList(this, "⚙️ القائمة: ${chosen.name}", arrayOf("✅ تفعيل وتشغيل القائمة", "🗑️ حذف هذه القائمة نهائياً", "✏️ تعديل هذه القائمة")) { actIdx ->
        if (actIdx == 2) { askPinIfLocked { editPlaylist(pls, picked) } } else if (actIdx == 0) { SecurityVault.setActiveIndex(this, picked); IptvRepository.clearAllCache(); updateLabel(); refreshHistoryRow(); Toast.makeText(this, "✅ تم التفعيل: ${chosen.name}", Toast.LENGTH_SHORT).show(); openSection("LIVE") }
        else if (actIdx == 1) { askPinIfLocked { pls.removeAt(picked); SecurityVault.savePlaylists(this, pls); SecurityVault.setActiveIndex(this, if (pls.isEmpty()) 0 else SecurityVault.getActiveIndex(this).coerceIn(0, pls.lastIndex)); IptvRepository.clearAllCache(); updateLabel(); refreshHistoryRow(); Toast.makeText(this, "🗑️ تم حذف القائمة!", Toast.LENGTH_SHORT).show() } }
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
    fun finishIntroAndShowApp() {
      if (introOverlay.visibility == View.VISIBLE) {
        introPlayer?.stop(); introPlayer?.release(); introPlayer = null
        pvIntro.player = null
        introOverlay.animate().alpha(0f).setDuration(300).withEndAction {
          introOverlay.visibility = View.GONE
          contentBox.visibility = View.VISIBLE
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
    Handler(Looper.getMainLooper()).postDelayed({ finishIntroAndShowApp() }, 45000L)

    val rvCats = findViewById<RecyclerView>(R.id.rvHubCategories)
    val rvPosters = findViewById<RecyclerView>(R.id.rvHubPosters)
    rvCats.layoutManager = LinearLayoutManager(this)
    rvPosters.layoutManager = GridLayoutManager(this, SecurityVault.getPosterSpan(this))

    // عرض الباقات والقوائم مثل الاشتراك تماماً (الأفلام وحدها والمسلسلات وحدها بدون أي لائحة وهمية!)
    catAdapter = GroupAdapter(emptyList()) { pickedCat ->
      lifecycleScope.launch {
        displayedStreams = withContext(Dispatchers.Default) {
          val list = if (pickedCat.id == "all") allModeStreams else allModeStreams.filter { it.groupName == pickedCat.name }
          if (list.size > 800 && pickedCat.id == "all") list.take(800) else list
        }
        posterAdapter.submit(displayedStreams)
      }
    }
    posterAdapter = PosterGridAdapter(emptyList(), { ch, _ ->
      SecurityVault.saveVodHistory(this, ch)
      PlayerSession.selectedMediaItem = ch
      startActivity(Intent(this, MediaDetailActivity::class.java))
    }, { ch ->
      Toast.makeText(this, if (SecurityVault.toggleFavorite(this, ch.streamUrl)) "⭐ أضيفت للمفضلة" else "أزيلت", Toast.LENGTH_SHORT).show()
    })
    val hubRows = HubRowsAdapter(this) { ch -> SecurityVault.saveVodHistory(this, ch); PlayerSession.selectedMediaItem = ch; startActivity(Intent(this, MediaDetailActivity::class.java)) }
    rvCats.adapter = hubRows
    rvPosters.adapter = posterAdapter

    val btnMov = findViewById<Button>(R.id.btnHubTabMovies)
    val btnSer = findViewById<Button>(R.id.btnHubTabSeries)

    fun loadSubscriptionCatalog(series: Boolean) {
      isSeriesMode = series
      btnMov.setTextColor(if (!series) Color.parseColor("#FFE885") else Color.WHITE)
      btnSer.setTextColor(if (series) Color.parseColor("#FFE885") else Color.WHITE)
      loadingBox.visibility = View.VISIBLE

      lifecycleScope.launch {
        val pls = SecurityVault.getPlaylists(this@PlatformHubActivity)
        val pl = if (pls.isNotEmpty()) pls[SecurityVault.getActiveIndex(this@PlatformHubActivity).coerceIn(0, pls.lastIndex)] else null
        val mode = if (series) ContentMode.SERIES else ContentMode.MOVIES
        val subFetched = if (pl != null) IptvRepository.fetchStreams(pl, mode) else emptyList()
        val freeLegal = LegalCinemaProvider.fetchFreeLegalCatalog(brandCode, series)

        val (groups, initialItems, combinedAll) = withContext(Dispatchers.Default) {
          val matched = subFetched.filter { ch -> spec.matchKeys.any { k -> ch.groupName.contains(k, true) || ch.name.contains(k, true) } }
          val matchedSet = matched.toHashSet()
          val remaining = subFetched.filter { !matchedSet.contains(it) }
          val merged = matched + freeLegal + remaining

          val counts = LinkedHashMap<String, Int>(256)
          for (ch in merged) counts[ch.groupName] = (counts[ch.groupName] ?: 0) + 1
          val grps = ArrayList<CategoryGroup>(counts.size + 1)
          grps.add(CategoryGroup("all", "All (${merged.size})", merged.size))
          for ((gName, cnt) in counts) grps.add(CategoryGroup(gName, gName, cnt))

          val firstShow = if (matched.isNotEmpty()) matched.take(500) else if (freeLegal.isNotEmpty()) freeLegal else merged.take(500)
          Triple(grps, firstShow, merged)
        }

        allModeStreams = combinedAll; hubRows.submit(combinedAll)
        catAdapter.submit(groups)
        displayedStreams = initialItems
        posterAdapter.submit(displayedStreams)
        loadingBox.visibility = View.GONE
      }
    }

    btnMov.setOnClickListener { loadSubscriptionCatalog(false) }
    btnSer.setOnClickListener { loadSubscriptionCatalog(true) }
    findViewById<Button>(R.id.btnHubBack).setOnClickListener { finish() }

    findViewById<EditText>(R.id.etHubSearch).addTextChangedListener(object : TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
      override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {
        val q = s?.toString()?.trim() ?: ""
        posterAdapter.submit(if (q.isEmpty()) displayedStreams else allModeStreams.filter { it.name.contains(q, true) || it.groupName.contains(q, true) }); hubRows.submit(if (q.isEmpty()) allModeStreams else allModeStreams.filter { it.name.contains(q, true) || it.groupName.contains(q, true) })
      }
      override fun afterTextChanged(s: Editable?) {}
    })

    // يبدأ بتحميل قوائم الأفلام الحقيقية فوراً أثناء تشغيل فيديو الجنيريك!
    loadSubscriptionCatalog(false)
  }

  override fun onDestroy() {
    introPlayer?.release(); introPlayer = null
    super.onDestroy()
  }
}

class ActivationActivity : AppCompatActivity() {
    @Volatile private var __omigaPollStop = false
    private var __omigaPollThread: Thread? = null
    private fun __omigaStartFastPoll() {
        __omigaPollStop = false
        if (__omigaPollThread != null && __omigaPollThread!!.isAlive) return
        __omigaPollThread = Thread {
            while (!__omigaPollStop) {
                try {
                    val ok = kotlinx.coroutines.runBlocking {
                        IptvRepository.checkGlobalCloudActivation(this@ActivationActivity)
                    }
                    if (ok) {
                        runOnUiThread {
                            try {
                                startActivity(Intent(this@ActivationActivity, MainTiviActivity::class.java))
                                finish()
                            } catch (_: Exception) {}
                        }
                        return@Thread
                    }
                } catch (_: Exception) {}
                try { Thread.sleep(1200L) } catch (_: InterruptedException) { return@Thread }
            }
        }.apply { isDaemon = true; start() }
    }
    override fun onResume() {
        super.onResume()
        __omigaStartFastPoll()
    }
    override fun onPause() {
        __omigaPollStop = true
        __omigaPollThread?.interrupt()
        __omigaPollThread = null
        super.onPause()
    }

  private var selectedType = "qr"
  private var pollJob: Job? = null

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
      if (type == "qr") { formBox.visibility = View.GONE; qrBox.visibility = View.VISIBLE; startCloudAutoPoll(); return }
      pollJob?.cancel()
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
          startActivity(Intent(this@ActivationActivity, MainTiviActivity::class.java)); finish()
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
      startActivity(Intent(this, MainTiviActivity::class.java)); finish()
    }

    setTab("qr")
  }

  private fun startCloudAutoPoll() {
    pollJob?.cancel()
    pollJob = lifecycleScope.launch {
      while (isActive) {
        if (IptvRepository.checkGlobalCloudActivation(this@ActivationActivity)) {
          Toast.makeText(this@ActivationActivity, "✅ تم تفعيل الجهاز عن بعد بنجاح!", Toast.LENGTH_LONG).show()
          startActivity(Intent(this@ActivationActivity, MainTiviActivity::class.java)); finish()
          break
        }
        delay(1500L)
      }
    }
  }

  override fun onDestroy() { pollJob?.cancel(); super.onDestroy() }
}


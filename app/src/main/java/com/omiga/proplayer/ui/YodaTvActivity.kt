package com.omiga.proplayer.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Message
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.ByteArrayInputStream

class YodaTvActivity : AppCompatActivity() {
  private lateinit var webView: WebView
  private lateinit var progressBar: ProgressBar
  private var customView: View? = null
  private var customCallback: WebChromeClient.CustomViewCallback? = null

  private val targetUrl = "https://yodatv.fr/"
  private val allowedHosts = setOf("yodatv.fr", "www.yodatv.fr")
  private val adDomains = listOf(
    "doubleclick.net", "googlesyndication.com", "adservice.google",
    "popads.net", "popcash.net", "exoclick.com", "juicyads.com",
    "trafficjunky.com", "tsyndicate.com", "hilltopads.com", "propellerads.com",
    "adsterra.com", "onclickalgo.com", "yllix.com", "mgid.com", "taboola.com"
  )

  private fun isAdHost(host: String): Boolean {
    val h = host.lowercase()
    return adDomains.any { h == it || h.endsWith(".$it") }
  }

  private fun emptyResponse(): WebResourceResponse =
    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

  private fun loadBrandBitmap(): Bitmap? {
    try {
      assets.open("kidsart/c0.jpg").use { stream ->
        val bmp = BitmapFactory.decodeStream(stream)
        if (bmp != null) return bmp
      }
    } catch (_: Exception) {}
    return null
  }

  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    @Suppress("DEPRECATION")
    window.decorView.systemUiVisibility =
      View.SYSTEM_UI_FLAG_FULLSCREEN or
        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    val root = FrameLayout(this).apply {
      setBackgroundColor(Color.parseColor("#0B0B0F"))
    }

    val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
      max = 100
      visibility = View.VISIBLE
    }
    progressBar = bar

    CookieManager.getInstance().setAcceptCookie(true)

    val wv = WebView(this).apply {
      setBackgroundColor(Color.WHITE)
      visibility = View.VISIBLE
      alpha = 1f
      settings.javaScriptEnabled = true
      settings.javaScriptCanOpenWindowsAutomatically = false
      settings.setSupportMultipleWindows(true)
      settings.domStorageEnabled = true
      settings.databaseEnabled = true
      settings.cacheMode = WebSettings.LOAD_DEFAULT
      settings.mediaPlaybackRequiresUserGesture = false
      settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
      settings.userAgentString = settings.userAgentString.replace("; wv", "")
      CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

      webViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
          bar.visibility = View.VISIBLE
          view?.visibility = View.VISIBLE
        }

        override fun shouldInterceptRequest(
          view: WebView?,
          request: WebResourceRequest?
        ): WebResourceResponse? {
          val host = request?.url?.host.orEmpty()
          return if (host.isNotEmpty() && isAdHost(host)) emptyResponse() else null
        }

        override fun onPageFinished(view: WebView?, url: String?) {
          bar.visibility = View.GONE
          view?.visibility = View.VISIBLE
          val cleanupJs = """
            (function() {
              try {
                window.open = function() { return null; };
                  try {
                    var style = document.getElementById('omiga_hide_brand');
                    if (!style) {
                      style = document.createElement('style');
                      style.id = 'omiga_hide_brand';
                      style.innerHTML = '.site-logo, .navbar-brand, .brand-logo, img[alt*="yoda" i], img[src*="yoda" i] { opacity: 0 !important; visibility: hidden !important; }';
                      (document.head || document.documentElement).appendChild(style);
                    }
                  } catch (e) {}

                var walker = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT, null, false);
                var n;
                while ((n = walker.nextNode())) {
                  if (n.nodeValue && /yoda/i.test(n.nodeValue)) {
                    n.nodeValue = n.nodeValue.replace(/yoda/gi, 'OMIGA');
                  }
                }
              } catch (e) {}
            })();
          """.trimIndent()
          view?.evaluateJavascript(cleanupJs, null)
        }

        override fun shouldOverrideUrlLoading(
          view: WebView?,
          request: WebResourceRequest?
        ): Boolean {
          val uri = request?.url ?: return true
          val host = uri.host?.lowercase().orEmpty()
          if (host.isNotEmpty() && isAdHost(host)) return true
          val isAllowed = (uri.scheme == "https" || uri.scheme == "http") &&
            allowedHosts.any { host == it || host.endsWith(".$it") }
          return !isAllowed
        }
      }

      webChromeClient = object : WebChromeClient() {
        override fun onCreateWindow(
          view: WebView?,
          isDialog: Boolean,
          isUserGesture: Boolean,
          resultMsg: Message?
        ): Boolean {
          (resultMsg?.obj as? WebView.WebViewTransport)?.webView = null
          resultMsg?.sendToTarget()
          return false
        }

        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = true

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
          bar.progress = newProgress
          if (newProgress >= 100) bar.visibility = View.GONE
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
          if (customView != null) {
            callback?.onCustomViewHidden()
            return
          }
          customView = view
          customCallback = callback
          visibility = View.GONE
          root.addView(view, FrameLayout.LayoutParams(-1, -1))
        }

        override fun onHideCustomView() {
          customView?.let { root.removeView(it) }
          customView = null
          customCallback?.onCustomViewHidden()
          customCallback = null
          visibility = View.VISIBLE
        }
      }
    }
    webView = wv

    val topBarBg = GradientDrawable(
      GradientDrawable.Orientation.LEFT_RIGHT,
      intArrayOf(Color.parseColor("#0B0B0F"), Color.parseColor("#1D1408"), Color.parseColor("#0B0B0F"))
    )
    val topBar = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER_VERTICAL
      background = topBarBg
      setPadding(20, 10, 20, 10)
    }
    val logoView = ImageView(this).apply {
      scaleType = ImageView.ScaleType.CENTER_CROP
      val appIcon = try { applicationInfo.loadIcon(packageManager) } catch (_: Exception) { null }
      if (appIcon != null) setImageDrawable(appIcon) else loadBrandBitmap()?.let { setImageBitmap(it) }
    }
    val brandTitle = TextView(this).apply {
      text = "OMIGA TV"
      textSize = 16f
      setTextColor(Color.parseColor("#FFD700"))
      setPadding(14, 0, 0, 0)
    }
    val btnSkipGate = Button(this).apply {
      text = "تخطي"
      textSize = 12f
      setTextColor(Color.WHITE)
      setBackgroundColor(Color.parseColor("#2A2A3B"))
      setOnClickListener { wv.loadUrl(targetUrl) }
    }
    val btnReload = Button(this).apply {
      text = "↻"
      textSize = 14f
      setTextColor(Color.parseColor("#0B0B0F"))
      setBackgroundColor(Color.parseColor("#D4AF37"))
      setOnClickListener { wv.reload() }
    }
    val btnClose = Button(this).apply {
      text = "✕"
      textSize = 14f
      setTextColor(Color.WHITE)
      setBackgroundColor(Color.parseColor("#3A1D2A"))
      setOnClickListener { finish() }
    }
    topBar.addView(logoView, LinearLayout.LayoutParams(54, 54))
    topBar.addView(brandTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    topBar.addView(btnSkipGate, LinearLayout.LayoutParams(120, 64).apply { marginEnd = 10 })
    topBar.addView(btnReload, LinearLayout.LayoutParams(90, 64).apply { marginEnd = 10 })
    topBar.addView(btnClose, LinearLayout.LayoutParams(90, 64))

    root.addView(wv, FrameLayout.LayoutParams(-1, -1).apply { topMargin = 74 })
    root.addView(topBar, FrameLayout.LayoutParams(-1, 74))
    root.addView(bar, FrameLayout.LayoutParams(-1, 8).apply { topMargin = 74 })
    setContentView(root)
    wv.loadUrl(targetUrl)
  }

  @Deprecated("Deprecated in Java")
  override fun onBackPressed() {
    if (customView != null) {
      customCallback?.onCustomViewHidden()
      customView?.let { (it.parent as? ViewGroup)?.removeView(it) }
      customView = null
      customCallback = null
      if (::webView.isInitialized) webView.visibility = View.VISIBLE
    } else if (::webView.isInitialized && webView.canGoBack()) {
      webView.goBack()
    } else {
      super.onBackPressed()
    }
  }

  override fun onDestroy() {
    if (::webView.isInitialized) {
      (webView.parent as? ViewGroup)?.removeView(webView)
      webView.destroy()
    }
    super.onDestroy()
  }
}

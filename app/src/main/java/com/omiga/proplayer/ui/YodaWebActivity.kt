package com.omiga.proplayer.ui

import android.app.Activity
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient

class YodaWebActivity : Activity() {
  private lateinit var web: WebView
  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    web = WebView(this)
    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.webViewClient = WebViewClient()
    setContentView(web)
    web.loadUrl("https://www.yodatv.fr")
  }
  @Deprecated("Deprecated in Java")
  override fun onBackPressed() {
    if (web.canGoBack()) web.goBack() else super.onBackPressed()
  }
  override fun onDestroy() { web.destroy(); super.onDestroy() }
}

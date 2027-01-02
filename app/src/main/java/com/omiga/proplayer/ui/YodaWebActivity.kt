package com.omiga.proplayer.ui
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Message
import android.view.*
import android.webkit.*
import android.widget.*
import java.io.ByteArrayInputStream

class YodaWebActivity : Activity() {
    private lateinit var web: WebView
    private var full: View? = null
    private var cb: WebChromeClient.CustomViewCallback? = null
    private val bad = listOf("porn", "xxx", "xvideo", "xnxx", "xhamster", "sexcam", "adult", "doubleclick",
        "googlesyndication", "adservice", "popads", "popcash", "propeller", "adsterra", "exoclick", "juicyads",
        "trafficjunky", "onclick", "clickadu", "hilltopads", "monetag", "adskeeper", "mgid", "taboola",
        "outbrain", "1xbet", "melbet", "bet365")

    private fun isBad(h: String) = bad.any { h.contains(it, true) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.setSupportMultipleWindows(true)
        web.settings.javaScriptCanOpenWindowsAutomatically = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (isBad(request.url.host ?: "")) WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return isBad(request.url.host ?: "")
                val h = request.url.host ?: ""
                if (h == "yodatv.fr" || h.endsWith(".yodatv.fr")) return false
                Toast.makeText(this@YodaWebActivity, "تم حجب: " + h, Toast.LENGTH_SHORT).show()
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?) = false

            override fun onShowCustomView(view: View?, callback: WebChromeClient.CustomViewCallback?) {
                val v = view ?: return
                full = v
                cb = callback
                v.setBackgroundColor(Color.BLACK)
                (window.decorView as ViewGroup).addView(v, ViewGroup.LayoutParams(-1, -1))
            }

            override fun onHideCustomView() { closeFull() }
        }
        web.loadUrl("https://www.yodatv.fr")
    }

    private fun closeFull() {
        full?.let { (window.decorView as ViewGroup).removeView(it) }
        full = null
        cb?.onCustomViewHidden()
        cb = null
    }

    @Deprecated("back")
    override fun onBackPressed() {
        if (full != null) closeFull() else if (web.canGoBack()) web.goBack() else finish()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}

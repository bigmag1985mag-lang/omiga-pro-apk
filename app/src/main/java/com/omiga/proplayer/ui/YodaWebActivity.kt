package com.omiga.proplayer.ui
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Message
import android.os.SystemClock
import android.view.*
import android.webkit.*
import android.widget.*
import java.io.ByteArrayInputStream

class YodaWebActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var cursor: CursorView
    private var full: View? = null
    private var cb: WebChromeClient.CustomViewCallback? = null
    private var cursorMode = true
    private var placed = false
    private var synthetic = false
    private val bad = listOf("porn", "xxx", "xvideo", "xnxx", "xhamster", "sexcam", "adult", "doubleclick",
        "googlesyndication", "adservice", "popads", "popcash", "propeller", "adsterra", "exoclick", "juicyads",
        "trafficjunky", "onclick", "clickadu", "hilltopads", "monetag", "adskeeper", "mgid", "taboola",
        "outbrain", "1xbet", "melbet", "bet365")

    private fun isBad(h: String) = bad.any { h.contains(it, true) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private class CursorView(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        var cx = 0f
        var cy = 0f

        init {
            visibility = GONE
            isClickable = false
            isFocusable = false
        }

        override fun onDraw(canvas: Canvas) {
            val d = resources.displayMetrics.density
            p.style = Paint.Style.FILL
            p.color = Color.argb(200, 255, 201, 40)
            canvas.drawCircle(cx, cy, 13f * d, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 3f * d
            p.color = Color.WHITE
            canvas.drawCircle(cx, cy, 13f * d, p)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        web = WebView(this)
        setContentView(web)
        cursor = CursorView(this)
        (window.decorView as ViewGroup).addView(cursor, ViewGroup.LayoutParams(-1, -1))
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
                cursor.bringToFront()
            }

            override fun onHideCustomView() { closeFull() }
        }
        web.loadUrl("https://www.yodatv.fr")
        Toast.makeText(this, "استعمل أسهم الريموت لتحريك المؤشر، وزر OK للنقر، وMENU لإيقاف المؤشر", Toast.LENGTH_LONG).show()
    }

    private fun move(dx: Int, dy: Int, rep: Int) {
        val w = cursor.width.toFloat()
        val h = cursor.height.toFloat()
        if (!placed) { cursor.cx = w / 2; cursor.cy = h / 2; placed = true }
        val step = minOf(dp(60), dp(12) + rep * dp(3)).toFloat()
        val m = dp(40)
        val nx = cursor.cx + dx * step
        val ny = cursor.cy + dy * step
        if (dy > 0 && ny > h - m) web.scrollBy(0, (step * 2).toInt())
        if (dy < 0 && ny < m) web.scrollBy(0, -(step * 2).toInt())
        if (dx > 0 && nx > w - m) web.scrollBy((step * 2).toInt(), 0)
        if (dx < 0 && nx < m) web.scrollBy(-(step * 2).toInt(), 0)
        cursor.cx = nx.coerceIn(0f, w)
        cursor.cy = ny.coerceIn(0f, h)
        cursor.visibility = View.VISIBLE
        cursor.invalidate()
    }

    private fun tap() {
        if (!placed) return
        synthetic = true
        val t = SystemClock.uptimeMillis()
        for (act in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val ev = MotionEvent.obtain(t, SystemClock.uptimeMillis(), act, cursor.cx, cursor.cy, 0)
            ev.source = InputDevice.SOURCE_TOUCHSCREEN
            dispatchTouchEvent(ev)
            ev.recycle()
        }
        synthetic = false
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (k == KeyEvent.KEYCODE_MENU) {
            if (down && e.repeatCount == 0) {
                cursorMode = !cursorMode
                if (!cursorMode) cursor.visibility = View.GONE
                Toast.makeText(this, if (cursorMode) "المؤشر يعمل" else "المؤشر متوقف", Toast.LENGTH_SHORT).show()
            }
            return true
        }
        if (full != null || !cursorMode) return super.dispatchKeyEvent(e)
        when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> { if (down) move(0, -1, e.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) move(0, 1, e.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) move(-1, 0, e.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) move(1, 0, e.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (down && e.repeatCount == 0) tap()
                return true
            }
        }
        return super.dispatchKeyEvent(e)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!synthetic && ev.action == MotionEvent.ACTION_DOWN) cursor.visibility = View.GONE
        return super.dispatchTouchEvent(ev)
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

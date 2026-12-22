package com.hemel.focuslock
import android.app.Activity
import android.net.Uri
import android.os.*
import android.view.*
import android.webkit.*
import android.widget.*

class BrowserActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private var touched = 0L
    private lateinit var w: WebView
    private lateinit var loop: Runnable
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val s = Store(this)
        val t = s.tasks.find { it.id == intent.getStringExtra("id") } ?: return finish()
        val id = videoId(t.target)
        val host = Uri.parse(t.target).host
        val info = TextView(this).apply { textSize = 18f; setPadding(24, 24, 24, 24) }
        w = WebView(this)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        fun ok(u: String) = if (id != null) videoId(u) == id else Uri.parse(u).host?.removePrefix("www.") == host?.removePrefix("www.")
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) =
                r.isForMainFrame && !ok(r.url.toString())
        }
        w.webChromeClient = WebChromeClient()
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; fitsSystemWindows = true
            addView(info); addView(w, -1, -1)
        })
        w.loadUrl(t.target)
        loop = Runnable {
            val d = s.done(t)
            // YouTube changes pages without reloading, so pull the user back
            if (w.url != null && !ok(w.url!!)) w.loadUrl(t.target)
            info.text = "%d:%02d / %d min".format(d / 60, d % 60, t.minutes)
            // YouTube counts only while the right video plays; other pages need recent touch
            w.evaluateJavascript("(function(){var v=document.querySelector('video');return !!v&&!v.paused})()") {
                val active = if (id != null) it == "true" else SystemClock.elapsedRealtime() - touched < 90000
                if (active && ok(w.url ?: "") && hasWindowFocus()) s.tick(t)
            }
            h.postDelayed(loop, 1000)
        }
    }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean { touched = SystemClock.elapsedRealtime(); return super.dispatchTouchEvent(e) }
    override fun onResume() {
        super.onResume(); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (::loop.isInitialized) { w.onResume(); h.post(loop) }
    }
    override fun onPause() { super.onPause(); if (::loop.isInitialized) { h.removeCallbacks(loop); w.onPause() } }
}

package com.hemel.focuslock
import android.app.Activity
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*

class PdfActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private var touched = 0L
    private var page = 0
    private var pdf: PdfRenderer? = null
    private lateinit var loop: Runnable
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val s = Store(this)
        val t = s.tasks.find { it.id == intent.getStringExtra("id") } ?: return finish()
        val r = try { PdfRenderer(contentResolver.openFileDescriptor(Uri.parse(t.target), "r")!!) }
            catch (e: Exception) { Toast.makeText(this, "Cannot open PDF", 1).show(); return finish() }
        pdf = r
        val info = TextView(this).apply { textSize = 18f }
        val img = ImageView(this).apply { adjustViewBounds = true }
        val scroll = ScrollView(this).apply { addView(img) }
        fun show(n: Int) {
            page = n.coerceIn(0, r.pageCount - 1)
            r.openPage(page).use {
                val wd = resources.displayMetrics.widthPixels
                val bm = Bitmap.createBitmap(wd, wd * it.height / it.width, Bitmap.Config.ARGB_8888)
                bm.eraseColor(Color.WHITE)
                it.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                img.setImageBitmap(bm)
            }
            scroll.scrollTo(0, 0)
        }
        fun btn(x: String, step: Int) = Button(this).apply { text = x; setOnClickListener { show(page + step) } }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; fitsSystemWindows = true
            addView(info)
            addView(LinearLayout(context).apply { addView(btn("◀ Prev", -1)); addView(btn("Next ▶", 1)) })
            addView(scroll)
        })
        show(0)
        loop = Runnable {
            val d = s.done(t)
            info.text = "${page + 1}/${r.pageCount} • %d:%02d / ${t.minutes} min".format(d / 60, d % 60)
            if (SystemClock.elapsedRealtime() - touched < 90000 && hasWindowFocus()) s.tick(t)
            h.postDelayed(loop, 1000)
        }
    }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean { touched = SystemClock.elapsedRealtime(); return super.dispatchTouchEvent(e) }
    override fun onResume() { super.onResume(); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (::loop.isInitialized) h.post(loop) }
    override fun onPause() { super.onPause(); if (::loop.isInitialized) h.removeCallbacks(loop) }
    override fun onDestroy() { super.onDestroy(); pdf?.close() }
}

package com.hemel.joymacro

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.util.DisplayMetrics
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

@SuppressLint("ClickableViewAccessibility", "SetTextI18n")
class MacroService : AccessibilityService() {
    companion object { var live = false }
    private val handler = Handler(Looper.getMainLooper())
    private val views = mutableListOf<View>()
    private lateinit var wm: WindowManager
    private var run = 0
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> render() }

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        live = true
        Store.prefs(this).registerOnSharedPreferenceChangeListener(listener)
        render()
    }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        handler.postDelayed({ if (live) render() }, 300)
    }
    override fun onDestroy() {
        live = false
        Store.prefs(this).unregisterOnSharedPreferenceChangeListener(listener)
        clear(); super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    @Suppress("DEPRECATION")
    private fun screen() = DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }
    private fun key() = if (screen().widthPixels > screen().heightPixels) "land" else "port"

    // saved as screen fractions: button x,y, stick x,y, pad x,y
    private fun points(s: JSONObject): List<PointF> {
        val a = s.optJSONArray(key()) ?: s.optJSONArray(if (key() == "land") "port" else "land")
            ?: JSONArray(listOf(.8, .65, .18, .65, .7, .4))
        val m = screen()
        return (0..2).map { PointF(a.getDouble(it * 2).toFloat() * m.widthPixels, a.getDouble(it * 2 + 1).toFloat() * m.heightPixels) }
    }

    private fun clear() { run++; views.forEach { wm.removeView(it) }; views.clear() }

    private fun add(v: View, w: Int, h: Int, c: PointF): WindowManager.LayoutParams {
        val p = WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.LEFT
        p.x = (c.x - w / 2).toInt(); p.y = (c.y - h / 2).toInt()
        if (Build.VERSION.SDK_INT >= 28) p.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        wm.addView(v, p); views.add(v); return p
    }

    private fun render() {
        clear()
        val pref = Store.prefs(this)
        val sessions = Store.list(Store.all(this))
        val editing = sessions.find { it.getInt("id") == pref.getInt("edit", -1) }
        if (editing != null) edit(editing)
        else if (pref.getBoolean("on", false)) sessions.filter { it.getBoolean("on") }.forEach { play(it) }
    }

    private fun draggable(v: View, p: WindowManager.LayoutParams) {
        var dx = 0f; var dy = 0f
        v.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_DOWN) { dx = e.rawX - p.x; dy = e.rawY - p.y }
            if (e.action == MotionEvent.ACTION_MOVE) {
                p.x = (e.rawX - dx).toInt(); p.y = (e.rawY - dy).toInt(); wm.updateViewLayout(v, p)
            }
            true
        }
    }

    private fun center(v: View): PointF {
        val l = IntArray(2); v.getLocationOnScreen(l)
        return PointF(l[0] + v.width / 2f, l[1] + v.height / 2f)
    }

    private fun round(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

    private fun dot(label: String, color: Int, at: PointF): View {
        val v = TextView(this).apply {
            text = label; textSize = 11f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            background = round(color, dp(30).toFloat())
        }
        draggable(v, add(v, dp(56), dp(56), at))
        return v
    }

    private fun edit(s: JSONObject) {
        val pts = points(s)
        val b = dot("Button", 0xDDE5484D.toInt(), pts[0])
        val j = dot("Stick", 0xDD2F6FED.toInt(), pts[1])
        var size = s.getInt("size"); var style = s.getInt("style")
        val pad = JoyView(this, style).apply { alpha = s.getInt("alpha") / 100f }
        val pp = add(pad, dp(size), dp(size), pts[2])
        draggable(pad, pp)
        fun resize(by: Int) {
            size = (size + by).coerceIn(60, 220)
            val d = dp(size) - pp.width
            pp.x -= d / 2; pp.y -= d / 2; pp.width = dp(size); pp.height = dp(size)
            wm.updateViewLayout(pad, pp)
        }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER; background = round(Color.WHITE, dp(28).toFloat()) }
        fun item(t: String, f: () -> Unit) = bar.addView(TextView(this).apply {
            text = t; textSize = 14f; setTextColor(0xFF17202E.toInt()); setPadding(dp(10), dp(12), dp(10), dp(12))
            setOnClickListener { f() }
        })
        item("Smaller") { resize(-10) }
        item("Bigger") { resize(10) }
        item("Style") { style = (style + 1) % STYLES.size; pad.style(style) }
        item("Save") {
            val m = screen(); val k = key()
            val a = JSONArray()
            listOf(center(b), center(j), center(pad)).forEach {
                a.put((it.x / m.widthPixels).toDouble()); a.put((it.y / m.heightPixels).toDouble())
            }
            Store.update(this, s.getInt("id")) { it.put(k, a).put("size", size).put("style", style) }
            Store.prefs(this).edit().putInt("edit", -1).putBoolean("on", true).apply()
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        }
        item("Close") { Store.prefs(this).edit().putInt("edit", -1).apply() }
        draggable(bar, add(bar, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            PointF(screen().widthPixels / 2f, dp(60).toFloat())).also {
            it.x = dp(12); it.y = dp(36); wm.updateViewLayout(bar, it)
        })
    }

    private fun play(s: JSONObject) {
        val pts = points(s)
        val pad = JoyView(this, s.getInt("style")).apply { alpha = s.getInt("alpha") / 100f }
        val size = dp(s.getInt("size"))
        add(pad, size, size, pts[2])
        var sx = 0f; var sy = 0f; var t = 0L
        var x = 0f; var y = 0f; var fired = false
        fun fire(hold: Boolean) {
            var angle = atan2(y, x)
            val ways = intArrayOf(0, 8, 4)[s.getInt("dir")]
            if (ways > 0) { val step = (2 * PI / ways).toFloat(); angle = (angle / step).roundToInt() * step }
            // the game stick moves exactly as far as the finger did
            val len = hypot(x, y)
            val end = PointF(pts[1].x + cos(angle) * len, pts[1].y + sin(angle) * len)
            val id = ++run
            handler.postDelayed({ if (id == run) macro(s, pts[0], pts[1], end, hold, id) }, 40)
        }
        pad.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    val down = ++run; sx = e.rawX; sy = e.rawY; t = e.eventTime; x = 0f; y = 0f; fired = false
                    if (s.optInt("live") == 1) handler.postDelayed({
                        if (down == run && hypot(x, y) > dp(8)) { fired = true; fire(true) }
                    }, s.getInt("hold").toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    x = e.rawX - sx; y = e.rawY - sy
                    val k = min(1f, size * .3f / max(hypot(x, y), 1f))
                    pad.knob(x * k, y * k)
                }
                MotionEvent.ACTION_CANCEL -> pad.knob(0f, 0f)
                MotionEvent.ACTION_UP -> {
                    pad.knob(0f, 0f)
                    x = e.rawX - sx; y = e.rawY - sy
                    if (!fired && hypot(x, y) > dp(8)) fire(e.eventTime - t >= s.getInt("hold"))
                }
            }
            true
        }
    }

    private fun line(a: PointF, b: PointF) = Path().apply {
        moveTo(max(a.x, 0f), max(a.y, 0f)); lineTo(max(b.x, 0f), max(b.y, 0f))
    }

    private fun send(g: GestureDescription, done: () -> Unit) {
        dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) = done()
        }, handler)
    }
    private fun macro(s: JSONObject, button: PointF, stick: PointF, end: PointF, hold: Boolean, id: Int) {
        val g = GestureDescription.Builder()
            .addStroke(StrokeDescription(line(button, button), 0, 20))
            .addStroke(StrokeDescription(line(stick, end), s.getInt("gap").toLong(), s.getInt("swipe").toLong()))
            .build()
        send(g) {
            if (hold) handler.postDelayed({
                if (id == run) {
                    val press = StrokeDescription(line(button, button), 0, 60, true)
                    val push = StrokeDescription(line(stick, end), 0, 60, true)
                    send(two(press, push)) { keep(press, push, button, end, id, false) }
                }
            }, 30)
        }
    }

    private fun two(a: StrokeDescription, b: StrokeDescription) =
        GestureDescription.Builder().addStroke(a).addStroke(b).build()

    // keeps the button and the stick pressed until the next touch
    private fun keep(press: StrokeDescription, push: StrokeDescription, button: PointF, end: PointF, id: Int, odd: Boolean) {
        if (id != run) return
        fun jitter(p: PointF) = line(PointF(p.x + if (odd) 1f else 0f, p.y), PointF(p.x + if (odd) 0f else 1f, p.y))
        val nextPress = press.continueStroke(jitter(button), 0, 100, true)
        val nextPush = push.continueStroke(jitter(end), 0, 100, true)
        send(two(nextPress, nextPush)) { keep(nextPress, nextPush, button, end, id, !odd) }
    }
}

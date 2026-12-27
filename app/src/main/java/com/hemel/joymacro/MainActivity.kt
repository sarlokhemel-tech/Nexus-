package com.hemel.joymacro

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.widget.*

@SuppressLint("SetTextI18n", "UseSwitchCompatOrMaterialCode")
class MainActivity : Activity() {
    private lateinit var page: LinearLayout
    private var open = -1

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(40), dp(20), dp(20)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(0xFFF7F9FC.toInt()); addView(page) })
    }
    override fun onResume() { super.onResume(); draw() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(box: LinearLayout, t: String, size: Float = 14f) =
        box.addView(TextView(this).apply { text = t; textSize = size; setTextColor(0xFF17202E.toInt()); setPadding(0, dp(6), 0, dp(6)) })
    private fun button(box: LinearLayout, t: String, f: () -> Unit) =
        box.addView(Button(this).apply { text = t; isAllCaps = false; setOnClickListener { f() } })
    private fun toggle(box: LinearLayout, t: String, value: Boolean, f: (Boolean) -> Unit) =
        box.addView(Switch(this).apply {
            text = t; textSize = 17f; isChecked = value; setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, v -> f(v) }
        })

    private fun draw() {
        page.removeAllViews()
        val pref = Store.prefs(this)
        text(page, "FlickPad", 30f)
        text(page, "One drag taps a button and swipes your stick.")
        if (!MacroService.live) {
            text(page, "Step 1: turn on FlickPad in Accessibility. It is needed to tap and swipe for you.")
            button(page, "Open Accessibility settings") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        toggle(page, "Show joysticks", pref.getBoolean("on", false)) { pref.edit().putBoolean("on", it).apply() }
        Store.list(Store.all(this)).forEach { card(it.getInt("id"), it) }
        button(page, "Add joystick") { open = Store.create(this); draw() }
        text(page, "Quick drag: tap and flick. Long drag: keep holding the button and stick.\n" +
            "Any other finger on the screen is interrupted while a swipe runs.\n" +
            "Tip: edit Quick Settings and add the FlickPad tile.")
    }

    private fun card(id: Int, s: org.json.JSONObject) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(18).toFloat(); setStroke(dp(1), 0xFFE2E8F0.toInt()) }
        }
        page.addView(box, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, dp(8)) })
        toggle(box, "Joystick $id", s.getBoolean("on")) { v -> Store.update(this, id) { it.put("on", v) } }
        button(box, "Place on screen") {
            if (!MacroService.live) Toast.makeText(this, "Turn on Accessibility first", Toast.LENGTH_SHORT).show()
            else { Store.prefs(this).edit().putInt("edit", id).apply(); moveTaskToBack(true) }
        }
        button(box, if (open == id) "Hide options" else "Options") { open = if (open == id) -1 else id; draw() }
        if (open != id) return
        choice(box, "Design", STYLES, id, "style", s)
        choice(box, "Direction", DIRECTIONS, id, "dir", s)
        choice(box, "Hold mode", arrayOf("After you let go", "While holding (test)"), id, "live", s)
        slider(box, "Swipe time (ms)", id, "swipe", s, 30, 250)
        slider(box, "Delay after tap (ms)", id, "gap", s, 25, 200)
        slider(box, "Hold starts after (ms)", id, "hold", s, 200, 1000)
        slider(box, "Opacity (%)", id, "alpha", s, 20, 100)
        button(box, "Delete joystick") {
            val kept = org.json.JSONArray()
            Store.list(Store.all(this)).filter { it.getInt("id") != id }.forEach { kept.put(it) }
            Store.save(this, kept); draw()
        }
    }

    private fun choice(box: LinearLayout, label: String, items: Array<String>, id: Int, key: String, s: org.json.JSONObject) {
        var now = s.optInt(key)
        val b = Button(this).apply { isAllCaps = false; text = "$label: ${items[now]}" }
        b.setOnClickListener {
            now = (now + 1) % items.size; b.text = "$label: ${items[now]}"
            Store.update(this, id) { it.put(key, now) }
        }
        box.addView(b)
    }

    private fun slider(box: LinearLayout, label: String, id: Int, key: String, s: org.json.JSONObject, lo: Int, hi: Int) {
        val t = TextView(this).apply { text = "$label: ${s.getInt(key)}"; setTextColor(0xFF17202E.toInt()) }
        box.addView(t)
        box.addView(SeekBar(this).apply {
            max = hi - lo; progress = s.getInt(key) - lo
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, p: Int, user: Boolean) { t.text = "$label: ${p + lo}" }
                override fun onStartTrackingTouch(b: SeekBar) {}
                override fun onStopTrackingTouch(b: SeekBar) { Store.update(this@MainActivity, id) { it.put(key, b.progress + lo) } }
            })
        })
    }
}

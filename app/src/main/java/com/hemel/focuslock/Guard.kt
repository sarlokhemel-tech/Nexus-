package com.hemel.focuslock
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import org.json.*

fun Store.guards(): List<JSONObject> {
    val def = """[{"name":"Ultra power saver","pkg":"com.android.systemui","words":["Ultra power saver"],"on":false}]"""
    val a = JSONArray(p.getString("guards", def))
    val list = (0 until a.length()).map { a.getJSONObject(it) }
    if (p.getBoolean("fbAdded", false)) return list
    // Added once: Facebook web opened inside Messenger
    val all = list + listOf("com.facebook.orca", "com.facebook.mlite").map {
        JSONObject().put("name", if (it.endsWith("orca")) "Facebook in Messenger" else "Facebook in Messenger Lite")
            .put("pkg", it).put("words", JSONArray().put("m.facebook.com")).put("web", true).put("on", true) }
    saveGuards(all)
    p.edit().putBoolean("fbAdded", true).apply()
    return all
}
fun Store.saveGuards(g: List<JSONObject>) = p.edit().putString("guards", JSONArray(g).toString()).apply()

// Runs inside the accessibility service: covers a guarded screen and leaves it
class ScreenGuard(private val svc: AccessibilityService, private val s: Store, private val h: Handler) {
    private val wm = svc.getSystemService(WindowManager::class.java)
    private var shield: View? = null
    private var button: View? = null
    private var checked = 0L

    private fun overlay(v: View, size: Int, place: Int) {
        val lp = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        lp.gravity = place
        wm.addView(v, lp)
    }
    private fun roots() = (svc.windows.mapNotNull { it.root } + listOfNotNull(svc.rootInActiveWindow))
        .filter { it.packageName?.toString() != svc.packageName }

    fun scan() {
        if (s.p.getBoolean("capture", false)) return showButton()
        val now = SystemClock.elapsedRealtime()
        if (shield != null || now - checked < 30) return
        checked = now
        val on = s.guards().filter { it.optBoolean("on") }
        if (on.isEmpty()) return
        val roots = roots()
        val hit = on.find { g -> roots.any { root -> root.packageName?.toString() == g.optString("pkg") &&
            g.list("words").all { w -> root.findAccessibilityNodeInfosByText(w).any {
                it.isVisibleToUser && (!g.optBoolean("web") ||
                    (it.text ?: it.contentDescription)?.toString()?.removePrefix("https://")?.startsWith(w) == true) } } &&
            // Web guards need a web page on screen, so a link in a chat message does not trigger them
            (!g.optBoolean("web") || hasWeb(root)) } } ?: return
        block(hit.optString("name"))
    }
    private fun hasWeb(n: AccessibilityNodeInfo): Boolean =
        (n.isVisibleToUser && n.className?.contains("WebView") == true) ||
            (0 until n.childCount).any { i -> n.getChild(i)?.let { hasWeb(it) } == true }
    private fun block(name: String) {
        val v = TextView(svc).apply {
            text = "🔒\n\nProtected screen\n$name"; textSize = 24f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setBackgroundColor(Color.parseColor("#0B1419"))
        }
        overlay(v, -1, Gravity.TOP)
        shield = v
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        h.postDelayed({ svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }, 350)
        h.postDelayed({ svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }, 700)
        h.postDelayed({ wm.removeView(v); shield = null }, 2500)
    }
    private fun showButton() {
        if (button != null) return
        val b = Button(svc).apply { text = "📷 Capture" }
        b.setOnClickListener {
            wm.removeView(b); button = null
            s.p.edit().putBoolean("capture", false).apply()
            h.postDelayed({ capture() }, 300)
        }
        overlay(b, -2, Gravity.END or Gravity.CENTER_VERTICAL)
        button = b
    }
    private fun capture() {
        val out = StringBuilder()
        fun walk(n: AccessibilityNodeInfo) {
            if (!n.isVisibleToUser) return
            val t = (n.text ?: n.contentDescription)?.toString()
            if (!t.isNullOrBlank()) out.append(n.packageName).append(" | ").append(t.replace("\n", " ")).append('\n')
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it) }
        }
        roots().distinct().forEach { walk(it) }
        s.p.edit().putString("dump", out.toString()).apply()
        Toast.makeText(svc, "Captured. Open Sentinel AI → Screen Guard", Toast.LENGTH_LONG).show()
    }
}

private fun Activity.say(x: String) = Toast.makeText(this, x, Toast.LENGTH_LONG).show()

fun Activity.guardMenu(s: Store) {
    val locked = s.busy()
    val g = s.guards()
    val rows = g.map { (if (it.optBoolean("on")) "✅ " else "⬜ ") + it.optString("name") } +
        listOf("📷 Start screen capture", "➕ New guard from last capture", "📄 View / edit last capture")
    AlertDialog.Builder(this).setTitle("Screen Guard").setItems(rows.toTypedArray()) { _, i ->
        when {
            i < g.size -> guardOptions(s, g, i, locked)
            locked -> say("Not available while a lockout is active")
            i == g.size -> { s.p.edit().putBoolean("capture", true).apply(); say("Open any screen and tap 📷 Capture") }
            i == g.size + 1 -> newGuard(s)
            else -> editText("Last capture", s.p.getString("dump", "") ?: "") { s.p.edit().putString("dump", it).apply() }
        }
    }.setPositiveButton("Close", null).show()
}
private fun Activity.editText(title: String, old: String, f: (String) -> Unit) {
    val e = EditText(this).apply { setText(old); textSize = 13f }
    AlertDialog.Builder(this).setTitle(title).setView(ScrollView(this).apply { addView(e) })
        .setPositiveButton("Save") { _, _ -> f(e.text.toString()) }
        .setNeutralButton("Copy") { _, _ -> getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("tree", e.text)) }
        .setNegativeButton("Cancel", null).show()
}
private fun Activity.guardOptions(s: Store, g: List<JSONObject>, i: Int, locked: Boolean) {
    val r = g[i]
    val on = r.optBoolean("on")
    AlertDialog.Builder(this).setTitle(r.optString("name")).setItems(arrayOf(if (on) "Turn OFF" else "Turn ON", "Edit words", "Delete")) { _, w ->
        if (locked && !(w == 0 && !on)) say("Not allowed while a lockout is active")
        else when (w) {
            0 -> { r.put("on", !on); s.saveGuards(g); guardMenu(s) }
            1 -> editText("One per line. All must be on screen", r.list("words").joinToString("\n")) { v ->
                val words = v.lines().map { it.trim() }.filter { it.isNotEmpty() }
                if (words.isNotEmpty()) { r.put("words", JSONArray(words)); s.saveGuards(g) }
            }
            else -> { s.saveGuards(g.filterIndexed { n, _ -> n != i }); guardMenu(s) }
        }
    }.show()
}
private fun Activity.newGuard(s: Store) {
    // The home screen and Sentinel AI itself can never be guarded
    val homes = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }
    val rows = (s.p.getString("dump", "") ?: "").lines().filter { it.contains(" | ") }.distinct()
        .filter { it.substringBefore(" | ") !in homes && it.substringBefore(" | ") != packageName }
    if (rows.isEmpty()) { say("Capture a screen first"); return }
    val sel = mutableListOf<String>()
    AlertDialog.Builder(this).setTitle("Pick words unique to that screen")
        .setMultiChoiceItems(rows.toTypedArray(), null) { _, i, on -> if (on) sel.add(rows[i]) else sel.remove(rows[i]) }
        .setPositiveButton("Create") { _, _ ->
            if (sel.isNotEmpty()) {
                val pkg = sel[0].substringBefore(" | ")
                val words = sel.filter { it.startsWith("$pkg | ") }.map { it.substringAfter(" | ") }
                s.saveGuards(s.guards() + JSONObject().put("name", words[0]).put("pkg", pkg).put("words", JSONArray(words)).put("on", true))
                guardMenu(s)
            }
        }.show()
}

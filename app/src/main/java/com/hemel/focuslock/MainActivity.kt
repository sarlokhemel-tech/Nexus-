package com.hemel.focuslock
import android.app.*
import android.app.admin.DevicePolicyManager
import android.content.*
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.*

class MainActivity : Activity() {
    private lateinit var s: Store
    private lateinit var box: LinearLayout
    private var edit: JSONObject? = null
    private val blue = Color.parseColor("#0288D1")
    override fun onCreate(b: Bundle?) { super.onCreate(b); s = Store(this) }
    override fun onResume() { super.onResume(); draw() }
    override fun onBackPressed() { if (edit != null) { edit = null; draw() } else super.onBackPressed() }

    private fun round(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = 32f }
    private fun text(to: LinearLayout, x: String, size: Float = 16f) =
        TextView(this).apply { text = x; textSize = size; setTextColor(Color.WHITE); setPadding(0, 12, 0, 12) }.also { to.addView(it) }
    private fun button(to: LinearLayout, x: String, color: Int = blue, f: () -> Unit) {
        val v = Button(this).apply { text = x; isAllCaps = false; setTextColor(Color.WHITE); background = round(color); setOnClickListener { f() } }
        to.addView(v, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 8, 0, 8) })
    }
    private fun card(title: String, info: String = "") = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(36, 28, 36, 28); background = round(Color.parseColor("#101E27"))
        text(this, title, 21f)
        if (info.isNotEmpty()) text(this, "ⓘ $info", 13f)
        box.addView(this, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 12, 0, 12) })
    }
    private fun clock(m: Int) = "%d:%02d %s".format((m / 60 % 12).let { if (it == 0) 12 else it }, m % 60, if (m < 720) "AM" else "PM")
    private val dayNames = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    private fun days(r: JSONObject) = if (r.optString("date").isNotEmpty()) "One-time" else
        dayNames.filterIndexed { i, _ -> r.optInt("days", 127) and (1 shl i) != 0 }.joinToString("  ")
    private fun enabledService() = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.contains("$packageName/") == true
    private fun toast(x: String) = Toast.makeText(this, x, Toast.LENGTH_LONG).show()
    private fun apps() = packageManager.getInstalledApplications(0).filter { it.packageName != packageName }
        .map { it.packageName to it.loadLabel(packageManager).toString() + if (it.flags and 1 != 0) " (system)" else "" }
        .sortedBy { it.second.lowercase() }

    private fun draw() {
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 28, 28, 60) }
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.parseColor("#121317")); fitsSystemWindows = true; addView(box) })
        edit?.let { editor(it) } ?: home()
    }
    private fun home() {
        text(box, "🔒 FocusLock", 26f).gravity = Gravity.CENTER
        if (!enabledService()) button(box, "⚠ Turn on Accessibility to start blocking", Color.parseColor("#C62828")) { permissions() }
        s.rules.filter { it.optBoolean("on") }.mapNotNull { s.task(it) }.forEach { t ->
            button(box, "▶ Task: ${t.type}  ${s.done(t) / 60}/${t.minutes} min") { openTask(t) } }
        section("Regular Lockouts", "reg")
        section("Usage Based Lockouts", "use")
        val quick = s.rules.filter { it.optString("kind") == "quick" && s.active(it) }
        val c = card("Quick Lockout")
        quick.forEach { ruleButton(c, it) }
        button(c, "⏱ Start now") {
            val m = intArrayOf(15, 30, 60, 120, 180)
            AlertDialog.Builder(this).setTitle("Cannot be cancelled").setItems(m.map { "$it minutes" }.toTypedArray()) { _, i ->
                val r = JSONObject().put("id", "q").put("kind", "quick").put("name", "Quick lockout").put("mode", 1).put("on", true)
                s.put(r); s.setTime("uq", System.currentTimeMillis() + m[i] * 60000L); draw()
            }.show()
        }
        button(box, "📊 Usage statistics") { stats() }
        button(box, "⚙ Settings") { auth { settings() } }
    }
    private fun section(title: String, kind: String) {
        val c = card(title, if (kind == "reg") "Locks on a fixed schedule." else "Locks automatically after too much usage.")
        val on = s.p.getBoolean("on_$kind", true)
        button(c, if (on) "Section: ON" else "Section: OFF", if (on) blue else Color.DKGRAY) {
            if (s.rules.any { it.optString("kind") == kind && s.active(it) }) toast("A lockout is active")
            else auth { s.p.edit().putBoolean("on_$kind", !on).apply(); draw() }
        }
        button(c, "+") { auth {
            edit = JSONObject().put("id", System.currentTimeMillis().toString()).put("kind", kind).put("on", true)
                .put("from", 360).put("to", 1320).put("days", 127).put("limit", 20).put("dur", 60); draw()
        } }
        s.rules.filter { it.optString("kind") == kind }.forEach { ruleButton(c, it) }
    }
    private fun ruleButton(c: LinearLayout, r: JSONObject) {
        val state = if (s.active(r)) "🔒 LOCKED" else if (r.optBoolean("on")) "On" else "Off"
        val time = if (r.optString("kind") == "quick") "Until " + java.text.DateFormat.getTimeInstance(3).format(s.time("uq"))
            else "${clock(r.optInt("from"))} - ${clock(r.optInt("to"))}\n${days(r)}"
        val tags = "🚫${r.list("apps").size}  🌐${r.list("sites").size}" + (if (r.optInt("brk") > 0) "  ⏸" else "") + (if (r.has("task")) "  🎓" else "")
        button(c, "${r.optString("name")}  •  $state\n$time\n$tags") { auth { edit = JSONObject(r.toString()); draw() } }
    }

    private fun editor(r: JSONObject) {
        val saved = s.rules.find { it.getString("id") == r.getString("id") }
        val t = s.task(r)
        val status = card(if (saved == null) "New Lockout" else "Edit Lockout")
        text(status, "Status: " + when {
            !r.optBoolean("on") -> "disabled"
            saved != null && s.active(saved) -> "lockout active"
            s.scheduled(r) -> "scheduled time is running"
            else -> "waiting for the scheduled time" })
        if (r.optString("kind") == "use") {
            val timed = r.optInt("trig") < 2
            val lim = r.optInt("limit") * (if (timed) 60 else 1)
            val n = s.p.getInt("c" + r.getString("id"), 0)
            text(status, if (timed) "Used: ${n / 60} of ${r.optInt("limit")} min" else "Count: $n of $lim")
            status.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = lim; progress = n })
        }
        if (t != null) button(status, "▶ Task: ${t.type}  ${s.done(t) / 60}/${t.minutes} min") { openTask(t) }
        if (saved != null && s.active(saved)) {
            text(status, "Locked now. Changes are blocked until it ends.")
            val brk = r.optInt("brk"); val key = s.today() + "bd" + r.getString("id")
            if (brk > 0 && !s.p.getBoolean(key, false)) button(status, "Take a $brk min break (once a day)") {
                s.p.edit().putBoolean(key, true).apply(); s.setTime("b" + r.getString("id"), System.currentTimeMillis() + brk * 60000L); draw()
            }
            return
        }
        button(status, "Name: ${r.optString("name")}") { input("Name", r.optString("name")) { r.put("name", it) } }
        toggle(status, "Enabled", r, "on")

        if (r.optString("kind") == "use") {
            val c = card("Usage Rule")
            button(c, "Start a lockout for ${r.optInt("dur")} minutes when…") { number("Lockout minutes", r, "dur") }
            listOf("Screen time of watched apps (min)", "Total screen time (min)", "Watched apps opened (times)", "Screen unlocked (times)")
                .forEachIndexed { q, n -> radio(c, n, r, "trig", q) }
            button(c, "Watched apps (${r.list("watch").size})") { chooseApps(r, "watch") }
            button(c, "…exceeds ${r.optInt("limit")}") { number("Limit", r, "limit") }
            button(c, "…within ${r.optInt("per", 1)} day(s)") { number("Days", r, "per") }
        }
        val time = card(if (r.optString("kind") == "use") "Enforcement Time" else "Schedule")
        button(time, if (r.optString("date").isEmpty()) "◉ Repeat   ○ One-time" else "○ Repeat   ◉ One-time (today)") {
            r.put("date", if (r.optString("date").isEmpty()) s.today() else ""); draw() }
        button(time, "From ${clock(r.optInt("from"))}") { pick(r, "from") }
        button(time, "To ${clock(r.optInt("to"))}") { pick(r, "to") }
        val row = LinearLayout(this).also { time.addView(it) }
        for (i in intArrayOf(1, 2, 3, 4, 5, 6, 0)) {
            val on = r.optInt("days") and (1 shl i) != 0
            val d = TextView(this).apply { text = dayNames[i].take(1); gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                background = round(if (on) blue else Color.DKGRAY); setOnClickListener { r.put("days", r.optInt("days") xor (1 shl i)); draw() } }
            row.addView(d, LinearLayout.LayoutParams(0, 110, 1f).apply { setMargins(4, 8, 4, 8) })
        }
        val a = card("App Blocking")
        listOf("Block chosen apps", "Allow only chosen apps", "Allow lock screen only").forEachIndexed { i, n ->
            button(a, (if (r.optInt("mode") == i) "◉ " else "○ ") + n, if (r.optInt("mode") == i) blue else Color.DKGRAY) { r.put("mode", i); draw() } }
        button(a, "Choose apps (${r.list("apps").size})") { chooseApps(r) }
        val w = card("Website Blocking")
        button(w, if (r.optInt("siteMode") == 0) "Mode: Block these websites" else "Mode: Allow only these websites") { r.put("siteMode", 1 - r.optInt("siteMode")); draw() }
        button(w, "Websites (${r.list("sites").size})") {
            input("One per line, e.g. youtube.com/shorts", r.list("sites").joinToString("\n")) { v ->
                r.put("sites", JSONArray(v.lines().map { it.trim() }.filter { it.isNotEmpty() })) }
        }
        val o = card("Lockout Options")
        button(o, "Breaks: " + if (r.optInt("brk") == 0) "Off" else "${r.optInt("brk")} min") {
            r.put("brk", when (r.optInt("brk")) { 0 -> 5; 5 -> 10; else -> 0 }); draw() }
        toggle(o, "Pause background audio", r, "audio")
        toggle(o, "Hide notifications from blocked apps", r, "hide")
        toggle(o, "Turn on Do Not Disturb", r, "dnd")
        toggle(o, "Silence ringer", r, "silent")
        toggle(o, "Block DNS settings page", r, "dns")
        button(o, (if (r.has("lat")) "☑ " else "☐ ") + "Lock only at this location", Color.DKGRAY) { location(r) }
        if (r.optString("kind") == "reg") {
            button(o, if (t == null) "Unlock by task: Off" else "Remove task") {
                if (t != null) { r.remove("task"); draw() } else {
                    val types = arrayOf("web", "chrome", "pdf", "app")
                    AlertDialog.Builder(this).setItems(arrayOf("Video / link (built-in browser)", "Link (Chrome)", "PDF", "Use an app")) { _, i -> addTask(r, types[i]) }.show()
                }
            }
        }
        button(box, "Save", Color.parseColor("#2E7D32")) {
            if (r.optString("name").isEmpty()) r.put("name", "Lockout")
            s.put(r); edit = null; draw() }
        if (saved != null) button(box, "Duplicate") {
            s.put(JSONObject(r.toString()).put("id", System.currentTimeMillis().toString()).put("name", r.optString("name") + " copy").put("on", false))
            edit = null; draw() }
        if (saved != null) button(box, "Delete", Color.parseColor("#C62828")) { s.remove(r); edit = null; draw() }
    }
    private fun toggle(to: LinearLayout, label: String, r: JSONObject, k: String) =
        button(to, (if (r.optBoolean(k)) "☑ " else "☐ ") + label, Color.DKGRAY) { r.put(k, !r.optBoolean(k)); draw() }
    private fun pick(r: JSONObject, k: String) =
        TimePickerDialog(this, { _, h, m -> r.put(k, h * 60 + m); draw() }, r.optInt(k) / 60, r.optInt(k) % 60, false).show()
    private fun input(title: String, old: String, f: (String) -> Unit) {
        val e = EditText(this).apply { setText(old) }
        AlertDialog.Builder(this).setTitle(title).setView(e).setPositiveButton("OK") { _, _ -> f(e.text.toString().trim()); draw() }.show()
    }
    private fun number(title: String, r: JSONObject, k: String) =
        input(title, r.optInt(k).toString()) { v -> v.toIntOrNull()?.let { if (it > 0) r.put(k, it) } }
    private fun choose(names: Array<String>, r: JSONObject, k: String) =
        AlertDialog.Builder(this).setItems(names) { _, i -> r.put(k, i); draw() }.show()
    private fun chooseApps(r: JSONObject, k: String = "apps") {
        val a = apps(); val sel = r.list(k).toMutableSet()
        AlertDialog.Builder(this).setMultiChoiceItems(a.map { it.second }.toTypedArray(), BooleanArray(a.size) { a[it].first in sel }) { _, i, on ->
            if (on) sel.add(a[i].first) else sel.remove(a[i].first) }
            .setPositiveButton("OK") { _, _ -> r.put(k, JSONArray(sel.toList())); draw() }.show()
    }
    private fun setTask(r: JSONObject, type: String, target: String) = input("Required minutes", "30") { v ->
        r.put("task", JSONObject().put("type", type).put("target", target).put("min", v.toIntOrNull() ?: 30)) }
    private fun addTask(r: JSONObject, type: String) {
        if (type == "app") {
            val a = apps()
            AlertDialog.Builder(this).setItems(a.map { it.second }.toTypedArray()) { _, i -> setTask(r, type, a[i].first) }.show()
        } else if (type == "pdf") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf"), 1)
        } else input("Link (https://...)", "") {
            if (!it.startsWith("https://") || (type == "chrome" && it.contains("youtu"))) toast("Use https. YouTube needs the built-in browser.")
            else setTask(r, type, it)
        }
    }
    override fun onActivityResult(q: Int, res: Int, d: Intent?) {
        val u = d?.data ?: return
        val r = edit ?: return
        contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        setTask(r, "pdf", u.toString())
    }
    private fun openTask(t: Task) {
        if (s.rules.none { it.getString("id") == t.id }) return toast("Save the lockout first")
        try {
            startActivity(when (t.type) {
                "web" -> Intent(this, BrowserActivity::class.java).putExtra("id", t.id)
                "pdf" -> Intent(this, PdfActivity::class.java).putExtra("id", t.id)
                "chrome" -> Intent(Intent.ACTION_VIEW, Uri.parse(t.target)).setPackage(BlockService.CHROME)
                else -> packageManager.getLaunchIntentForPackage(t.target)!!
            })
        } catch (e: Exception) { toast("Cannot open") }
    }
    private fun radio(to: LinearLayout, label: String, r: JSONObject, k: String, v: Int) =
        button(to, (if (r.optInt(k) == v) "◉ " else "○ ") + label, if (r.optInt(k) == v) blue else Color.DKGRAY) { r.put(k, v); draw() }
    private fun auth(f: () -> Unit) {
        val pw = s.p.getString("pw", "")
        if (pw.isNullOrEmpty()) f() else input("Password", "") { if (it == pw) f() else toast("Wrong password") }
    }
    private fun settings() {
        val tamper = s.p.getBoolean("tamper", true); val warn = s.p.getBoolean("warn", true)
        val items = arrayOf("Permissions", "Set or remove password",
            "Block Settings while locked: ${if (tamper) "ON" else "OFF"}", "Usage warnings: ${if (warn) "ON" else "OFF"}")
        AlertDialog.Builder(this).setTitle("Settings").setItems(items) { _, i ->
            when {
                i == 0 -> permissions()
                s.rules.any { s.active(it) } -> toast("A lockout is active")
                i == 1 -> input("New password (empty = none)", "") { s.p.edit().putString("pw", it).apply() }
                i == 2 -> s.p.edit().putBoolean("tamper", !tamper).apply()
                else -> s.p.edit().putBoolean("warn", !warn).apply()
            }
        }.show()
    }
    private fun stats() {
        val pre = s.today() + "st"
        val rows = s.p.all.filterKeys { it.startsWith(pre) }.map { it.key.removePrefix(pre) to (it.value as Int) }.sortedByDescending { it.second }
        val names = rows.take(20).map { (pkg, sec) ->
            val n = try { packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager).toString() } catch (e: Exception) { pkg }
            "$n: ${sec / 60} min" }
        AlertDialog.Builder(this).setTitle("Today: ${rows.sumOf { it.second } / 60} min, ${s.num("unl")} unlocks")
            .setItems(names.toTypedArray(), null).setPositiveButton("OK", null).show()
    }
    private fun location(r: JSONObject) {
        if (r.has("lat")) { r.remove("lat"); r.remove("lng"); draw(); return }
        val perm = android.Manifest.permission.ACCESS_FINE_LOCATION
        if (checkSelfPermission(perm) != 0) {
            requestPermissions(arrayOf(perm, android.Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            return toast("Allow location, choose 'Allow all the time' in App info, then tap again")
        }
        val l = s.here() ?: return toast("Location not available yet. Turn on GPS and retry")
        r.put("lat", l.latitude).put("lng", l.longitude); draw()
    }
    private fun permissions() {
        val items = arrayOf("Accessibility (required)", "Battery: unrestricted", "Device admin (stops uninstall)", "App info: autostart / restricted settings", "Notification access", "Do Not Disturb access")
        val me = Uri.parse("package:$packageName")
        AlertDialog.Builder(this).setTitle("Permissions").setItems(items) { _, i ->
            startActivity(when (i) {
                0 -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                1 -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, me)
                2 -> Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(this, Admin::class.java))
                3 -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me)
                4 -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                else -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            })
        }.show()
    }
}

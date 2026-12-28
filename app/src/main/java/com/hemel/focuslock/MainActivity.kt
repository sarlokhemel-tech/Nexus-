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
    private val surface = Color.parseColor("#182A36")
    private lateinit var bar: LinearLayout
    private var scroll: ScrollView? = null
    private var screen = ""
    private val blue = Color.parseColor("#0288D1")
    override fun onCreate(b: Bundle?) { super.onCreate(b); s = Store(this) }
    override fun onResume() { super.onResume(); draw() }
    override fun onBackPressed() { if (edit != null) { edit = null; draw() } else super.onBackPressed() }

    private fun text(to: LinearLayout, x: String, size: Float = 16f) =
        TextView(this).apply { text = x; textSize = size; setTextColor(Color.WHITE); setPadding(0, 12, 0, 12) }.also { to.addView(it) }
    private fun button(to: LinearLayout, x: String, color: Int = surface, f: () -> Unit) {
        val solid = color != surface && color != Color.DKGRAY
        val v = Button(this).apply {
            text = x; isAllCaps = false; textSize = 15f; setTextColor(Color.WHITE); stateListAnimator = null
            gravity = if (solid) Gravity.CENTER else Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(40, 30, 40, 30); setOnClickListener { f() }
            background = round(if (solid) color else surface, 28f).apply { if (!solid) setStroke(2, Color.parseColor("#2B4252")) }
        }
        to.addView(v, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 8, 0, 8) })
    }
    private fun card(title: String, info: String = "") = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(36, 28, 36, 28); background = round(Color.parseColor("#101E27")).apply { setStroke(2, Color.parseColor("#1F3644")) }
        text(this, title, 21f)
        if (info.isNotEmpty()) text(this, "ⓘ $info", 13f)
        box.addView(this, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 18, 0, 18) })
    }
    private val dayNames = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    private fun days(r: JSONObject) = if (r.optString("date").isNotEmpty()) "One-time" else
        dayNames.filterIndexed { i, _ -> r.optInt("days", 127) and (1 shl i) != 0 }.joinToString("  ")
    private fun enabledService() = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.contains("$packageName/") == true
    private fun toast(x: String) = Toast.makeText(this, x, Toast.LENGTH_LONG).show()
    private fun apps() = packageManager.getInstalledApplications(0).filter { it.packageName != packageName }
        .map { it.packageName to it.loadLabel(packageManager).toString() + if (it.flags and 1 != 0) " (system)" else "" }
        .sortedBy { it.second.lowercase() }

    private fun draw() {
        val key = edit?.optString("id") ?: "home"
        val y = if (key == screen) scroll?.scrollY ?: 0 else 0
        screen = key
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 48) }
        bar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 0, 32, 8) }
        val view = ScrollView(this).apply { addView(box) }
        scroll = view
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; setBackgroundColor(Color.parseColor("#0E1216"))
            addView(view, LinearLayout.LayoutParams(-1, 0, 1f)); addView(bar)
        })
        edit?.let { editor(it) } ?: home()
        view.post { view.scrollTo(0, y) }
    }
    private fun home() {
        dashboard(box, s)
        if (!enabledService()) button(box, "⚠ Turn on Accessibility to start blocking", Color.parseColor("#C62828")) { permissions() }
        val todo = s.rules.filter { it.optBoolean("on") && (it.optString("kind") != "use" || s.active(it)) }.flatMap { s.tasksOf(it) }
        if (todo.isNotEmpty()) card("Today's Tasks").also { c -> todo.forEach { taskButton(c, s, it) } }
        tiles()
        section("🤖  AI Lockouts", "ai")
        section("⏰  Regular Lockouts", "reg")
        section("📈  Usage Based Lockouts", "use")
        val quick = s.rules.filter { it.optString("kind") == "quick" && s.active(it) }
        val c = card("Quick Lockout")
        quick.forEach { ruleButton(c, it) }
        button(c, "⏱  Start now", blue) {
            val m = intArrayOf(15, 30, 60, 120, 180)
            AlertDialog.Builder(this).setTitle("Cannot be cancelled").setItems(m.map { "$it minutes" }.toTypedArray()) { _, i ->
                val r = JSONObject().put("id", "q").put("kind", "quick").put("name", "Quick lockout").put("mode", 1).put("on", true)
                s.put(r); s.setTime("uq", System.currentTimeMillis() + m[i] * 60000L); draw()
            }.show()
        }
        
    }
    private fun tile(x: String, size: Float, colors: IntArray, f: () -> Unit) = TextView(this).apply {
        text = x; textSize = size; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setPadding(20, 40, 20, 40)
        background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, colors).apply { cornerRadius = 48f }
        setOnClickListener { f() }
    }
    private fun tiles() {
        box.addView(tile("✨  Tell your AI what to lock\nAny condition, any time", 18f, intArrayOf(Color.parseColor("#6A1B9A"), Color.parseColor("#1E88E5"))) {
            auth { if (enabledService()) startActivity(Intent(this, AiActivity::class.java).putExtra("plan", true)) else toast("Turn on Accessibility first") }
        }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 12, 0, 12) })
        val items = listOf<Pair<String, () -> Unit>>(
            "💬\nAI Chat" to { startActivity(Intent(this, AiActivity::class.java)) },
            "🗓\nRoutine" to { auth { routineMenu(s) { draw() } } },
            "🛡\nScreen Guard" to { auth { guardMenu(s) } },
            "📊\nStatistics" to { stats() },
            "🔑\nAI Keys" to { auth { aiKeys(s) } },
            "⚙\nSettings" to { auth { settings() } })
        val dark = intArrayOf(Color.parseColor("#1B2E3C"), Color.parseColor("#122029"))
        items.chunked(3).forEach { group ->
            val row = LinearLayout(this)
            box.addView(row)
            group.forEach { (name, go) ->
                row.addView(tile(name, 14f, dark, go), LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(8, 8, 8, 8) })
            }
        }
    }
    private fun nice(d: String) = "${d.substring(6)}/${d.substring(4, 6)}/${d.substring(0, 4)}"
    private fun pickDate(r: JSONObject) {
        val c = java.util.Calendar.getInstance()
        val d = android.app.DatePickerDialog(this, { _, y, mo, day ->
            r.put("till", "%04d%02d%02d".format(java.util.Locale.US, y, mo + 1, day)).put("date", ""); draw()
        }, c[java.util.Calendar.YEAR], c[java.util.Calendar.MONTH], c[java.util.Calendar.DAY_OF_MONTH])
        d.datePicker.minDate = System.currentTimeMillis() - 1000
        d.setButton(DialogInterface.BUTTON_NEUTRAL, "No end date") { _, _ -> r.put("till", ""); draw() }
        d.show()
    }
    private fun saveRule(r: JSONObject) {
        fun save(strict: Boolean) { s.put(r.put("strict", strict)); edit = null; draw() }
        val till = r.optString("till")
        if (till.isEmpty() || till < s.today()) return save(false)
        AlertDialog.Builder(this).setTitle("Until ${nice(till)} you cannot change or delete this")
            .setMessage("It locks every chosen day from ${clock(r.optInt("from"))} to ${clock(r.optInt("to"))}.")
            .setPositiveButton("Commit") { _, _ -> save(false) }
            .setNeutralButton("Commit + lock Settings") { _, _ -> save(true) }
            .setNegativeButton("Cancel", null).show()
    }
    private fun section(title: String, kind: String) {
        val c = card(title, if (kind == "ai") "Only the AI can open it before the end time." else if (kind == "reg") "Locks on a fixed schedule." else "Locks automatically after too much usage.")
        val on = s.p.getBoolean("on_$kind", true)
        button(c, if (on) "Section: ON" else "Section: OFF") {
            if (s.rules.any { it.optString("kind") == kind && (s.active(it) || s.committed(it)) }) toast("A lockout is active")
            else auth { s.p.edit().putBoolean("on_$kind", !on).apply(); draw() }
        }
        button(c, "+  New lockout", blue) { auth {
            edit = JSONObject().put("id", System.currentTimeMillis().toString()).put("kind", kind).put("on", true)
                .put("from", 360).put("to", 1320).put("days", 127).put("limit", 20).put("dur", 60); draw()
        } }
        s.rules.filter { it.optString("kind") == kind }.forEach { ruleButton(c, it) }
    }
    private fun ruleButton(c: LinearLayout, r: JSONObject) {
        val state = if (s.active(r)) "🔒 LOCKED" else if (r.optBoolean("on")) "On" else "Off"
        val time = if (r.optString("kind") == "quick") "Until " + java.text.DateFormat.getTimeInstance(3).format(s.time("uq"))
            else "${clock(r.optInt("from"))} - ${clock(r.optInt("to"))}\n${days(r)}" + if (r.optString("till").isEmpty()) "" else "\n🔐 until ${nice(r.optString("till"))}"
        val tags = "🚫${r.list("apps").size}  🌐${r.list("sites").size}" + (if (r.optInt("brk") > 0) "  ⏸" else "") + (if (s.tasksOf(r).isNotEmpty()) "  🎓${s.tasksOf(r).size}" else "")
        button(c, "${r.optString("name")}  •  $state\n$time\n$tags", if (s.active(r)) Color.parseColor("#8E2F39") else surface) { auth { edit = JSONObject(r.toString()); draw() } }
    }

    private fun editor(r: JSONObject) {
        val saved = s.rules.find { it.getString("id") == r.getString("id") }
        button(box, "←  Back") { edit = null; draw() }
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
        if (saved != null && (s.active(saved) || s.committed(saved))) {
            text(status, "Protected: nothing can be removed or changed until it ends.")
            s.tasksOf(r).forEach { taskButton(status, s, it) }
            if (r.optInt("mode") == 0) button(status, "+ Block more apps") { chooseApps(r, "apps", true) }
            if (r.optInt("siteMode") == 0) button(status, "+ Block more websites") {
                input("Website", "") { v -> if (v.isNotEmpty()) { r.put("sites", JSONArray(r.list("sites") + v)); commit(r) } } }
            // A first task would become a way out, so tasks can only be added to existing ones
            if (s.tasksOf(r).isNotEmpty()) button(status, "+ Add another task") { newTask(r) }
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
        val time = card(if (r.optString("kind") == "use") "Enforcement Time" else "① When to lock")
        val once = r.optString("date").isNotEmpty()
        button(time, (if (once) "○ " else "◉ ") + "Repeat every week (chosen days)", if (once) Color.DKGRAY else blue) { r.put("date", ""); draw() }
        button(time, (if (once) "◉ " else "○ ") + "Only once (today)", if (once) blue else Color.DKGRAY) { r.put("date", s.today()); draw() }
        button(time, "From ${clock(r.optInt("from"))}") { pick(r, "from") }
        button(time, "To ${clock(r.optInt("to"))}") { pick(r, "to") }
        val end = r.optString("till")
        button(time, if (end.isEmpty()) "📅 Lock until date: not set" else "📅 Lock until ${nice(end)}") { pickDate(r) }
        val row = LinearLayout(this).also { time.addView(it) }
        for (i in intArrayOf(1, 2, 3, 4, 5, 6, 0)) {
            val on = r.optInt("days") and (1 shl i) != 0
            val d = TextView(this).apply { text = dayNames[i].take(1); gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                background = round(if (on) blue else Color.DKGRAY); setOnClickListener { r.put("days", r.optInt("days") xor (1 shl i)); draw() } }
            row.addView(d, LinearLayout.LayoutParams(0, 110, 1f).apply { setMargins(4, 8, 4, 8) })
        }
        if (r.optString("kind") == "ai") {
            val ai = r.optJSONObject("ai") ?: JSONObject().put("doc", true).also { r.put("ai", it) }
            val c = card("AI decides the unlock", "These cannot be changed while locked.")
            button(c, "Rule for the AI: ${ai.optString("prompt").take(60)}") { input("When may the AI unlock?", ai.optString("prompt")) { ai.put("prompt", it) } }
            button(c, "About me (${ai.optString("memory").length} characters)") { input("Personal notes", ai.optString("memory")) { ai.put("memory", it) } }
            button(c, "+ Add reference file (PDF not supported; DOCX, TXT)") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 3) }
            button(c, (if (ai.optBoolean("doc")) "☑ " else "☐ ") + "A document or photo is required") { ai.put("doc", !ai.optBoolean("doc")); draw() }
        }
        run {
            val c = card("② Tasks to unlock", "Optional. The lock opens early only when ALL tasks are done.")
            s.tasksOf(r).forEachIndexed { i, t ->
                taskButton(c, s, t)
                button(c, "✏ Edit or remove", Color.DKGRAY) { editTask(r, i) }
            }
            button(c, "+  Add task", blue) { newTask(r) }
        }
        val a = card("③ Apps to block")
        listOf("Block chosen apps", "Allow only chosen apps", "Allow lock screen only").forEachIndexed { i, n ->
            button(a, (if (r.optInt("mode") == i) "◉ " else "○ ") + n, if (r.optInt("mode") == i) blue else Color.DKGRAY) { r.put("mode", i); draw() } }
        if (r.optInt("mode") != 2) button(a, if (r.optInt("mode") == 1) "✅ Apps to keep OPEN (${r.list("apps").size}), all others blocked"
            else "🚫 Apps to BLOCK (${r.list("apps").size})", blue) { chooseApps(r) }
        val w = card("④ Websites")
        button(w, if (r.optInt("siteMode") == 0) "Mode: Block these websites" else "Mode: Allow only these websites") { r.put("siteMode", 1 - r.optInt("siteMode")); draw() }
        button(w, "Websites (${r.list("sites").size})") {
            input("One per line, e.g. youtube.com/shorts", r.list("sites").joinToString("\n")) { v ->
                r.put("sites", JSONArray(v.lines().map { it.trim() }.filter { it.isNotEmpty() })) }
        }
        val o = card("⑤ Extra options")
        button(o, "Breaks: " + if (r.optInt("brk") == 0) "Off" else "${r.optInt("brk")} min") {
            r.put("brk", when (r.optInt("brk")) { 0 -> 5; 5 -> 10; else -> 0 }); draw() }
        toggle(o, "Pause background audio", r, "audio")
        toggle(o, "Hide notifications from blocked apps", r, "hide")
        toggle(o, "Turn on Do Not Disturb", r, "dnd")
        toggle(o, "Silence ringer", r, "silent")
        toggle(o, "Block DNS settings page", r, "dns")
        button(o, (if (r.has("lat")) "☑ " else "☐ ") + "Lock only at this location", Color.DKGRAY) { location(r) }
        val need = missing(r)
        if (need != null) text(bar, "⚠ $need", 13f)
        button(bar, "Save lockout", Color.parseColor(if (need == null) "#2E7D32" else "#455A64")) {
            if (need != null) toast(need) else {
                if (r.optString("name").isEmpty()) r.put("name", "Lockout")
                saveRule(r)
            }
        }
        if (saved != null) button(box, "Duplicate") {
            s.put(JSONObject(r.toString()).put("id", System.currentTimeMillis().toString()).put("name", r.optString("name") + " copy").put("on", false))
            edit = null; draw() }
        if (saved != null) button(box, "Delete", Color.parseColor("#C62828")) { s.remove(r); edit = null; draw() }
    }
    private fun toggle(to: LinearLayout, label: String, r: JSONObject, k: String) {
        to.addView(Switch(this).apply {
            text = label; textSize = 15f; setTextColor(Color.WHITE); setPadding(12, 28, 12, 28); isChecked = r.optBoolean(k)
            setOnCheckedChangeListener { _, on -> r.put(k, on) }
        }, LinearLayout.LayoutParams(-1, -2))
    }
    private fun missing(r: JSONObject): String? = when {
        r.optInt("mode") == 0 && r.list("apps").isEmpty() && r.list("sites").isEmpty() -> "Select at least one app or website to block"
        r.optString("kind") == "use" && r.optInt("trig") % 2 == 0 && r.list("watch").isEmpty() -> "Select the watched apps"
        r.optString("date").isEmpty() && r.optInt("days") == 0 -> "Select at least one day"
        r.optInt("from") == r.optInt("to") -> "From and To cannot be the same"
        r.optInt("mode") == 1 && r.list("apps").isEmpty() -> "Select the apps to keep open"
        r.optString("kind") == "ai" && r.optJSONObject("ai")?.optString("prompt").isNullOrBlank() -> "Write the rule for the AI"
        r.optString("kind") == "ai" && s.p.getString("gkey", "").isNullOrEmpty() && s.p.getString("qkey", "").isNullOrEmpty() -> "Add a Gemini or Groq API key first (home screen)"
        else -> null
    }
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
    private fun chooseApps(r: JSONObject, k: String = "apps", addOnly: Boolean = false) {
        val a = apps(); val sel = r.list(k).toMutableSet()
        AlertDialog.Builder(this).setMultiChoiceItems(a.map { it.second }.toTypedArray(), BooleanArray(a.size) { a[it].first in sel }) { _, i, on ->
            if (on) sel.add(a[i].first) else sel.remove(a[i].first) }
            .setPositiveButton("OK") { _, _ -> r.put(k, JSONArray((if (addOnly) sel + r.list(k) else sel).toList())); if (addOnly) commit(r); draw() }.show()
    }
    private fun setTask(r: JSONObject, type: String, target: String) = input("Required minutes", "30") { v ->
        val old = s.rules.find { it.getString("id") == r.getString("id") }
        // While locked, a task must not open something this lockout blocks
        if (old != null && (s.active(old) || s.committed(old)) && ((type == "app" && s.blocks(old, target)) ||
                (type == "chrome" && s.blocks(old, BlockService.CHROME)))) return@input toast("That app is blocked by this lockout")
        val a = r.optJSONArray("tasks") ?: JSONArray()
        a.put(JSONObject().put("id", System.currentTimeMillis().toString()).put("type", type).put("target", target)
            .put("min", (v.toIntOrNull() ?: 30).coerceIn(1, 1440)))
        r.put("tasks", a); commit(r)
    }
    // While locked, additions are saved at once
    private fun commit(r: JSONObject) {
        val old = s.rules.find { it.getString("id") == r.getString("id") }
        if (old != null && (s.active(old) || s.committed(old))) s.put(r)
    }
    private fun newTask(r: JSONObject) {
        val types = arrayOf("web", "chrome", "pdf", "app")
        AlertDialog.Builder(this).setItems(arrayOf("Video / link (built-in browser)", "Link (Chrome)", "PDF", "Use an app")) { _, i -> addTask(r, types[i]) }.show()
    }
    private fun editTask(r: JSONObject, i: Int) {
        val a = r.getJSONArray("tasks")
        AlertDialog.Builder(this).setItems(arrayOf("Change minutes", "Remove")) { _, w ->
            if (w == 0) input("Required minutes", a.getJSONObject(i).optInt("min").toString()) { v ->
                v.toIntOrNull()?.let { if (it in 1..600) a.getJSONObject(i).put("min", it) } }
            else { a.remove(i); draw() }
        }.show()
    }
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
        if (q == 3) {
            try {
                val ai = r.getJSONObject("ai")
                val doc = readDoc(u)
                if (doc.images.isNotEmpty()) toast("Use a DOCX or text file")
                else ai.put("memory", ai.optString("memory") + "\n" + doc.text)
            } catch (e: Exception) { toast("Cannot read file") }
            draw(); return
        }
        contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        setTask(r, "pdf", u.toString())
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
                s.busy() -> toast("A lockout is active")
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

package com.hemel.focuslock
import android.app.*
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.provider.MediaStore
import android.text.InputType
import android.widget.*
import org.json.*
import java.text.SimpleDateFormat
import java.util.*

// A committed lockout cannot be edited or removed until its end date
fun Store.committed(r: JSONObject) = r.optBoolean("on") && r.optString("till").let { it.isNotEmpty() && today() <= it }
fun Store.busy() = rules.any { active(it) || committed(it) }

private fun Activity.ask(title: String, type: Int, f: (String) -> Unit) {
    val e = EditText(this).apply { inputType = type }
    AlertDialog.Builder(this).setTitle(title).setView(e).setPositiveButton("Next") { _, _ -> f(e.text.toString().trim()) }.show()
}
private fun Activity.time(title: String, start: Int, f: (Int) -> Unit) =
    TimePickerDialog(this, { _, h, m -> f(h * 60 + m) }, start / 60, start % 60, false).apply { setTitle(title); setMessage(title) }.show()

fun Activity.routineMenu(s: Store, done: () -> Unit) {
    AlertDialog.Builder(this).setTitle("AI Guard routine").setItems(arrayOf("✨ Plan my day with AI", "＋ Add a task myself")) { _, i ->
        if (i == 0) startActivity(Intent(this, AiActivity::class.java).putExtra("plan", true))
        else ask("What must be done?", InputType.TYPE_CLASS_TEXT) { title ->
            if (title.isNotEmpty()) time("Remind me at", 420) { remind -> time("Deadline (phone locks if not done)", remind + 60) { due ->
                if (due > remind && due < 1439) commitDialog(s, listOf(Triple(title, remind, due)), done)
                else Toast.makeText(this, "The deadline must be later the same day", 1).show()
            } }
        }
    }.show()
}

// items: title, reminder minute, deadline minute
fun Activity.commitDialog(s: Store, items: List<Triple<String, Int, Int>>, done: () -> Unit) {
    if (s.p.getString("gkey", "").isNullOrEmpty() && s.p.getString("qkey", "").isNullOrEmpty())
        return Toast.makeText(this, "Add a Gemini or Groq API key first", 1).show()
    ask("For how many days?", InputType.TYPE_CLASS_NUMBER) { v ->
        val days = (v.toIntOrNull() ?: 0).coerceAtLeast(1)
        val last = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, days - 1) }.time
        val till = SimpleDateFormat("yyyyMMdd", Locale.US).format(last)
        val list = items.joinToString("\n") { "• ${it.first}: ${clock(it.second)} → ${clock(it.third)}" }
        fun save(strict: Boolean) {
            // Camera stays open so that proof can be photographed
            val cameras = packageManager.queryIntentActivities(Intent(MediaStore.ACTION_IMAGE_CAPTURE), 0).map { it.activityInfo.packageName }
                .ifEmpty { listOf("com.huawei.camera", "com.android.camera") }
            items.forEachIndexed { n, t ->
                val prompt = "Daily task: ${t.first}. It is due by ${clock(t.third)}. Approve only after seeing real proof, made today, that it was done."
                s.put(JSONObject().put("id", "${System.currentTimeMillis()}$n").put("kind", "ai").put("name", t.first).put("on", true)
                    .put("remind", t.second).put("from", t.third).put("to", 1439).put("days", 127).put("till", till).put("strict", strict)
                    .put("mode", 1).put("apps", JSONArray(cameras)).put("ai", JSONObject().put("prompt", prompt).put("doc", true)))
            }
            if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 5)
            done()
        }
        AlertDialog.Builder(this).setTitle("Until $till you cannot change or delete this")
            .setMessage("$list\n\nA missed deadline locks all apps except the camera until the AI approves or the day ends. Phone calls stay open.")
            .setPositiveButton("Commit") { _, _ -> save(false) }
            .setNeutralButton("Commit + lock Settings") { _, _ -> save(true) }
            .setNegativeButton("Cancel", null).show()
    }
}

fun Activity.dashboard(box: LinearLayout, s: Store) {
    fun label(to: LinearLayout, x: String, size: Float, color: Int = Color.WHITE) =
        to.addView(TextView(this).apply { text = x; textSize = size; setTextColor(color); setPadding(0, 6, 0, 6) })
    fun panel(shape: GradientDrawable) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(44, 36, 44, 36); background = shape
        box.addView(this, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 12, 0, 12) })
    }
    val c = Calendar.getInstance()
    val now = c[Calendar.HOUR_OF_DAY] * 60 + c[Calendar.MINUTE]
    val tasks = s.rules.filter { it.has("remind") && it.optBoolean("on") && (it.optString("till").isEmpty() || s.today() <= it.optString("till")) }
        .sortedBy { it.optInt("from") }
    fun done(r: JSONObject) = s.p.getBoolean(s.today() + "ok" + r.optString("id"), false)
    val hero = panel(GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.parseColor("#1565C0"), Color.parseColor("#00796B"))).apply { cornerRadius = 48f })
    label(hero, SimpleDateFormat("EEEE, d MMMM", Locale.US).format(Date()), 14f)
    label(hero, "Sentinel AI", 32f)
    val watching = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.contains("$packageName/") == true
    label(hero, if (watching) "👁 AI is watching over your plan" else "⚠ Not watching: turn on Accessibility", 14f)
    val locked = s.rules.count { s.active(it) }
    label(hero, if (locked == 0) "Nothing is locked right now" else "🔒 $locked lockout(s) active", 15f)
    if (tasks.isEmpty()) return
    val finished = tasks.count { done(it) }
    label(hero, "$finished of ${tasks.size} tasks done today", 15f)
    hero.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = tasks.size; progress = finished })
    tasks.forEach { r ->
        val from = r.optInt("remind")
        val due = r.optInt("from")
        val (status, color) = when {
            done(r) -> "✅ Done" to "#66BB6A"
            now >= due -> "🔒 Overdue: show your proof" to "#EF5350"
            now >= from -> "⏳ ${due - now} min left" to "#FFB74D"
            else -> "Starts at ${clock(from)}" to "#90A4AE"
        }
        val row = panel(round(Color.parseColor("#14242E")).apply { setStroke(3, Color.parseColor(color)) })
        label(row, r.optString("name"), 19f)
        label(row, "${clock(from)} → ${clock(due)}", 14f, Color.LTGRAY)
        label(row, status, 15f, Color.parseColor(color))
        row.setOnClickListener { startActivity(Intent(this, AiActivity::class.java).putExtra("id", r.optString("id"))) }
    }
}

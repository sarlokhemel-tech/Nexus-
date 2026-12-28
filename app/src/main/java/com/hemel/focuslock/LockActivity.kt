package com.hemel.focuslock
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.*

fun round(c: Int, radius: Float = 40f) = GradientDrawable().apply { setColor(c); cornerRadius = radius }
fun clock(m: Int) = "%d:%02d %s".format((m / 60 % 12).let { if (it == 0) 12 else it }, m % 60, if (m < 720) "AM" else "PM")
fun Activity.taskName(t: Task) = when (t.type) {
    "pdf" -> "PDF document"
    "app" -> try { packageManager.getApplicationInfo(t.target, 0).loadLabel(packageManager).toString() } catch (e: Exception) { t.target }
    else -> t.target.removePrefix("https://").take(40)
}
fun Activity.openTask(t: Task) {
    if (Store(this).tasks.none { it.id == t.id }) return Toast.makeText(this, "Save the lockout first", 1).show()
    try {
        startActivity(when (t.type) {
            "web" -> Intent(this, BrowserActivity::class.java).putExtra("id", t.id)
            "pdf" -> Intent(this, PdfActivity::class.java).putExtra("id", t.id)
            "chrome" -> Intent(Intent.ACTION_VIEW, android.net.Uri.parse(t.target)).setPackage(BlockService.CHROME)
            else -> packageManager.getLaunchIntentForPackage(t.target)!!
        })
    } catch (e: Exception) { Toast.makeText(this, "Cannot open", 1).show() }
}
fun Activity.taskButton(to: LinearLayout, s: Store, t: Task) {
    val done = s.over(t)
    val b = Button(this).apply {
        text = "${if (done) "✅" else "▶"}  ${taskName(t)}\n${minOf(s.done(t) / 60, t.minutes)} of ${t.minutes} min"
        isAllCaps = false; setTextColor(Color.WHITE); setPadding(32, 24, 32, 24)
        background = round(Color.parseColor(if (done) "#2E7D32" else "#1F3A4A"))
        setOnClickListener { openTask(t) }
    }
    to.addView(b, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 10, 0, 4) })
    to.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = t.minutes * 60; progress = s.done(t) })
}

class LockActivity : Activity() {
    override fun onResume() {
        super.onResume()
        val s = Store(this)
        val r = s.rules.find { it.getString("id") == intent.getStringExtra("id") }
        if (r == null || !s.active(r)) return finish()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(56, 120, 56, 56) }
        fun line(x: String, size: Float, color: Int = Color.WHITE) = box.addView(TextView(this).apply {
            text = x; textSize = size; setTextColor(color); gravity = Gravity.CENTER; setPadding(0, 12, 0, 12) })
        line("🔒", 72f)
        line("This app is locked", 26f)
        val until = if (r.optString("kind") in listOf("reg", "ai")) clock(r.optInt("to"))
            else java.text.DateFormat.getTimeInstance(3).format(s.time("u" + r.getString("id")))
        line("${r.optString("name")} • until $until", 16f, Color.LTGRAY)
        val tasks = s.tasksOf(r)
        if (tasks.isNotEmpty()) line("Finish these to unlock", 16f, Color.parseColor("#4FC3F7"))
        tasks.forEach { taskButton(box, s, it) }
        if (r.has("ai")) box.addView(Button(this).apply { text = "💬 Talk to AI to unlock"; isAllCaps = false
            setOnClickListener { startActivity(Intent(this@LockActivity, AiActivity::class.java).putExtra("id", r.getString("id"))) } })
        box.addView(Button(this).apply { text = "Go to Home"; isAllCaps = false; setTextColor(Color.WHITE)
            background = round(Color.parseColor("#0288D1")); setOnClickListener { home() } },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = 48 })
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.parseColor("#0B1419")); fitsSystemWindows = true; addView(box) })
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); intent = i }
    private fun home() = startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    override fun onBackPressed() = home()
}

package com.hemel.focuslock
import android.accessibilityservice.AccessibilityService
import android.content.*
import android.media.AudioManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import org.json.JSONObject
import android.app.NotificationManager
import android.location.*
import android.view.accessibility.AccessibilityWindowInfo
import android.service.notification.*

class BlockService : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var s: Store
    private var last = 0L
    private var prev = ""
    private var gpsOn = false
    private lateinit var screen: ScreenGuard
    private val unlock = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { s.add("unl"); counting(3).forEach { count(it) } }
    }
    private val gps = object : LocationListener {
        override fun onLocationChanged(l: Location) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
        override fun onStatusChanged(p: String?, st: Int, b: Bundle?) {}
    }
    private val loop = object : Runnable {
        override fun run() {
            h.postDelayed(this, 1000)
            quiet()
            screen.scan()
            remind()
            if (!gpsOn && checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == 0) try {
                getSystemService(LocationManager::class.java).requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 60000L, 50f, gps); gpsOn = true
            } catch (e: Exception) {}
            val pkg = current() ?: return
            if (!getSystemService(PowerManager::class.java).isInteractive) return
            s.add("st$pkg")
            for (r in s.rules.filter { it.optBoolean("on") }) for (t in s.tasksOf(r))
                if ((t.type == "app" && t.target == pkg) || (t.type == "chrome" && pkg == CHROME && onSite(bar(pkg), t.target))) s.tick(t)
            usage(pkg)
            check(pkg)
        }
    }
    override fun onServiceConnected() {
        s = Store(this)
        screen = ScreenGuard(this, s, h)
        val dated = Regex("\\d{8}.*")
        s.p.edit().apply { s.p.all.keys.filter { dated.matches(it) && !it.startsWith(s.today()) }.forEach { remove(it) } }.apply()
        registerReceiver(unlock, IntentFilter(Intent.ACTION_USER_PRESENT))
        h.post(loop)
    }
    // Reminder, 10-minute warning and deadline notice for routine tasks
    private fun remind() {
        val c = java.util.Calendar.getInstance()
        val now = c[java.util.Calendar.HOUR_OF_DAY] * 60 + c[java.util.Calendar.MINUTE]
        for (r in s.rules) {
            val id = r.optString("id")
            val till = r.optString("till")
            if (!r.has("remind") || !r.optBoolean("on") || (till.isNotEmpty() && s.today() > till) || s.p.getBoolean(s.today() + "ok$id", false)) continue
            val due = r.optInt("from")
            val stage = if (now >= due) 4 else if (now >= due - 10) 3 else if (now >= (r.optInt("remind") + due) / 2) 2 else if (now >= r.optInt("remind")) 1 else 0
            if (stage <= s.num("n$id")) continue
            s.add("n$id", stage - s.num("n$id"))
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(android.app.NotificationChannel("guard", "Sentinel AI reminders", NotificationManager.IMPORTANCE_HIGH))
            val open = android.app.PendingIntent.getActivity(this, id.hashCode(), Intent(this, AiActivity::class.java).putExtra("id", id),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            val say = when (stage) { 4 -> "Time is up. Show your proof to unlock."; 3 -> "10 minutes left."; 2 -> "Half the time is gone."; else -> "Time to start. Deadline ${clock(due)}." }
            fun post(x: String) = nm.notify(id.hashCode(), android.app.Notification.Builder(this, "guard").setSmallIcon(R.drawable.lock)
                .setContentTitle("🛡 " + r.optString("name")).setContentText(x).setStyle(android.app.Notification.BigTextStyle().bigText(x))
                .setContentIntent(open).setOnlyAlertOnce(true).setAutoCancel(true).build())
            post(say)
            // Replace the plain text with a message written by the AI, when a key and network are available
            val gem = s.p.getString("prov", "gemini") == "gemini"
            val key = s.p.getString(if (gem) "gkey" else "qkey", "") ?: ""
            if (key.isNotEmpty()) Thread {
                try {
                    val notes = r.optJSONObject("ai")?.optString("memory").orEmpty().take(2000)
                    val text = askAi(s, gem, key, "You are the user's strict but kind routine guard. Write one phone reminder in Bengali, " +
                        "at most 25 words, specific to the task. Output only the reminder.",
                        listOf(Msg(true, "Task: ${r.optString("name")}. Status: $say Deadline: ${clock(due)}. About me: $notes")))
                        .replace(Regex("(?s)<think>.*?</think>"), "").trim()
                    if (text.isNotEmpty()) h.post { post(text) }
                } catch (e: Exception) {}
            }.start()
        }
    }
    private fun current() = rootInActiveWindow?.packageName?.toString()
    private fun counting(trigger: Int) = s.rules.filter {
        it.optString("kind") == "use" && it.optInt("trig") == trigger && it.optBoolean("on") &&
            s.p.getBoolean("on_use", true) && s.scheduled(it) && !s.active(it) }
    private fun count(r: JSONObject) {
        val id = r.getString("id")
        val now = System.currentTimeMillis()
        val period = (now + java.util.TimeZone.getDefault().getOffset(now)) / 86400000 / r.optInt("per", 1).coerceAtLeast(1)
        if (s.time("cp$id") != period) { s.setTime("cp$id", period); s.p.edit().putInt("c$id", 0).apply() }
        val n = s.p.getInt("c$id", 0) + 1
        val max = r.optInt("limit", 20) * (if (r.optInt("trig") < 2) 60 else 1)
        if (n >= max) {
            s.tasksOf(r).forEach { s.p.edit().remove(s.today() + "t" + it.id).apply() }
            s.setTime("u$id", now + r.optInt("dur", 60) * 60000L)
        }
        else if (n == max * 8 / 10 && s.p.getBoolean("warn", true)) toast("Almost at the limit: ${r.optString("name")}")
        s.p.edit().putInt("c$id", if (n >= max) 0 else n).apply()
    }
    private fun usage(pkg: String) {
        for (i in 0..2) for (r in counting(i)) {
            val mine = pkg in r.list("watch")
            if ((i == 0 && mine) || (i == 1 && pkg != packageName) || (i == 2 && mine && pkg != prev)) count(r)
        }
        prev = pkg
    }
    private fun quiet() {
        val nm = getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) return
        val act = s.rules.filter { s.active(it) && !s.onBreak(it) }
        val dnd = act.any { it.optBoolean("dnd") }
        if (dnd != s.p.getBoolean("dndOn", false)) {
            nm.setInterruptionFilter(if (dnd) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
            s.p.edit().putBoolean("dndOn", dnd).apply()
        }
        val mute = act.any { it.optBoolean("silent") }
        if (mute != s.p.getBoolean("muteOn", false)) {
            getSystemService(AudioManager::class.java).ringerMode = if (mute) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL
            s.p.edit().putBoolean("muteOn", mute).apply()
        }
    }
    private fun bar(pkg: String): String? {
        val id = if (pkg == "org.mozilla.firefox") "mozac_browser_toolbar_url_view" else "url_bar"
        return rootInActiveWindow?.findAccessibilityNodeInfosByViewId("$pkg:id/$id")?.firstOrNull()?.text?.toString()
    }
    private fun clean(u: String) = u.lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").removePrefix("m.")
    private fun onSite(shown: String?, url: String): Boolean {
        val host = Uri.parse(url).host ?: return false
        return shown != null && clean(shown).substringBefore('/') == clean(host)
    }

    private fun check(pkg: String) {
        if (pkg == packageName || pkg == "com.android.systemui" || pkg.contains("documentsui") || pkg.contains("providers.media") || pkg == "com.android.phone" || pkg == "com.android.server.telecom") return
        if (pkg == getSystemService(TelecomManager::class.java).defaultDialerPackage) return
        if (Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$pkg/") == true) return
        val homes = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }
        val guard = pkg == "com.android.settings" || pkg.endsWith("packageinstaller")
        if (guard && s.rules.any { it.optBoolean("strict") && s.committed(it) }) {
            performGlobalAction(GLOBAL_ACTION_HOME); toast("Settings are locked until your commitment ends"); return
        }
        for (r in s.rules.filter { s.active(it) }) {
            if (s.onBreak(r) && !guard) continue
            if (guard && s.p.getBoolean("tamper", true)) return block(r, 0)
            if (r.optBoolean("dns") && pkg == "com.android.settings" &&
                rootInActiveWindow?.findAccessibilityNodeInfosByText("Private DNS")?.isNotEmpty() == true) return back()
            val mode = r.optInt("mode")
            if (pkg in homes && mode != 2) continue
            val url = bar(pkg)
            val taskOpen = s.tasksOf(r).any { t -> !s.over(t) && ((t.type == "app" && t.target == pkg) ||
                (t.type == "chrome" && pkg == CHROME && (url == null || onSite(url, t.target)))) }
            if (!taskOpen && s.blocks(r, pkg)) return block(r, mode)
            val sites = r.list("sites")
            if (url != null && sites.isNotEmpty() && sites.any { clean(url).contains(clean(it)) } != (r.optInt("siteMode") == 1)) return back()
        }
    }
    private fun back() { performGlobalAction(GLOBAL_ACTION_BACK) }
    private fun toast(x: String) = Toast.makeText(this, x, Toast.LENGTH_SHORT).show()
    private fun block(r: JSONObject, mode: Int) {
        if (SystemClock.elapsedRealtime() - last < 700) return
        last = SystemClock.elapsedRealtime()
        if (r.optBoolean("audio")) getSystemService(AudioManager::class.java)
            .requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        if (mode == 2 && s.tasksOf(r).isEmpty() && Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        else startActivity(Intent(this, LockActivity::class.java).putExtra("id", r.getString("id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }
    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        screen.scan()
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) current()?.let { check(it) }
    }
    override fun onInterrupt() {}
    override fun onDestroy() { h.removeCallbacks(loop); super.onDestroy() }
    companion object { const val CHROME = "com.android.chrome" }
}
class Notifs : NotificationListenerService() {
    override fun onNotificationPosted(n: StatusBarNotification) {
        val s = Store(this); val pkg = n.packageName
        if (pkg != "android" && !pkg.contains("dialer") && !pkg.contains("telecom") &&
            s.rules.any { it.optBoolean("hide") && s.active(it) && !s.onBreak(it) && s.blocks(it, pkg) }) cancelNotification(n.key)
    }
}

package com.hemel.focuslock
import android.content.Context
import org.json.*
import java.text.SimpleDateFormat
import java.util.*

data class Task(val id: String, val type: String, val target: String, val minutes: Int)
fun JSONObject.list(k: String): List<String> = optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()

class Store(private val c: Context) {
    val p = c.getSharedPreferences("s", 0)
    var rules: List<JSONObject>
        get() = JSONArray(p.getString("rules", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        set(v) = p.edit().putString("rules", JSONArray(v).toString()).apply()
    fun put(r: JSONObject) { rules = rules.filter { it.getString("id") != r.getString("id") } + r }
    fun remove(r: JSONObject) { rules = rules.filter { it.getString("id") != r.getString("id") } }
    fun tasksOf(r: JSONObject): List<Task> = r.optJSONArray("tasks")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map {
        Task(it.getString("id"), it.getString("type"), it.getString("target"), it.getInt("min")) } } ?: emptyList()
    val tasks get() = rules.flatMap { tasksOf(it) }
    fun today(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    fun num(k: String) = p.getInt(today() + k, 0)
    fun add(k: String, n: Int = 1) = p.edit().putInt(today() + k, num(k) + n).apply()
    fun done(t: Task) = num("t" + t.id)
    fun tick(t: Task) = add("t" + t.id)
    fun over(t: Task) = done(t) >= t.minutes * 60
    fun time(k: String) = p.getLong(k, 0L)
    fun setTime(k: String, v: Long) = p.edit().putLong(k, v).apply()
    fun scheduled(r: JSONObject): Boolean {
        val till = r.optString("till")
        if (till.isNotEmpty() && today() > till) return false
        val c = Calendar.getInstance()
        val m = c[Calendar.HOUR_OF_DAY] * 60 + c[Calendar.MINUTE]
        val from = r.optInt("from"); val to = r.optInt("to")
        val date = r.optString("date")
        val day = if (date.isNotEmpty()) date == today() else r.optInt("days", 127) and (1 shl (c[Calendar.DAY_OF_WEEK] - 1)) != 0
        return day && (if (from <= to) m >= from && m < to else m >= from || m < to)
    }
    fun active(r: JSONObject): Boolean {
        if (!r.optBoolean("on") || !p.getBoolean("on_" + r.optString("kind"), true) || !near(r)) return false
        // A lockout with nothing selected never turns on
        if (r.optString("kind") != "quick" && r.optInt("mode") != 2 && r.list("apps").isEmpty() && (r.optInt("mode") == 1 || r.list("sites").isEmpty())) return false
        val t = tasksOf(r)
        val done = t.all { over(it) }
        // An AI lockout opens only with the AI's approval (and any tasks)
        if (if (r.has("ai")) done && p.getBoolean(today() + "ok" + r.getString("id"), false) else t.isNotEmpty() && done) return false
        return if (r.optString("kind") in listOf("reg", "ai")) scheduled(r) else System.currentTimeMillis() < time("u" + r.getString("id"))
    }
    fun blocks(r: JSONObject, pkg: String) = when (r.optInt("mode")) { 0 -> pkg in r.list("apps"); 1 -> pkg !in r.list("apps"); else -> true }
    @android.annotation.SuppressLint("MissingPermission")
    fun here(): android.location.Location? = try {
        val lm = c.getSystemService(android.location.LocationManager::class.java)
        lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
    } catch (e: SecurityException) { null }
    // No position counts as "inside", so switching location off is not a way out
    private fun near(r: JSONObject): Boolean {
        if (!r.has("lat")) return true
        val l = here() ?: return true
        val d = FloatArray(1)
        android.location.Location.distanceBetween(l.latitude, l.longitude, r.getDouble("lat"), r.getDouble("lng"), d)
        return d[0] < 300
    }
    fun onBreak(r: JSONObject) = System.currentTimeMillis() < time("b" + r.getString("id"))
}
fun videoId(u: String) = Regex("(?:v=|youtu\\.be/|shorts/|live/)([\\w-]{11})").find(u)?.groupValues?.get(1)

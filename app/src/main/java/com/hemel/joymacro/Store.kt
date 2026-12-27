package com.hemel.joymacro

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

val STYLES = arrayOf("Glass", "Dark", "Neon", "Ring")
val DIRECTIONS = arrayOf("Any angle", "8 directions", "4 directions")

object Store {
    fun prefs(c: Context) = c.getSharedPreferences("flickpad", Context.MODE_PRIVATE)
    fun all(c: Context) = JSONArray(prefs(c).getString("sessions", "[]"))
    fun list(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
    fun save(c: Context, a: JSONArray) = prefs(c).edit().putString("sessions", a.toString()).apply()
    fun update(c: Context, id: Int, f: (JSONObject) -> Unit) {
        val a = all(c); list(a).filter { it.getInt("id") == id }.forEach(f); save(c, a)
    }
    fun create(c: Context): Int {
        val a = all(c)
        val id = (list(a).maxOfOrNull { it.getInt("id") } ?: 0) + 1
        a.put(JSONObject().put("id", id).put("on", true).put("size", 120).put("style", 0)
            .put("alpha", 80).put("reach", 70).put("swipe", 70).put("gap", 45).put("hold", 300).put("dir", 0))
        save(c, a); return id
    }
}

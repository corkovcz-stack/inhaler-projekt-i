package cz.inhaler.pacient

import android.content.Context
import org.json.JSONArray

/** Lokalni uloziste nastaveni a posledniho stazeneho rozvrhu (pro offline pripominky). */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("pacient", Context.MODE_PRIVATE)

    var apiUrl: String
        get() = sp.getString("apiUrl", "http://10.0.2.2:8000")!!
        set(v) = sp.edit().putString("apiUrl", v).apply()

    var pacientId: Int
        get() = sp.getInt("pacientId", -1)
        set(v) = sp.edit().putInt("pacientId", v).apply()

    var pacientJmeno: String
        get() = sp.getString("pacientJmeno", "")!!
        set(v) = sp.edit().putString("pacientJmeno", v).apply()

    var predpisy: List<Predpis>
        get() {
            val raw = sp.getString("predpisy", null) ?: return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { Predpis.fromJson(arr.getJSONObject(it)) }
            }.getOrDefault(emptyList())
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { arr.put(it.toJson()) }
            sp.edit().putString("predpisy", arr.toString()).apply()
        }
}

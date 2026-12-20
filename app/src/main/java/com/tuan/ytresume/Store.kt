package com.tuan.ytresume

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object Store {
    data class Item(
        val id: String,
        var title: String,
        var pos: Double,
        var dur: Double,
        var last: Long
    ) {
        val percent: Int get() = if (dur > 0) ((pos / dur) * 100).toInt().coerceIn(0, 100) else 0
    }

    private fun prefs(c: Context) = c.getSharedPreferences("yt", Context.MODE_PRIVATE)

    @Synchronized
    fun load(c: Context): MutableList<Item> {
        val arr = JSONArray(prefs(c).getString("items", "[]"))
        val out = mutableListOf<Item>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Item(o.getString("id"), o.optString("title"), o.optDouble("pos", 0.0),
                o.optDouble("dur", 0.0), o.optLong("last", 0)))
        }
        return out
    }

    @Synchronized
    fun save(c: Context, items: List<Item>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title)
                .put("pos", it.pos).put("dur", it.dur).put("last", it.last))
        }
        prefs(c).edit().putString("items", arr.toString()).apply()
    }

    @Synchronized
    fun add(c: Context, id: String): Boolean {
        val items = load(c)
        if (items.any { it.id == id }) return false
        items.add(Item(id, "Video $id", 0.0, 0.0, 0))
        save(c, items)
        return true
    }

    @Synchronized
    fun remove(c: Context, id: String) = save(c, load(c).filter { it.id != id })

    @Synchronized
    fun update(c: Context, id: String, pos: Double, dur: Double, title: String) {
        val items = load(c)
        var it = items.find { x -> x.id == id }
        if (it == null) { it = Item(id, title, 0.0, 0.0, 0); items.add(it) }
        it.pos = pos
        it.dur = dur
        if (title.isNotBlank()) it.title = title
        it.last = System.currentTimeMillis()
        save(c, items)
    }

    /** Vị trí bắt đầu khi mở video; nếu gần hết thì xem lại từ đầu. */
    fun startPos(c: Context, id: String): Double {
        val it = load(c).find { x -> x.id == id } ?: return 0.0
        return if (it.dur > 0 && it.pos > it.dur - 10) 0.0 else it.pos
    }

    fun lastWatched(c: Context): Item? = load(c).filter { it.last > 0 }.maxByOrNull { it.last }

    private val patterns = listOf(
        Regex("[?&]v=([A-Za-z0-9_-]{11})"),
        Regex("youtu\\.be/([A-Za-z0-9_-]{11})"),
        Regex("/(?:shorts|embed|live)/([A-Za-z0-9_-]{11})")
    )

    fun extractId(text: String): String? {
        for (p in patterns) p.find(text)?.let { return it.groupValues[1] }
        return if (Regex("^[A-Za-z0-9_-]{11}$").matches(text.trim())) text.trim() else null
    }
}

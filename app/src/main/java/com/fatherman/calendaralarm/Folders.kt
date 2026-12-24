package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A named folder in the alarm list. Its alarms carry its id. */
data class Folder(val id: String, val name: String, val pinned: Boolean = false)

object Folders {
    fun all(ctx: Context): List<Folder> = try {
        val arr = JSONArray(Prefs(ctx).foldersJson.ifEmpty { "[]" })
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Folder(o.getString("id"), o.getString("name"), o.optBoolean("pinned"))
        }
    } catch (_: Throwable) {
        // The alarms themselves are saved apart, so they then simply show outside any folder.
        emptyList()
    }

    /** Adds the folder, or replaces the one with the same id. */
    fun save(ctx: Context, f: Folder) {
        val list = all(ctx)
        store(ctx, if (list.any { it.id == f.id }) list.map { if (it.id == f.id) f else it } else list + f)
    }

    fun delete(ctx: Context, id: String) = store(ctx, all(ctx).filter { it.id != id })

    /** The whole list at once, in this order. */
    fun replace(ctx: Context, list: List<Folder>) = store(ctx, list)

    private fun store(ctx: Context, list: List<Folder>) {
        val arr = JSONArray()
        for (f in list) arr.put(JSONObject().put("id", f.id).put("name", f.name).put("pinned", f.pinned))
        Prefs(ctx).foldersJson = arr.toString()
    }
}

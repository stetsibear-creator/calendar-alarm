package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Saved loadouts. There is always at least one. */
object Loadouts {
    fun all(ctx: Context): List<Loadout> {
        val out = ArrayList<Loadout>()
        try {
            val arr = JSONArray(Prefs(ctx).loadoutsJson)
            for (i in 0 until arr.length()) out.add(fromJson(arr.getJSONObject(i)))
        } catch (_: Throwable) {
        }
        return out.ifEmpty { listOf(Loadout("default", "Work day")) }
    }

    fun current(ctx: Context): Loadout {
        val list = all(ctx)
        val id = Prefs(ctx).lastLoadout
        return list.firstOrNull { it.id == id } ?: list[0]
    }

    /** Adds the loadout, or replaces the one with the same id. */
    fun save(ctx: Context, l: Loadout) {
        val list = all(ctx)
        store(ctx, if (list.any { it.id == l.id }) list.map { if (it.id == l.id) l else it } else list + l)
    }

    fun delete(ctx: Context, id: String) = store(ctx, all(ctx).filter { it.id != id })

    private fun store(ctx: Context, list: List<Loadout>) {
        val arr = JSONArray()
        for (l in list) arr.put(toJson(l))
        Prefs(ctx).loadoutsJson = arr.toString()
    }

    private fun toJson(l: Loadout): JSONObject {
        val p = JSONObject()
        for ((role, type) in l.puzzles) p.put(role, type)
        return JSONObject()
            .put("id", l.id).put("name", l.name).put("outOfBed", l.outOfBed).put("wakeCount", l.wakeCount)
            .put("customWake", l.customWake).put("sleep", l.sleep).put("wind", l.wind).put("windWarn", l.windWarn)
            .put("extraBed", l.extraBed).put("getReady", l.getReady).put("travel", l.travel).put("early", l.early)
            .put("leaveWarn", l.leaveWarn).put("doneAt", l.doneAt).put("tomorrowAt", l.tomorrowAt).put("puzzles", p)
    }

    private fun fromJson(o: JSONObject): Loadout {
        val d = Loadout(o.getString("id"), o.getString("name"))
        val p = o.optJSONObject("puzzles")
        val puzzles = if (p == null) d.puzzles else p.keys().asSequence().associateWith { p.getString(it) }
        return d.copy(
            outOfBed = o.optInt("outOfBed", d.outOfBed), wakeCount = o.optInt("wakeCount", d.wakeCount),
            customWake = o.optString("customWake"), sleep = o.optInt("sleep", d.sleep), wind = o.optInt("wind", d.wind),
            windWarn = o.optInt("windWarn", d.windWarn), extraBed = o.optString("extraBed"),
            getReady = o.optInt("getReady", d.getReady), travel = o.optInt("travel", d.travel),
            early = o.optInt("early", d.early), leaveWarn = o.optInt("leaveWarn", d.leaveWarn),
            doneAt = o.optInt("doneAt", d.doneAt), tomorrowAt = o.optInt("tomorrowAt", d.tomorrowAt),
            puzzles = puzzles
        )
    }
}

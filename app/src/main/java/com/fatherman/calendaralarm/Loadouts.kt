package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.pow
import kotlin.math.roundToInt

/** Saved wake-up plans. There is always at least one. */
object Loadouts {
    fun all(ctx: Context): List<Loadout> {
        val out = ArrayList<Loadout>()
        try {
            val arr = JSONArray(Prefs(ctx).loadoutsJson)
            for (i in 0 until arr.length()) out.add(fromJson(arr.getJSONObject(i)))
        } catch (_: Throwable) {
        }
        val list = out.ifEmpty { listOf(Loadout("default", "Work day")) }
        // Builds up to 10 saved a wake time; the same morning now means being ready after getting up.
        val wake = Prefs(ctx).awakeMinutes
        return list.map { if (it.readyAt >= 0) it else it.copy(readyAt = (wake + it.getReady + it.early) % 1440) }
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
        val r = JSONObject()
        for ((role, ids) in l.reads) r.put(role, ids.joinToString(","))
        val rings = JSONObject()
        for ((key, ring) in l.rings) rings.put(key, RingJson.write(ring))
        return JSONObject()
            .put("rings", rings).put("id", l.id).put("name", l.name).put("readyAt", l.readyAt).put("early", l.early)
            .put("getReady", l.getReady).put("extra", l.extra).put("warnGaps", l.warnGaps.joinToString(","))
            .put("sleep", l.sleep).put("wind", l.wind).put("windWarn", l.windWarn)
            .put("leaveWarn", l.leaveWarn).put("puzzles", p).put("reads", r)
    }

    private fun fromJson(o: JSONObject): Loadout {
        val d = Loadout(o.getString("id"), o.getString("name"))
        val p = o.optJSONObject("puzzles")
        val puzzles = if (p == null) d.puzzles else p.keys().asSequence().associateWith { p.getString(it) }
        val r = o.optJSONObject("reads")
        val reads = r?.keys()?.asSequence()?.associateWith { k -> r.getString(k).split(',').filter { it.isNotEmpty() } }
        val rings = o.optJSONObject("rings")?.let { all ->
            all.keys().asSequence().mapNotNull { k -> RingJson.read(all.optJSONObject(k))?.let { k to it } }.toMap()
        }
        val gaps = if (o.has("warnGaps")) {
            o.getString("warnGaps").split(',').mapNotNull { it.trim().toIntOrNull() }
        } else {
            oldGaps(o.optInt("outOfBed", 30), o.optInt("wakeCount", 5), o.optString("customWake"))
        }
        return d.copy(
            readyAt = o.optInt("readyAt", -1), early = o.optInt("early", d.early),
            getReady = o.optInt("getReady", d.getReady), extra = o.optInt("extra", o.optInt("travel", d.extra)),
            warnGaps = gaps, sleep = o.optInt("sleep", d.sleep), wind = o.optInt("wind", d.wind),
            windWarn = o.optInt("windWarn", d.windWarn), leaveWarn = o.optInt("leaveWarn", d.leaveWarn),
            puzzles = puzzles, reads = reads ?: emptyMap(), rings = rings ?: emptyMap()
        )
    }

    /** Turns the wake settings of builds 7-10 into the gaps used now. */
    private fun oldGaps(outOfBed: Int, count: Int, custom: String): List<Int> {
        val mine = custom.split(',', ' ', ';').mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..1440 }
        val offsets = when {
            mine.isNotEmpty() -> (mine + 0).distinct().sortedDescending()
            count <= 1 || outOfBed <= 0 -> listOf(0)
            else -> (0 until count).map {
                (outOfBed * ((count - 1 - it).toDouble() / (count - 1)).pow(1.5)).roundToInt()
            }.distinct().sortedDescending()
        }
        return offsets.zipWithNext { a, b -> a - b }
    }
}

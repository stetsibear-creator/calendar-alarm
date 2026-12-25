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
        for ((role, lines) in l.reads) r.put(role, Reminders.encode(lines))
        val rings = JSONObject()
        for ((key, ring) in l.rings) rings.put(key, RingJson.write(ring))
        return JSONObject()
            .put("rings", rings).put("id", l.id).put("name", l.name).put("readyAt", l.readyAt).put("early", l.early)
            .put("getReady", l.getReady).put("extra", l.extra).put("warnGaps", l.warnGaps.joinToString(","))
            .put("sleep", l.sleep).put("wind", l.wind).put("windWarn", l.windWarn)
            .put("leaveWarn", l.leaveWarn).put("countTo", JSONArray(l.countTo.toList())).put("puzzles", p).put("reads", r)
            .put("names", JSONObject().also { n -> for ((key, name) in l.names) n.put(key, name) })
            .put("removed", JSONArray(l.removed.toList()))
            .put("added", JSONArray().also { a ->
                for (x in l.added) a.put(JSONObject().put("id", x.id).put("name", x.name).put("near", x.near).put("minutes", x.minutes))
            })
    }

    private fun fromJson(o: JSONObject): Loadout {
        val d = Loadout(o.getString("id"), o.getString("name"))
        val p = o.optJSONObject("puzzles")
        val puzzles = if (p == null) d.puzzles else p.keys().asSequence().associateWith { p.getString(it) }
        val r = o.optJSONObject("reads")
        val reads = r?.keys()?.asSequence()?.associateWith { k -> Reminders.decode(r.getString(k)) }
        val rings = o.optJSONObject("rings")?.let { all ->
            all.keys().asSequence().mapNotNull { k -> RingJson.read(all.optJSONObject(k))?.let { k to it } }.toMap()
        }
        val gaps = if (o.has("warnGaps")) {
            o.getString("warnGaps").split(',').mapNotNull { it.trim().toIntOrNull() }
        } else {
            oldGaps(o.optInt("outOfBed", 30), o.optInt("wakeCount", 5), o.optString("customWake"))
        }
        val names = o.optJSONObject("names")?.let { n -> n.keys().asSequence().associateWith { n.getString(it) } } ?: emptyMap()
        val removed = HashSet<String>()
        o.optJSONArray("removed")?.let { a -> for (i in 0 until a.length()) removed.add(a.getString(i)) }
        // Until build 25 a length of 0 meant "off"; now such a step is deleted and keeps a normal length.
        if (o.optInt("windWarn", d.windWarn) == 0) removed.add(Planner.BED_WARN)
        if (o.optInt("wind", d.wind) == 0 && !o.has("removed")) removed.add(Planner.BED_WIND)
        if (o.optInt("leaveWarn", d.leaveWarn) == 0) removed.add(Planner.LEAVE_SOON)
        val added = o.optJSONArray("added")?.let { a ->
            (0 until a.length()).map { i ->
                val x = a.getJSONObject(i)
                Added(x.getString("id"), x.getString("name"), x.optString("near", Planner.BEDTIME), x.optInt("minutes", 10))
            }
        } ?: emptyList()
        return d.copy(
            names = names, removed = removed, added = added, 
            countTo = o.optJSONArray("countTo")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                // Before build 56 there was one switch for it.
                ?: if (o.optBoolean("countdown", true)) d.countTo else emptySet(),
            readyAt = o.optInt("readyAt", -1), early = o.optInt("early", d.early),
            getReady = o.optInt("getReady", d.getReady), extra = o.optInt("extra", o.optInt("travel", d.extra)),
            warnGaps = gaps, sleep = o.optInt("sleep", d.sleep), wind = o.optInt("wind", d.wind),
            windWarn = o.optInt("windWarn", 0).takeIf { it > 0 } ?: d.windWarn,
            leaveWarn = o.optInt("leaveWarn", 0).takeIf { it > 0 } ?: d.leaveWarn,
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

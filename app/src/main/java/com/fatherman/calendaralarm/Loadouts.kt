package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.pow
import kotlin.math.roundToInt

/** Saved wake-up plans. There is always at least one. */
object Loadouts {
    fun all(ctx: Context): List<Loadout> {
        val prefs = Prefs(ctx)
        val out = ArrayList<Loadout>()
        var old = false
        try {
            val arr = JSONArray(prefs.loadoutsJson)
            for (i in 0 until arr.length()) try {
                val o = arr.getJSONObject(i)
                if (!o.has("steps")) old = true
                out.add(read(o, prefs.awakeMinutes))
            } catch (_: Throwable) {
                // One that can't be read must not take the ones after it along.
            }
        } catch (_: Throwable) {
        }
        if (old && prefs.loadoutsBefore.isEmpty()) prefs.loadoutsBefore = prefs.loadoutsJson
        return out.ifEmpty { listOf(Loadout("default", "Work day")) }
            .map { if (it.readyAt >= 0) it else it.copy(readyAt = (prefs.awakeMinutes + it.toEnd(Planner.WAKE_FINAL) + it.lead) % 1440) }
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

    /** What "New" makes a loadout from: his own default, or the generic one until he saves one. */
    fun fresh(ctx: Context): Loadout {
        val prefs = Prefs(ctx)
        val l = try {
            read(JSONObject(prefs.defaultLoadout), prefs.awakeMinutes)
        } catch (_: Throwable) {
            Loadout("fresh", "")
        }
        return if (l.readyAt >= 0) l else l.copy(readyAt = (prefs.awakeMinutes + l.toEnd(Planner.WAKE_FINAL) + l.lead) % 1440)
    }

    fun keepFresh(ctx: Context, l: Loadout) {
        Prefs(ctx).defaultLoadout = toJson(l).toString()
    }

    /** His own order, and which ones stay on top. Kept beside the loadouts, so an unsaved change can't bring an old one back. */
    fun arrange(ctx: Context, ids: List<String>) = store(ctx, all(ctx).sortedBy { ids.indexOf(it.id) })

    fun pinned(ctx: Context): Set<String> = Prefs(ctx).pinnedLoadouts.split(',').filter { it.isNotEmpty() }.toSet()

    fun pin(ctx: Context, id: String, on: Boolean) {
        Prefs(ctx).pinnedLoadouts = (if (on) pinned(ctx) + id else pinned(ctx) - id).joinToString(",")
    }

    fun delete(ctx: Context, id: String) = store(ctx, all(ctx).filter { it.id != id })

    private fun store(ctx: Context, list: List<Loadout>) {
        val arr = JSONArray()
        for (l in list) arr.put(toJson(l))
        Prefs(ctx).loadoutsJson = arr.toString()
    }

    private fun toJson(l: Loadout): JSONObject = JSONObject()
        .put("id", l.id).put("name", l.name).put("readyAt", l.readyAt).put("early", l.early).put("beEarly", l.beEarly).put("from", l.from)
        .put("steps", JSONArray().also { a ->
            for (s in l.steps) {
                val o = JSONObject().put("id", s.id).put("name", s.name).put("gap", s.gap).put("notify", s.notify).put("on", s.on)
                    .put("count", s.count).put("onFolder", s.onFolder).put("puzzle", s.puzzle).put("read", Reminders.encode(s.read))
                if (s.ring != null) o.put("ring", RingJson.write(s.ring))
                a.put(o)
            }
        })

    internal fun read(o: JSONObject, awake: Int): Loadout {
        val saved = o.optJSONArray("steps") ?: return OldLoadout.read(o, awake)
        val steps = (0 until saved.length()).map { i ->
            val s = saved.getJSONObject(i)
            Step(
                s.getString("id"), s.optString("name"), s.optInt("gap", Planner.GAP), s.optBoolean("notify"), s.optBoolean("on", true),
                s.optBoolean("count"),
                s.optBoolean("onFolder", s.getString("id") == Planner.BED_WIND || s.getString("id") == Planner.WAKE_FINAL), s.optString("puzzle"), Reminders.decode(s.optString("read")), RingJson.read(s.optJSONObject("ring"))
            )
        }
        return Loadout(
            o.getString("id"), o.getString("name"), steps.ifEmpty { Planner.usual }, o.optInt("readyAt", -1),
            o.optInt("early", 5), o.optBoolean("beEarly", true), o.optString("from")
        )
    }
}

/**
 * Loadouts saved until build 68, which had a fixed chain with lengths of different kinds. Every alarm keeps the time it
 * had; only the order and the gaps are written down in the new way.
 */
internal object OldLoadout {
    fun read(o: JSONObject, awake: Int): Loadout {
        fun words(key: String) = o.optJSONObject(key)?.let { x -> x.keys().asSequence().associateWith { k -> x.getString(k) } }
        val early = o.optInt("early", 5)
        val getReady = o.optInt("getReady", 20)
        val sleep = o.optInt("sleep", 510)
        val wind = o.optInt("wind", 45)
        val windWarn = o.optInt("windWarn", 0).takeIf { it > 0 } ?: 15
        val leaveWarn = o.optInt("leaveWarn", 0).takeIf { it > 0 } ?: 5
        val gaps = if (o.has("warnGaps")) o.getString("warnGaps").split(',').mapNotNull { it.trim().toIntOrNull() }
        else oldGaps(o.optInt("outOfBed", 30), o.optInt("wakeCount", 5), o.optString("customWake"))
        val puzzles = words("puzzles") ?: mapOf(Planner.WAKE_FINAL to Puzzles.MATH)
        val reads = words("reads") ?: emptyMap()
        val names = words("names") ?: emptyMap()
        val rings = o.optJSONObject("rings")
        val removed = HashSet<String>()
        o.optJSONArray("removed")?.let { a -> for (i in 0 until a.length()) removed.add(a.getString(i)) }
        // Until build 25 a length of 0 meant "off".
        if (o.optInt("windWarn", 15) == 0) removed.add(Planner.BED_WARN)
        if (o.optInt("wind", 45) == 0 && !o.has("removed")) removed.add(Planner.BED_WIND)
        if (o.optInt("leaveWarn", 5) == 0) removed.add(Planner.LEAVE_SOON)
        val counted = o.optJSONArray("countTo")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
            // Before build 56 there was one switch for it.
            ?: if (o.optBoolean("countdown", true)) setOf(Planner.BED_WIND, Planner.BEDTIME, Planner.WAKE_FINAL) else emptySet()

        // Minutes from WAKE UP NOW.
        val at = LinkedHashMap<String, Int>()
        var before = 0
        val warnings = gaps.indices.reversed().associate { i ->
            before += gaps[i].coerceAtLeast(1)
            Planner.warning(i) to -before
        }
        val bedtime = -before - sleep
        at[Planner.BED_WARN] = bedtime - wind - windWarn
        at[Planner.BED_WIND] = bedtime - wind
        at[Planner.BEDTIME] = bedtime
        for (i in gaps.indices) at[Planner.warning(i)] = warnings.getValue(Planner.warning(i))
        at[Planner.WAKE_FINAL] = 0
        at[Planner.LEAVE_SOON] = getReady - leaveWarn
        at[Planner.LEAVE] = getReady
        val own = HashMap<String, String>()
        o.optJSONArray("added")?.let { a ->
            for (i in 0 until a.length()) {
                val x = a.getJSONObject(i)
                val key = Planner.ADDED + "#" + x.getString("id")
                own[key] = x.getString("name")
                at[key] = (at[x.optString("near", Planner.BEDTIME)] ?: 0) + x.optInt("minutes", 10)
            }
        }
        // The sort keeps the usual order of alarms at the same time.
        val order = at.keys.filter { it !in removed }.sortedBy { at.getValue(it) }
        val steps = order.mapIndexed { i, key ->
            val role = key.substringBefore('#')
            Step(
                key, own[key] ?: names[key] ?: "",
                if (i + 1 < order.size) at.getValue(order[i + 1]) - at.getValue(key) else Planner.GAP,
                notify = key == Planner.LEAVE_SOON, count = role in counted,
                puzzle = if (key == Planner.LEAVE_SOON) "" else puzzles[key] ?: puzzles[role] ?: "",
                read = (reads[key] ?: reads[role])?.let { Reminders.decode(it) } ?: emptyList(),
                ring = RingJson.read(rings?.optJSONObject(key) ?: rings?.optJSONObject(role))
            )
        }
        // The time at the top was that of leaving; now it is that of the last alarm there is.
        val shift = at.getValue(order.last()) - getReady
        // Builds up to 10 saved a wake time instead.
        val ready = o.optInt("readyAt", -1).takeIf { it >= 0 } ?: ((awake + getReady + early) % 1440)
        return Loadout(o.getString("id"), o.getString("name"), steps, Math.floorMod(ready + shift, 1440), if (early > 0) early else 5, early > 0)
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

package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One saved set of everything in "Appearance". */
data class Look(val id: String, val name: String, val all: JSONObject, val pinned: Boolean = false)

object Looks {
    fun all(ctx: Context): List<Look> = try {
        val a = JSONArray(Prefs(ctx).looks)
        List(a.length()) { a.getJSONObject(it).let { o -> Look(o.getString("id"), o.getString("name"), o.getJSONObject("all"), o.optBoolean("pin")) } }
    } catch (_: Throwable) {
        emptyList()
    }

    fun keep(ctx: Context, list: List<Look>) {
        val a = JSONArray()
        for (l in list) a.put(JSONObject().put("id", l.id).put("name", l.name).put("all", l.all).put("pin", l.pinned))
        Prefs(ctx).looks = a.toString()
    }
}

/** The default first and always there, only to be loaded; then his own. */
fun Ui.lookLoadouts(app: MainActivity) {
    val prefs = Prefs(act)
    val list = Looks.all(act)
    val default = prefs.hasDefaultLook && prefs.isDefaultLook()
    val slots = (if (prefs.hasDefaultLook) listOf(Slot("", "Default", used = default, fixed = true)) else emptyList()) +
        list.map { Slot(it.id, it.name, pinned = it.pinned, used = !default && prefs.isLook(it.all)) }
    fun change(new: List<Look>) {
        Looks.keep(act, new)
        app.render()
    }
    fun one(s: Slot, new: (Look) -> Look) = change(Looks.all(act).map { if (it.id == s.id) new(it) else it })
    subfold("look:loadouts", LoadoutList.title(slots), app.open, app::render) {
        // A look can't be brought back once it is gone, so loading always takes two taps.
        loadoutList("look", slots, slots.any { it.used }, true, app::render, object : LoadoutActions() {
            override fun save(name: String): Boolean {
                Looks.keep(act, Looks.all(act) + Look(System.currentTimeMillis().toString(36), name, prefs.currentLook()))
                return true
            }

            override fun load(s: Slot) {
                if (s.fixed) prefs.loadDefaultLook() else list.firstOrNull { it.id == s.id }?.let { prefs.loadLook(it.all) }
                app.resize()
            }

            override fun update(s: Slot) = one(s) { it.copy(all = prefs.currentLook()) }
            override fun rename(s: Slot, name: String) = one(s) { it.copy(name = name) }
            override fun delete(s: Slot) = change(Looks.all(act).filter { it.id != s.id })
            override fun arrange(ids: List<String>) = change(Looks.all(act).sortedBy { ids.indexOf(it.id) })
            override fun pin(s: Slot, on: Boolean) = one(s) { it.copy(pinned = on) }
        }, hint = "Name this look")
    }
}

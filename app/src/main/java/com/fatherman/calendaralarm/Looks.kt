package com.fatherman.calendaralarm

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

/** One saved set of everything in "Appearance". */
class Look(val id: String, val name: String, val all: JSONObject)

object Looks {
    fun all(ctx: Context): List<Look> = try {
        val a = JSONArray(Prefs(ctx).looks)
        List(a.length()) { a.getJSONObject(it).let { o -> Look(o.getString("id"), o.getString("name"), o.getJSONObject("all")) } }
    } catch (_: Throwable) {
        emptyList()
    }

    fun keep(ctx: Context, list: List<Look>) {
        val a = JSONArray()
        for (l in list) a.put(JSONObject().put("id", l.id).put("name", l.name).put("all", l.all))
        Prefs(ctx).looks = a.toString()
    }
}

/** The default first and always there, only to be loaded; then his own, to load, rename, replace and delete. */
fun Ui.lookLoadouts(app: MainActivity) = subfold("look:loadouts", "Loadouts", app.open, app::render) {
    val prefs = Prefs(act)
    val list = Looks.all(act)
    fun change(new: List<Look>) {
        Looks.keep(act, new)
        app.render()
    }
    fun line(name: String, used: Boolean, there: Boolean, load: () -> Unit): LinearLayout {
        val r = hrow(8)
        val b = plainButton("", false)
        val state = if (!there) "none saved yet" else if (used) "in use" else "not in use"
        b.text = SpannableString("$name\nStatus: $state").also {
            val from = name.length + 1
            it.setSpan(RelativeSizeSpan(0.83f), from, it.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val color = Theme.fit(if (used) Theme.good else Theme.bad, Theme.buttonFill(back))
            it.setSpan(ForegroundColorSpan(color), it.length - state.length, it.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        b.maxLines = 3
        b.ellipsize = android.text.TextUtils.TruncateAt.END
        // Nothing to load when it is how the app looks already.
        if (there && !used) twice(b, "Load \"$name\"?", load) else b.isClickable = false
        r.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        return r
    }
    fun cell() = LinearLayout.LayoutParams(dp(42), dp(46)).also { it.marginStart = dp(6) }

    val top = line("Default", prefs.isDefaultLook(), prefs.hasDefaultLook) {
        prefs.loadDefaultLook()
        app.resize()
    }
    val pin = ImageView(act)
    pin.setImageResource(R.drawable.ic_pin_on)
    pin.setColorFilter(Theme.fit(Theme.accent, back))
    pin.scaleType = ImageView.ScaleType.CENTER_INSIDE
    pin.setPadding(dp(9), dp(9), dp(9), dp(9))
    pin.contentDescription = "Always on top"
    top.addView(pin, cell())

    for (l in list) {
        val r = line(l.name, prefs.isLook(l.all), true) {
            prefs.loadLook(l.all)
            app.resize()
        }
        r.addView(iconButton(R.drawable.ic_edit, "Edit " + l.name, Theme.text, 42) {
            sheet("Edit loadout") { d, _ ->
                val input = field(l.name, "Name")
                fun save(all: JSONObject) {
                    val name = input.text.toString().trim().ifEmpty { l.name }
                    change(Looks.all(act).map { if (it.id == l.id) Look(l.id, name, all) else it })
                    d.dismiss()
                }
                if (!prefs.isLook(l.all)) twice(button("Replace with how it looks now") {}, "Replace it?") { save(prefs.currentLook()) }
                pictureRow(Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() }, Choice(0, "Save", main = true) { save(l.all) }, high = 56)
            }
        }, cell())
        r.addView(iconButton(R.drawable.ic_trash, "Delete " + l.name, Theme.dim, 42) {
            confirm("Delete the loadout \"${l.name}\"?", "Delete") { change(Looks.all(act).filter { it.id != l.id }) }
        }, cell())
    }
    button("+ Save as a new loadout") {
        val free = generateSequence(1) { it + 1 }.map { "Loadout $it" }.first { n -> list.none { it.name == n } }
        askText("Name of the loadout", free) { typed ->
            change(Looks.all(act) + Look(System.currentTimeMillis().toString(36), typed.ifEmpty { free }, prefs.currentLook()))
        }
    }
}

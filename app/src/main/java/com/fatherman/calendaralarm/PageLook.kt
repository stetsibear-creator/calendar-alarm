package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONObject

/** The Appearance settings for the Lucid tab, whose page draws itself with them (assets/lucid/look.js). */
object PageLook {
    fun json(ctx: Context): String {
        val prefs = Prefs(ctx)
        val face = Fonts.all.firstOrNull { it.key == prefs.font } ?: Fonts.all[0]
        fun hex(c: Int) = String.format(java.util.Locale.US, "#%06x", c and 0xFFFFFF)
        // Without his own look the text is halfway between regular and heavy, as in Fonts.
        val weight = if (prefs.customLook) prefs.boldness.coerceIn(1, 9) * 100 else 500
        return JSONObject()
            .put("page", hex(Theme.page)).put("surface", hex(Theme.surface)).put("inside", hex(Theme.bg)).put("raised", hex(Theme.raised))
            .put("field", hex(Theme.field)).put("accent", hex(Theme.accent)).put("line", hex(Theme.line)).put("line2", hex(Theme.thickLine))
            .put("line3", hex(Theme.fineLine)).put("solid", Theme.folderSolid)
            .put("thin", 2 * Theme.border.toDouble()).put("fine", 2 * Theme.fineBorder.toDouble()).put("thick", 3 * Theme.thickBorder.toDouble())
            .put("shape", Theme.shape.replaceFirstChar { it.uppercase() }).put("soft", Theme.soft.toDouble()).put("custom", Theme.custom)
            // The reality check generator's fade: half of what its card on the Alarms tab has.
            .put("fade", hex(Theme.blend(Theme.accent, Theme.surface, if (Theme.custom) 0.275f else 0.07f)))
            .put("font", face.file).put("from", face.from).put("to", face.to)
            .put("w", weight).put("wb", if (prefs.customLook) minOf(900, weight + 200) else 600)
            .toString()
    }
}

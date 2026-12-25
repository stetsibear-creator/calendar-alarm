package com.fatherman.calendaralarm

import android.graphics.Color
import android.text.InputType
import android.widget.LinearLayout
import java.util.UUID

/** The gear section for Govee: his key, his bulbs and his scenes. */
fun Ui.lightSettings(app: MainActivity) {
    val prefs = Prefs(app)
    val bulbs = Govee.bulbs(app)

    fun find(key: String) {
        app.toast("Asking Govee...")
        Thread {
            val result = runCatching { Govee.findBulbs(key) }
            app.runOnUiThread {
                if (app.isDestroyed) return@runOnUiThread
                result.onSuccess {
                    prefs.goveeKey = key
                    Govee.saveBulbs(app, it)
                    app.toast("Found ${it.size} light" + if (it.size == 1) "" else "s")
                }.onFailure { app.toast("Did not work: " + (it.message ?: it.javaClass.simpleName)) }
                app.render()
            }
        }.start()
    }

    if (prefs.goveeKey.isEmpty()) {
        note("In the Govee Home app open Settings, then \"Apply for API Key\". Govee sends you the key. Paste it here.")
        var typed = ""
        val input = field("", "Govee API key")
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        input.addTextChangedListener(afterText { typed = it })
        button("Save key and find my lights", true) { if (typed.isNotBlank()) find(typed.trim()) }
        return
    }

    note(if (bulbs.isEmpty()) "No lights found yet." else "Lights: " + bulbs.joinToString(", ") { it.name })
    label("SCENES")
    val scenes = Govee.scenes(app)
    if (scenes.isEmpty()) note("None yet")
    for (s in scenes) setting(s.name, "") { sceneSheet(app, s) }
    if (bulbs.isNotEmpty()) wideButton(R.drawable.ic_add, "New scene", main = true) {
        sceneSheet(app, LightScene(UUID.randomUUID().toString().take(8), "Scene ${scenes.size + 1}", 0, bulbs.map { it.copy(mode = "white") }))
    }
    row("Find lights again" to { find(prefs.goveeKey) }, "Remove key" to {
        prefs.goveeKey = ""
        app.render()
    })
}

private val bulbModes = listOf("color" to "Color", "white" to "White", "off" to "Off", "" to "Leave it")
private val warmths = listOf(2700 to "Warm", 3500 to "Soft", 4500 to "Neutral", 6500 to "Daylight")

private fun Ui.sceneSheet(app: MainActivity, start: LightScene) {
    // Lights found after the scene was made are offered too.
    var s = start.copy(bulbs = start.bulbs + Govee.bulbs(app).filter { b -> start.bulbs.none { it.device == b.device } })

    fun keep() {
        val all = Govee.scenes(app)
        Govee.saveScenes(app, if (all.any { it.id == s.id }) all.map { if (it.id == s.id) s else it } else all + s)
    }

    var deleted = false
    val d = sheet("Light scene") { d, redraw ->
        fun change(i: Int, b: Bulb) {
            s = s.copy(bulbs = s.bulbs.mapIndexed { n, old -> if (n == i) b else old })
        }
        val name = field(s.name, "Name")
        name.addTextChangedListener(afterText { s = s.copy(name = it.ifBlank { "Scene" }) })
        s.bulbs.forEachIndexed { i, b ->
            card {
                label(b.name.uppercase())
                chips(bulbModes, b.mode) {
                    change(i, s.bulbs[i].copy(mode = it))
                    redraw()
                }
                if (b.mode == "color") button("Pick color  \u25CF") {
                    pickColor("Bulb color", s.bulbs[i].color, darkness = false) {
                        change(i, s.bulbs[i].copy(color = it))
                        redraw()
                    }
                }
                if (b.mode == "color") {
                    val dot = android.view.View(act)
                    dot.background = rounded(Color.rgb(Color.red(b.color), Color.green(b.color), Color.blue(b.color)), 8)
                    box.addView(dot, LinearLayout.LayoutParams(-1, dp(14)).also { it.topMargin = dp(6) })
                }
                if (b.mode == "white") chips(warmths, b.kelvin) {
                    change(i, s.bulbs[i].copy(kelvin = it))
                    redraw()
                }
                if (b.mode == "color" || b.mode == "white") slider("Brightness", b.brightness, 1, 100, {}) {
                    change(i, s.bulbs[i].copy(brightness = it))
                }
            }
        }
        wideButton(R.drawable.ic_play, "Test", "Test this scene") {
            keep()
            Prefs(act).lightsLast = ""
            LightService.start(act, s.id, 0, restart = true)
        }
        pictureRow(
            Choice(R.drawable.ic_trash, "", "Delete scene") {
                deleted = true
                Govee.saveScenes(app, Govee.scenes(app).filter { it.id != s.id })
                d.dismiss()
            },
            Choice(0, "Save", main = true) { d.dismiss() },
            high = 56
        )
    }
    d.setOnDismissListener {
        if (!deleted) keep()
        app.render()
    }
}

/** The big block shows the color under his finger; the box below shows its code and takes a typed one. */
fun Ui.pickColor(title: String, current: Int, darkness: Boolean = true, saved: Boolean = true, onPick: (Int) -> Unit) {
    var picked = current and 0xFFFFFF
    fun code(c: Int) = String.format("#%06X", c)
    val hsv = FloatArray(3)
    Color.colorToHSV(picked or 0xFF000000.toInt(), hsv)
    // A bulb's darkness is its own brightness setting.
    if (!darkness) hsv[2] = 1f
    sheet(title) { d, _ ->
        val preview = android.view.View(act)
        fun show() {
            preview.background = rounded(picked or 0xFF000000.toInt(), 16)
            preview.contentDescription = "Color " + code(picked)
        }
        show()
        box.addView(preview, LinearLayout.LayoutParams(-1, dp(80)).also { it.topMargin = dp(12) })

        // Filled in below, once there is something to write to.
        val ready = LinearLayout(act)
        ready.orientation = LinearLayout.VERTICAL
        box.addView(ready, LinearLayout.LayoutParams(-1, -2))

        val wheel = HueWheel(act, hsv)
        box.addView(wheel, LinearLayout.LayoutParams(dp(230), dp(230)).also {
            it.gravity = android.view.Gravity.CENTER_HORIZONTAL
            it.topMargin = dp(14)
        })

        val bar = if (darkness) ValueBar(act, hsv) else null
        if (bar != null) {
            label("DARKNESS")
            box.addView(bar, LinearLayout.LayoutParams(dp(230), dp(34)).also {
                it.gravity = android.view.Gravity.CENTER_HORIZONTAL
            })
        }

        label("COLOR CODE")
        val input = field(code(picked), "#FF8800")
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

        // True while the wheel writes the code, so that is not read back as typing.
        var writing = false
        input.addTextChangedListener(afterText {
            val typed = it.trim().removePrefix("#")
            if (!writing && typed.matches(Regex("[0-9a-fA-F]{6}"))) {
                picked = typed.toInt(16)
                Color.colorToHSV(picked or 0xFF000000.toInt(), hsv)
                if (!darkness) hsv[2] = 1f
                wheel.invalidate()
                bar?.invalidate()
                show()
            }
        })
        fun dragged() {
            picked = Color.HSVToColor(hsv) and 0xFFFFFF
            writing = true
            input.setText(code(picked))
            writing = false
            wheel.invalidate()
            bar?.invalidate()
            show()
        }
        if (saved) {
            var before = hsv.copyOf()
            Ui(act, ready, back).savedColors({
                before = hsv.copyOf()
                Color.colorToHSV(it, hsv)
                if (!darkness) hsv[2] = 1f
                dragged()
            }, {
                before.copyInto(hsv)
                dragged()
            })
        }
        wheel.onChange = { dragged() }
        bar?.onChange = { dragged() }
        button("Use this color", true) {
            onPick(picked)
            d.dismiss()
        }
    }
}

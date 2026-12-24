package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Talks to Govee's online control service with his own key, and keeps the scenes. Call off the main thread. */
object Govee {
    private const val BASE = "https://openapi.api.govee.com/router/api/v1"

    private fun request(key: String, path: String, body: JSONObject?): JSONObject {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            c.setRequestProperty("Govee-API-Key", key)
            c.setRequestProperty("Content-Type", "application/json")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            if (code == 401 || code == 403) throw IllegalStateException("Govee refused the key")
            if (code == 429) throw IllegalStateException("Too many requests to Govee")
            if (code !in 200..299) throw IllegalStateException("Govee error $code")
            val answer = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val inner = answer.optInt("code", 200)
            if (inner != 200) throw IllegalStateException("Govee error $inner " + answer.optString("msg", answer.optString("message")))
            return answer
        } finally {
            c.disconnect()
        }
    }

    /** The lights on his account. */
    fun findBulbs(key: String): List<Bulb> {
        val data = request(key, "/user/devices", null).getJSONArray("data")
        val out = ArrayList<Bulb>()
        for (i in 0 until data.length()) {
            val d = data.getJSONObject(i)
            val caps = d.optJSONArray("capabilities") ?: continue
            val dims = (0 until caps.length()).any { caps.getJSONObject(it).optString("instance") == "brightness" }
            if (dims) out.add(Bulb(d.getString("sku"), d.getString("device"), d.optString("deviceName", d.getString("sku"))))
        }
        return out
    }

    private fun send(key: String, b: Bulb, type: String, instance: String, value: Int) {
        val body = JSONObject().put("requestId", UUID.randomUUID().toString()).put(
            "payload", JSONObject().put("sku", b.sku).put("device", b.device).put(
                "capability", JSONObject().put("type", "devices.capabilities.$type").put("instance", instance).put("value", value)
            )
        )
        request(key, "/device/control", body)
    }

    fun state(key: String, b: Bulb): BulbState {
        val body = JSONObject().put("requestId", UUID.randomUUID().toString())
            .put("payload", JSONObject().put("sku", b.sku).put("device", b.device))
        val caps = request(key, "/device/state", body).getJSONObject("payload").getJSONArray("capabilities")
        val values = HashMap<String, Int>()
        for (i in 0 until caps.length()) {
            val c = caps.getJSONObject(i)
            val v = c.optJSONObject("state")?.opt("value")
            if (v is Number) values[c.optString("instance")] = v.toInt()
        }
        val on = values["powerSwitch"] ?: throw IllegalStateException("Govee did not say if it is on")
        val kelvin = values["colorTemperatureK"] ?: 0
        val rgb = if (kelvin > 0) Fade.white(kelvin) else values["colorRgb"]?.takeIf { it > 0 }
        return BulbState(on == 1, (values["brightness"] ?: 100).coerceIn(1, 100), rgb)
    }

    fun color(key: String, b: Bulb, rgb: Int) = send(key, b, "color_setting", "colorRgb", rgb and 0xFFFFFF)

    fun power(key: String, b: Bulb, on: Boolean) = send(key, b, "on_off", "powerSwitch", if (on) 1 else 0)
    fun brightness(key: String, b: Bulb, value: Int) = send(key, b, "range", "brightness", value.coerceIn(1, 100))

    fun tint(key: String, b: Bulb) =
        if (b.mode == "white") send(key, b, "color_setting", "colorTemperatureK", b.kelvin)
        else send(key, b, "color_setting", "colorRgb", b.color and 0xFFFFFF)

    // ---------- saved bulbs and scenes ----------

    private fun write(b: Bulb) = JSONObject().put("sku", b.sku).put("device", b.device).put("name", b.name)
        .put("mode", b.mode).put("color", b.color).put("kelvin", b.kelvin).put("brightness", b.brightness)

    private fun read(o: JSONObject) = Bulb(
        o.getString("sku"), o.getString("device"), o.optString("name"), o.optString("mode"),
        o.optInt("color", 0xFF9329), o.optInt("kelvin", 2700), o.optInt("brightness", 100)
    )

    private fun array(s: String): JSONArray = try {
        JSONArray(s.ifEmpty { "[]" })
    } catch (_: Throwable) {
        JSONArray()
    }

    private fun bulbList(a: JSONArray) = (0 until a.length()).map { read(a.getJSONObject(it)) }
    private fun bulbArray(list: List<Bulb>) = JSONArray().also { a -> for (b in list) a.put(write(b)) }

    fun bulbs(ctx: Context): List<Bulb> = bulbList(array(Prefs(ctx).goveeBulbs))
    fun saveBulbs(ctx: Context, list: List<Bulb>) {
        Prefs(ctx).goveeBulbs = bulbArray(list).toString()
    }

    fun scenes(ctx: Context): List<LightScene> {
        val a = array(Prefs(ctx).lightScenes)
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            LightScene(o.getString("id"), o.getString("name"), o.optInt("fade"), bulbList(o.optJSONArray("bulbs") ?: JSONArray()))
        }
    }

    fun saveScenes(ctx: Context, list: List<LightScene>) {
        val a = JSONArray()
        for (s in list) a.put(JSONObject().put("id", s.id).put("name", s.name).put("fade", s.fadeMinutes).put("bulbs", bulbArray(s.bulbs)))
        Prefs(ctx).lightScenes = a.toString()
    }

    fun sceneName(ctx: Context, id: String): String = scenes(ctx).firstOrNull { it.id == id }?.name ?: ""
}

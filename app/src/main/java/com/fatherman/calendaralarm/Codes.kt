package com.fatherman.calendaralarm

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A barcode or QR code he saved, for the scanning puzzle. */
data class Code(val id: String, val name: String, val value: String)

object Codes {
    fun all(ctx: Context): List<Code> = try {
        val a = JSONArray(Prefs(ctx).codesJson.ifEmpty { "[]" })
        (0 until a.length()).map { a.getJSONObject(it) }.map { Code(it.getString("id"), it.getString("name"), it.getString("value")) }
    } catch (_: Throwable) {
        emptyList()
    }

    fun save(ctx: Context, list: List<Code>) {
        val a = JSONArray()
        for (c in list) a.put(JSONObject().put("id", c.id).put("name", c.name).put("value", c.value))
        Prefs(ctx).codesJson = a.toString()
    }

    fun newId() = UUID.randomUUID().toString().take(8)

    fun allowed(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** The codes that solve [spec]. If all of its own were deleted, any saved one does. */
    fun of(saved: List<Code>, spec: String): List<Code> {
        val ids = Puzzles.codes(spec)
        return saved.filter { it.id in ids }.ifEmpty { saved }
    }

    /** The same barcode can be read with or without a zero in front. */
    fun same(a: String, b: String): Boolean {
        fun plain(s: String) = if (s.length == 13 && s[0] == '0' && s.all { it.isDigit() }) s.drop(1) else s
        return plain(a) == plain(b)
    }

    private val hints = mapOf(DecodeHintType.TRY_HARDER to true)

    /** Reads a code out of the grey part of a camera picture, however the phone is held. */
    fun read(grey: ByteArray, w: Int, h: Int): String? = decode(grey, w, h) ?: decode(turned(grey, w, h), h, w)

    private fun decode(grey: ByteArray, w: Int, h: Int): String? = try {
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(grey, w, h, 0, 0, w, h, false))), hints).text
    } catch (_: NotFoundException) {
        null
    }

    private fun turned(grey: ByteArray, w: Int, h: Int): ByteArray {
        val out = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) out[x * h + h - 1 - y] = grey[y * w + x]
        return out
    }
}

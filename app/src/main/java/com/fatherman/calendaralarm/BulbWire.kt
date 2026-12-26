package com.fatherman.calendaralarm

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** The commands a Govee bulb takes over Bluetooth: 20 bytes, the last one a checksum. No Android code. */
object BulbWire {
    const val POWER = 1
    const val BRIGHTNESS = 4
    const val COLOR = 5
    /** How colors are written: most bulbs, and those with old software. */
    const val NEW_COLOR = 0x0D
    const val OLD_COLOR = 2

    /** Newer software only listens to encrypted commands. This key is the same in every Govee light and only fetches the real one. */
    val FIRST_KEY = "MakingLifeSmarte".toByteArray()

    fun frame(vararg bytes: Int): ByteArray {
        val f = ByteArray(20)
        for ((i, b) in bytes.withIndex()) f[i] = b.toByte()
        f[19] = check(f)
        return f
    }

    private fun check(f: ByteArray): Byte {
        var x = 0
        for (i in 0 until 19) x = x xor f[i].toInt()
        return x.toByte()
    }

    fun valid(f: ByteArray) = f.size == 20 && f[19] == check(f)

    fun power(on: Boolean) = frame(0x33, POWER, if (on) 1 else 0)
    fun brightness(percent: Int) = frame(0x33, BRIGHTNESS, percent.coerceIn(1, 100))
    fun ask(what: Int) = frame(0xAA, what, if (what == COLOR) 1 else 0)

    fun color(rgb: Int, kind: Int = NEW_COLOR) = frame(0x33, COLOR, kind, rgb shr 16 and 255, rgb shr 8 and 255, rgb and 255)

    fun white(kelvin: Int, kind: Int = NEW_COLOR): ByteArray {
        val k = Math.round(kelvin.coerceIn(2700, 6500) / 100f) * 100
        val t = Fade.white(k)
        val tint = intArrayOf(t shr 16 and 255, t shr 8 and 255, t and 255)
        return if (kind == OLD_COLOR) frame(0x33, COLOR, kind, 255, 255, 255, 1, *tint)
        else frame(0x33, COLOR, kind, 255, 255, 255, k shr 8, k and 255, *tint)
    }

    private fun aes(mode: Int, key: ByteArray, d: ByteArray): ByteArray =
        Cipher.getInstance("AES/ECB/NoPadding").run { init(mode, SecretKeySpec(key, "AES")); doFinal(d, 0, 16) }

    fun rc4(key: ByteArray, d: ByteArray): ByteArray {
        val s = IntArray(256) { it }
        var j = 0
        fun swap(a: Int, b: Int) { val t = s[a]; s[a] = s[b]; s[b] = t }
        for (i in 0..255) {
            j = (j + s[i] + (key[i % key.size].toInt() and 255)) and 255
            swap(i, j)
        }
        var i = 0
        j = 0
        return ByteArray(d.size) {
            i = (i + 1) and 255
            j = (j + s[i]) and 255
            swap(i, j)
            (d[it].toInt() xor s[(s[i] + s[j]) and 255]).toByte()
        }
    }

    fun seal(key: ByteArray, f: ByteArray) = aes(Cipher.ENCRYPT_MODE, key, f) + rc4(key, f.copyOfRange(16, 20))
    fun open(key: ByteArray, d: ByteArray): ByteArray? =
        if (d.size < 20) null else aes(Cipher.DECRYPT_MODE, key, d) + rc4(key, d.copyOfRange(16, 20))

    /** The key for this connection out of the bulb's answer, or null if it is another answer. */
    fun sessionKey(d: ByteArray): ByteArray? {
        val f = open(FIRST_KEY, d) ?: return null
        return if (f[0] == 0xE7.toByte() && f[1].toInt() == 1) f.copyOfRange(2, 18) else null
    }

    /** Its Bluetooth address is the last six parts of Govee's id. */
    fun address(device: String): String? =
        device.uppercase().split(':').takeIf { p -> p.size == 8 && p.all { it.matches(Regex("[0-9A-F]{2}")) } }?.drop(2)?.joinToString(":")

    /** Some bulbs call over Bluetooth a few numbers away from the address in Govee's id. */
    private const val CLOSE = 4L

    private fun number(address: String) = address.replace(":", "").toLongOrNull(16)

    /**
     * Which seen bulb is which. [seen] is address to name, [known] is light to the address that worked before. In [Matches.sure]
     * it is certain which is which. In [Matches.guessed] it is not, so it is only used for lights set the same, where it can't show.
     */
    fun pair(bulbs: List<Bulb>, seen: Map<String, String>, known: Map<String, String>): Matches {
        val sure = LinkedHashMap<String, String>()
        fun free() = seen.keys.filter { it !in sure.values }
        for (b in bulbs) {
            val wanted = address(b.device)
            val tail = wanted?.replace(":", "")?.takeLast(4)
            val hit = free().firstOrNull { it.equals(known[b.device], true) }
                ?: free().firstOrNull { it.equals(wanted, true) }
                ?: tail?.let { t -> free().firstOrNull { seen.getValue(it).let { n -> n.contains(b.sku, true) && n.endsWith(t, true) } } }
            if (hit != null) sure[b.device] = hit
        }
        fun far(b: Bulb, a: String): Long {
            val x = address(b.device)?.let { number(it) } ?: return Long.MAX_VALUE
            val y = number(a) ?: return Long.MAX_VALUE
            return if (seen.getValue(a).contains(b.sku, true)) Math.abs(x - y) else Long.MAX_VALUE
        }
        // The closest first, and only where no other light or bulb is just as close.
        while (true) {
            val rest = bulbs.filter { it.device !in sure }
            val near = rest.flatMap { b -> free().map { Triple(b, it, far(b, it)) } }.filter { it.third <= CLOSE }
            val best = near.minByOrNull { it.third } ?: break
            if (near.count { it.third == best.third && (it.first.device == best.first.device || it.second == best.second) } > 1) break
            sure[best.first.device] = best.second
        }
        val guessed = LinkedHashMap<String, String>()
        for ((sku, rest) in bulbs.filter { it.device !in sure }.groupBy { it.sku }) {
            val there = free().filter { seen.getValue(it).contains(sku, true) }.sorted()
            val alike = rest.map { listOf(it.mode, it.color, it.kelvin, it.brightness) }.distinct().size == 1
            if (alike && there.size == rest.size) rest.forEachIndexed { i, b -> guessed[b.device] = there[i] }
        }
        return Matches(sure, guessed)
    }

    data class Matches(val sure: Map<String, String>, val guessed: Map<String, String>) {
        val all get() = sure + guessed
    }
}

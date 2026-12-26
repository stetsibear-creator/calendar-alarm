package com.fatherman.calendaralarm

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import org.json.JSONObject
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.util.concurrent.ConcurrentHashMap

/** A bulb that can be changed step by step, however it is reached. */
interface Link {
    /** How many commands went to it. */
    val sent: Int
    fun now(): BulbLink.Now
    fun power(on: Boolean)
    fun brightness(percent: Int)
    fun color(rgb: Int)
    fun white(kelvin: Int)
    /** Called all through a change. Throws once the bulb is gone. */
    fun stay()
    /** The brightness the bulb last said it has, asking again for next time, or null if it can't be asked on the way. */
    fun peek(): Int?
    fun close()
}

/** What is sent and read over the home Wi-Fi (Govee's "LAN Control"). No Android code. */
object LanWire {
    const val GROUP = "239.255.255.250"
    const val SCAN_PORT = 4001
    const val REPLY_PORT = 4002
    const val PORT = 4003

    private fun msg(cmd: String, data: JSONObject) = JSONObject().put("msg", JSONObject().put("cmd", cmd).put("data", data)).toString()

    fun scan() = msg("scan", JSONObject().put("account_topic", "reserve"))
    fun ask() = msg("devStatus", JSONObject())
    fun power(on: Boolean) = msg("turn", JSONObject().put("value", if (on) 1 else 0))
    fun brightness(percent: Int) = msg("brightness", JSONObject().put("value", percent.coerceIn(1, 100)))
    fun color(rgb: Int) = tint(rgb, 0)
    fun white(kelvin: Int) = tint(0, kelvin.coerceIn(2000, 9000))
    private fun tint(rgb: Int, kelvin: Int) = msg(
        "colorwc", JSONObject()
            .put("color", JSONObject().put("r", rgb shr 16 and 255).put("g", rgb shr 8 and 255).put("b", rgb and 255))
            .put("colorTemInKelvin", kelvin)
    )

    /** The command's name and data, or null for anything else. */
    fun read(text: String): Pair<String, JSONObject>? = try {
        val m = JSONObject(text).getJSONObject("msg")
        m.getString("cmd") to m.getJSONObject("data")
    } catch (_: Throwable) {
        null
    }

    fun state(d: JSONObject): BulbLink.Now {
        val c = d.optJSONObject("color")
        val rgb = if (c == null) 0 else (c.optInt("r") shl 16) or (c.optInt("g") shl 8) or c.optInt("b")
        return BulbLink.Now(d.optInt("onOff") != 0, d.optInt("brightness").coerceIn(1, 100), rgb, d.optInt("colorTemInKelvin"))
    }
}

/**
 * The bulbs on the home Wi-Fi. No connection is held, so there is none to drop. Only bulbs with "LAN Control" switched on in the
 * Govee Home app answer.
 */
class Lan private constructor(private val socket: MulticastSocket, private val lock: WifiManager.MulticastLock?, private val awake: WifiManager.WifiLock?) {

    /** Bulb id to where it is. */
    private val found = ConcurrentHashMap<String, String>()
    /** Where a bulb is to what it last said, and when. */
    private val states = ConcurrentHashMap<String, Pair<Long, BulbLink.Now>>()
    @Volatile
    private var closed = false

    private val reader = Thread {
        val buffer = ByteArray(4096)
        while (!closed) try {
            val p = DatagramPacket(buffer, buffer.size)
            socket.receive(p)
            val (cmd, data) = LanWire.read(String(p.data, 0, p.length)) ?: continue
            val from = p.address.hostAddress ?: continue
            if (cmd == "scan") data.optString("device").takeIf { it.isNotEmpty() }?.let { found[it.uppercase()] = data.optString("ip").ifEmpty { from } }
            else if (cmd == "devStatus") states[from] = SystemClock.elapsedRealtime() to LanWire.state(data)
        } catch (_: Throwable) {
            if (socket.isClosed) break
        }
    }.apply { isDaemon = true; start() }

    private fun send(text: String, host: String, port: Int) {
        val bytes = text.toByteArray()
        socket.send(DatagramPacket(bytes, bytes.size, InetSocketAddress(InetAddress.getByName(host), port)))
    }

    /**
     * Looks for [bulbs]: a call to all, and one to every address beside the phone's, since some routers drop the first. Gives each
     * answering bulb's address.
     */
    private fun seek(bulbs: List<Bulb>, mine: String?, known: Map<String, String>): Map<String, String> {
        fun hits() = bulbs.mapNotNull { b -> found[b.device.uppercase()]?.let { b.device to it } }.toMap()
        val stem = mine?.substringBeforeLast('.', "").orEmpty()
        for (round in 0..2) {
            if (hits().size == bulbs.size) break
            try { send(LanWire.scan(), LanWire.GROUP, LanWire.SCAN_PORT) } catch (_: Throwable) {}
            for (b in bulbs) known[b.device]?.let { try { send(LanWire.scan(), it, LanWire.SCAN_PORT) } catch (_: Throwable) {} }
            if (round > 0 && stem.isNotEmpty()) for (i in 1..254) try { send(LanWire.scan(), "$stem.$i", LanWire.SCAN_PORT) } catch (_: Throwable) {}
            val end = SystemClock.elapsedRealtime() + 800
            while (hits().size < bulbs.size && SystemClock.elapsedRealtime() < end) Thread.sleep(50)
        }
        return hits()
    }

    fun link(host: String): Link = object : Link {
        override var sent = 0
        private fun put(text: String) {
            try {
                send(text, host, LanWire.PORT)
                sent++
            } catch (e: Exception) {
                throw IOException("Wi-Fi send failed: " + e.javaClass.simpleName)
            }
        }

        override fun now(): BulbLink.Now {
            for (i in 1..3) {
                val asked = SystemClock.elapsedRealtime()
                put(LanWire.ask())
                while (SystemClock.elapsedRealtime() - asked < 700) {
                    states[host]?.takeIf { it.first >= asked }?.let { return it.second }
                    Thread.sleep(20)
                }
            }
            throw IOException("the light did not answer over Wi-Fi")
        }

        override fun power(on: Boolean) = put(LanWire.power(on))
        override fun brightness(percent: Int) = put(LanWire.brightness(percent))
        override fun color(rgb: Int) = put(LanWire.color(rgb))
        override fun white(kelvin: Int) = put(LanWire.white(kelvin))
        override fun stay() {}
        override fun peek(): Int? {
            val last = states[host]?.second?.brightness
            put(LanWire.ask())
            return last
        }
        override fun close() {}
    }

    fun close() {
        closed = true
        socket.close()
        try { if (lock?.isHeld == true) lock.release() } catch (_: Throwable) {}
        try { if (awake?.isHeld == true) awake.release() } catch (_: Throwable) {}
    }

    companion object {
        /** Null if the phone is not on Wi-Fi. [log] says what was found. */
        @Suppress("DEPRECATION")
        fun find(ctx: Context, bulbs: List<Bulb>, log: (String) -> Unit): Pair<Lan, Map<String, String>>? {
            if (bulbs.isEmpty()) return null
            var socket: MulticastSocket? = null
            var lan: Lan? = null
            try {
                val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
                val nets = cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.let { n to it } }
                val wifi = nets.firstOrNull {
                    it.second.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !it.second.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                }?.first
                if (wifi == null) {
                    log("Wi-Fi lights: the phone is not on Wi-Fi")
                    return null
                }
                val vpn = nets.any { it.second.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
                val mine = cm.getLinkProperties(wifi)?.linkAddresses?.map { it.address }?.firstOrNull { it is java.net.Inet4Address }?.hostAddress
                socket = MulticastSocket(null as java.net.SocketAddress?).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(LanWire.REPLY_PORT))
                }
                // Past a VPN, straight onto the home network.
                try { wifi.bindSocket(socket) } catch (e: Exception) { log("Wi-Fi lights: the VPN would not let them by (" + e.javaClass.simpleName + ")") }
                try { socket.joinGroup(InetAddress.getByName(LanWire.GROUP)) } catch (_: Exception) {}
                val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
                val lock = wm?.createMulticastLock("calendaralarm:lights")?.apply { acquire() }
                // Or the Wi-Fi naps with the screen off and commands arrive in lumps.
                val mode = if (Build.VERSION.SDK_INT >= 34) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
                val awake = wm?.createWifiLock(mode, "calendaralarm:lights")?.apply { acquire() }
                val made = Lan(socket, lock, awake)
                lan = made
                val prefs = Prefs(ctx)
                val hits = made.seek(bulbs, mine, prefs.lanBulbs)
                if (hits.isNotEmpty()) prefs.lanBulbs = prefs.lanBulbs + hits
                log(
                    "Wi-Fi search: ${hits.size} of ${bulbs.size} lights answered" + (if (vpn) ", VPN is on" else "") +
                        if (hits.size < bulbs.size) ", no answer from " + bulbs.filter { it.device !in hits }.joinToString { it.name } +
                            " (is LAN Control on in Govee Home?)" else ""
                )
                return made to hits
            } catch (e: InterruptedException) {
                lan?.close()
                throw e
            } catch (e: Exception) {
                log("Wi-Fi lights failed: " + e.javaClass.simpleName + " " + e.message.orEmpty())
                if (lan != null) lan.close() else socket?.close()
                return null
            }
        }
    }
}

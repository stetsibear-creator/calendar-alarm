package com.fatherman.calendaralarm

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import java.io.IOException
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * One bulb over Bluetooth. Govee's internet service takes 10 commands a minute for a bulb, this as many as a smooth change needs.
 * Call off the main thread; everything that does not work is an IOException.
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class BulbLink private constructor(private val ctx: Context) : BluetoothGattCallback() {

    data class Now(val on: Boolean, val brightness: Int, val rgb: Int, val kelvin: Int)

    companion object {
        private val WRITE = UUID.fromString("00010203-0405-0607-0809-0a0b0c0d2b11")
        private val READ = UUID.fromString("00010203-0405-0607-0809-0a0b0c0d2b10")
        private val TELL = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val MODELS = setOf("H6006", "H6008", "H6009")

        /** A phone can only call one bulb at a time. */
        private val calling = ReentrantLock(true)

        fun allowed(ctx: Context) = Build.VERSION.SDK_INT < 31 ||
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED

        /** Why [b] can't be reached this way at all, or "". */
        fun obstacle(ctx: Context, b: Bulb): String = when {
            b.sku !in MODELS || BulbWire.address(b.device) == null -> "this light has no known Bluetooth control"
            !allowed(ctx) -> "\"Nearby devices\" is not allowed"
            !on(ctx) -> "Bluetooth is off"
            else -> ""
        }

        fun on(ctx: Context) = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

        /** Whether any of [bulbs] can be heard right now. False too if Bluetooth can't be used. */
        fun near(ctx: Context, bulbs: List<Bulb>): Boolean {
            if (Build.VERSION.SDK_INT < 31 || !allowed(ctx) || !on(ctx)) return false
            val prefs = Prefs(ctx)
            val known = (bulbs.mapNotNull { BulbWire.address(it.device) } +
                bulbs.mapNotNull { prefs.bulbLinks[it.device]?.substringAfter('@', "") } + prefs.bulbSeen.keys)
                .map { it.uppercase() }.filter { android.bluetooth.BluetoothAdapter.checkBluetoothAddress(it) }.distinct()
            val heard = java.util.concurrent.CountDownLatch(1)
            val found = java.util.concurrent.atomic.AtomicBoolean()
            val seen = object : ScanCallback() {
                override fun onScanResult(type: Int, r: ScanResult) {
                    val name = r.scanRecord?.deviceName ?: r.device.name ?: ""
                    if (r.device.address.uppercase() in known || bulbs.any { name.contains(it.sku, true) }) {
                        found.set(true)
                        heard.countDown()
                    }
                }

                override fun onScanFailed(code: Int) { heard.countDown() }
            }
            try {
                val scanner = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner ?: return false
                val lit = ctx.getSystemService(android.os.PowerManager::class.java).isInteractive
                // Without a filter Android stops looking while the screen is off.
                val filters = if (lit) null else known.map { ScanFilter.Builder().setDeviceAddress(it).build() }
                scanner.startScan(filters, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), seen)
                try {
                    heard.await(10, TimeUnit.SECONDS)
                } finally {
                    scanner.stopScan(seen)
                }
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                return false
            }
            return found.get()
        }

        /** A bulb [seek] found. [sure] is false where only the kind of bulb is known to be right. */
        data class Seen(val device: BluetoothDevice, val sure: Boolean)

        /** Looks for all [bulbs] at once; BulbWire.pair says which is which. [log] gets what was seen if one is missing. */
        fun seek(ctx: Context, bulbs: List<Bulb>, log: (String) -> Unit): Map<String, Seen> {
            // Before Android 12 looking around needs the location permission, which this app does not ask for.
            if (Build.VERSION.SDK_INT < 31 || bulbs.isEmpty()) return emptyMap()
            val lit = ctx.getSystemService(android.os.PowerManager::class.java).isInteractive
            // Those reached before can be called without looking, which is all that works well while the screen is off.
            if (!lit && bulbs.all { it.device in Prefs(ctx).bulbLinks }) return emptyMap()
            val prefs = Prefs(ctx)
            val known = prefs.bulbLinks.mapValues { it.value.substringAfter('@', "") }
            val before = prefs.bulbSeen
            val devices = java.util.concurrent.ConcurrentHashMap<String, BluetoothDevice>()
            val names = java.util.concurrent.ConcurrentHashMap<String, String>()
            val lights = java.util.concurrent.ConcurrentHashMap<String, Int>()
            val all = java.util.concurrent.CountDownLatch(1)
            val failed = java.util.concurrent.atomic.AtomicInteger()
            val seen = object : ScanCallback() {
                override fun onScanResult(type: Int, r: ScanResult) {
                    val name = r.scanRecord?.deviceName ?: r.device.name ?: ""
                    if (bulbs.any { name.contains(it.sku, true) }) lights[name.takeLast(10) + "/" + r.device.address.replace(":", "").takeLast(4)] = r.rssi
                    // With the screen off a bulb may come without its name.
                    val called = name.ifEmpty { before[r.device.address].orEmpty() }
                    if (bulbs.any { called.contains(it.sku, true) || r.device.address.equals(BulbWire.address(it.device), true) }) {
                        devices[r.device.address] = r.device
                        names[r.device.address] = called
                    }
                    if (BulbWire.pair(bulbs, names.toMap(), known).sure.size == bulbs.size) all.countDown()
                }

                override fun onScanFailed(code: Int) {
                    failed.set(code)
                    all.countDown()
                }
            }
            try {
                val scanner = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner ?: return emptyMap()
                // Without a filter Android stops looking while the screen is off; with one only the exact addresses are found.
                val filters = if (lit) null else (bulbs.mapNotNull { BulbWire.address(it.device) } + known.values + before.keys)
                    .map { it.uppercase() }.filter { android.bluetooth.BluetoothAdapter.checkBluetoothAddress(it) }.distinct()
                    .map { ScanFilter.Builder().setDeviceAddress(it).build() }
                scanner.startScan(filters, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), seen)
                try {
                    all.await(6, TimeUnit.SECONDS)
                } finally {
                    scanner.stopScan(seen)
                }
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                log("Bluetooth search failed: " + e.javaClass.simpleName)
            }
            val at = names.toMap()
            val pairs = BulbWire.pair(bulbs, at, known)
            val named = at.filterValues { n -> bulbs.any { n.contains(it.sku, true) } }
            if (named.isNotEmpty()) prefs.bulbSeen = before + named
            if (pairs.sure.size < bulbs.size) log(
                "Bluetooth search: found ${pairs.all.size} of ${bulbs.size}" +
                    (if (pairs.guessed.isNotEmpty()) ", ${pairs.guessed.size} by kind" else "") +
                    (if (failed.get() != 0) ", error ${failed.get()}" else "") +
                    ", looked for " + bulbs.joinToString { BulbWire.address(it.device).orEmpty().replace(":", "").takeLast(4) } +
                    ", seen: " + lights.entries.joinToString { it.key + " " + it.value }.ifEmpty { "no Govee bulbs" }
            )
            return pairs.all.mapNotNull { (light, address) ->
                devices[address]?.let { light to Seen(it, light in pairs.sure) }
            }.toMap()
        }

        /** [seen] is the bulb as [seek] found it. [giveUp] is asked once it is this bulb's turn. */
        fun open(ctx: Context, b: Bulb, found: Seen?, log: (String) -> Unit = {}, giveUp: () -> Boolean): BulbLink {
            val seen = found?.device
            calling.lockInterruptibly()
            try {
                if (giveUp()) throw IOException("other lights were not reached")
                val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: throw IOException("no Bluetooth")
                // "address type, encrypted@address" from the last time.
                val last = Prefs(ctx).bulbLinks[b.device].orEmpty()
                val was = last.substringBefore('@')
                val address = last.substringAfter('@', "").ifEmpty { BulbWire.address(b.device) } ?: throw IOException("no address")
                fun direct(type: Int): BluetoothDevice =
                    if (Build.VERSION.SDK_INT >= 33) adapter.getRemoteLeDevice(address, type) else adapter.getRemoteDevice(address)

                var why = IOException("not found nearby")
                fun failed(at: Long, e: Throwable) = log(
                    "a call did not work after " + String.format(java.util.Locale.US, "%.1f s", (SystemClock.elapsedRealtime() - at) / 1000.0) +
                        ": " + (e.message ?: e.javaClass.simpleName)
                )
                fun attempt(d: BluetoothDevice, type: String, ms: Long): BulbLink? {
                    // Newer software hangs up on a plain command, so the other way needs a new call.
                    for (sealed in if (was.endsWith("e")) listOf(true, false) else listOf(false, true)) {
                        val link = BulbLink(ctx)
                        val at = SystemClock.elapsedRealtime()
                        try {
                            link.connect(d, ms)
                        } catch (e: Throwable) {
                            link.close()
                            if (e is IOException) why = e else throw e
                            failed(at, e)
                            return null
                        }
                        try {
                            link.greet(sealed)
                            val now = type + (if (link.key != null) "e" else "p") + "@" + d.address
                            // A guess is not kept, or two lights could stay swapped.
                            if (found?.sure != false && now != last) Prefs(ctx).bulbLinks = Prefs(ctx).bulbLinks + (b.device to now)
                            return link
                        } catch (e: Throwable) {
                            link.close()
                            if (e is IOException) why = e else throw e
                            failed(at, e)
                            Thread.sleep(300)
                        }
                    }
                    return null
                }
                if (seen != null) {
                    val type = if (Build.VERSION.SDK_INT >= 35 && seen.addressType == BluetoothDevice.ADDRESS_TYPE_RANDOM) "1" else "0"
                    for (i in 1..3) {
                        attempt(seen, type, 6_000)?.let { return it }
                        Thread.sleep(300)
                    }
                    throw IOException("found, but " + why.message)
                }
                // Never reached before, it can be either type.
                val types = if (was.isNotEmpty()) listOf(was[0].digitToInt()) else if (Build.VERSION.SDK_INT >= 33) listOf(1, 0) else listOf(0)
                for (type in types) attempt(direct(type), type.toString(), 5_000)?.let { return it }
                throw IOException("not found nearby")
            } catch (e: SecurityException) {
                throw IOException("Bluetooth is not allowed")
            } catch (e: IllegalStateException) {
                throw IOException("Bluetooth is off")
            } finally {
                calling.unlock()
            }
        }
    }

    private val events = LinkedBlockingQueue<String>()
    private val answers = LinkedBlockingQueue<ByteArray>()
    private var gatt: BluetoothGatt? = null
    private var out: BluetoothGattCharacteristic? = null
    private var kind = BulbWire.NEW_COLOR
    private var kindKnown = false
    private var key: ByteArray? = null
    @Volatile
    private var gone = false
    private var lastSent = 0L
    /** Whether this bulb confirms commands; null until the first one. */
    private var confirms: Boolean? = null
    /** For the Alarm log: how many commands it confirmed and how long that took, all together and at most. */
    var confirmed = 0
        private set
    var waited = 0L
        private set
    var slowest = 0L
        private set
    /** Commands sent again because the bulb did not confirm them. */
    var repeated = 0
        private set
    var sent = 0
        private set
    /** How strong the bulb was heard when the call began, in dBm; 0 if it did not say. */
    @Volatile
    var signal = 0
        private set
    /** Android's number for what went wrong, for the Alarm log. */
    @Volatile
    private var code = 0

    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS) code = status
        if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) events.offer("up")
        else if (state == BluetoothProfile.STATE_DISCONNECTED) {
            gone = true
            events.offer("gone")
        }
    }

    override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS) signal = rssi
        events.offer("signal")
    }

    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { events.offer("services") }
    override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { events.offer("told") }
    override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { events.offer("written") }

    @Deprecated("The newer form calls this one")
    override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
        c.value?.let { answers.offer(it.copyOf()) }
    }

    private fun await(what: String, ms: Long): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (true) {
            val e = events.poll(maxOf(0L, end - SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS) ?: return false
            if (e == what) return true
            if (e == "gone") throw IOException("the light hung up" + if (code != 0) " ($code)" else "")
        }
    }

    private fun connect(d: BluetoothDevice, ms: Long) {
        val g = d.connectGatt(ctx, false, this, BluetoothDevice.TRANSPORT_LE) ?: throw IOException("no connection")
        gatt = g
        if (!await("up", ms)) throw IOException("no answer to the call")
        if (!g.discoverServices() || !await("services", 8_000)) throw IOException("the light did not list its controls")
        val all = g.services.flatMap { it.characteristics }
        out = all.firstOrNull { it.uuid == WRITE } ?: throw IOException("unknown Bluetooth controls")
        val read = all.firstOrNull { it.uuid == READ } ?: throw IOException("unknown Bluetooth controls")
        g.setCharacteristicNotification(read, true)
        read.getDescriptor(TELL)?.let {
            it.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            if (g.writeDescriptor(it)) await("told", 3_000)
        }
        if (g.readRemoteRssi()) await("signal", 1_000)
    }

    /** Finds out whether it listens, with or without encryption. */
    private fun greet(sealed: Boolean) {
        if (sealed) {
            answers.clear()
            write(BulbWire.seal(BulbWire.FIRST_KEY, hello(1)))
            val end = SystemClock.elapsedRealtime() + 2_500
            var k: ByteArray? = null
            while (k == null) {
                val a = answers.poll(maxOf(0L, end - SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS) ?: throw IOException("the light did not answer")
                k = BulbWire.sessionKey(a)
            }
            write(BulbWire.seal(BulbWire.FIRST_KEY, hello(2)))
            answers.poll(1_000, TimeUnit.MILLISECONDS)
            key = k
        }
        ask(BulbWire.POWER) ?: throw IOException("the light did not answer")
    }

    private fun hello(step: Int): ByteArray {
        val any = java.security.SecureRandom()
        return BulbWire.frame(0xE7, step, *IntArray(17) { any.nextInt(256) })
    }

    private fun write(bytes: ByteArray) {
        val g = gatt ?: throw IOException("no connection")
        val c = out ?: throw IOException("no connection")
        if (gone) throw IOException("the light hung up" + if (code != 0) " ($code)" else "")
        // Some bulbs hang up on the kind of writing they do not know.
        c.writeType = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        c.value = bytes
        var tries = 0
        while (!g.writeCharacteristic(c)) {
            if (gone || ++tries > 20) throw IOException("the light took no command")
            Thread.sleep(50)
        }
        await("written", 2_000)
        sent++
        lastSent = SystemClock.elapsedRealtime()
    }

    private fun send(f: ByteArray) = write(key?.let { BulbWire.seal(it, f) } ?: f)

    /** Waits for the answer that starts with [first] and [second]. */
    private fun answer(first: Int, second: Int, ms: Long): ByteArray? {
        val end = SystemClock.elapsedRealtime() + ms
        while (true) {
            val raw = answers.poll(maxOf(0L, end - SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS) ?: return null
            val k = key
            val f = if (k == null) raw else BulbWire.open(k, raw) ?: continue
            if (BulbWire.valid(f) && f[0] == first.toByte() && f[1] == second.toByte()) return f
        }
    }

    private fun ask(what: Int): ByteArray? {
        for (i in 1..2) {
            answers.clear()
            send(BulbWire.ask(what))
            answer(0xAA, what, 1_200)?.let { return it }
        }
        return null
    }

    fun now(): Now {
        fun at(f: ByteArray, i: Int) = f[i].toInt() and 255
        val p = ask(BulbWire.POWER) ?: throw IOException("the light did not answer")
        val b = ask(BulbWire.BRIGHTNESS) ?: throw IOException("the light did not answer")
        val c = ask(BulbWire.COLOR)?.takeIf { at(it, 2) == BulbWire.NEW_COLOR }
        // It writes colors the new way itself, so there is nothing to find out.
        if (c != null) kindKnown = true
        return Now(
            at(p, 2) != 0, at(b, 2).coerceIn(1, 100),
            if (c == null) 0 else (at(c, 3) shl 16) or (at(c, 4) shl 8) or at(c, 5),
            if (c == null) 0 else (at(c, 6) shl 8) or at(c, 7)
        )
    }

    fun power(on: Boolean) { command(BulbWire.power(on)) }
    fun brightness(percent: Int) { command(BulbWire.brightness(percent)) }
    fun color(rgb: Int) = tint { BulbWire.color(rgb, it) }
    fun white(kelvin: Int) = tint { BulbWire.white(kelvin, it) }

    /**
     * Sends [f] and waits until the bulb says it is done. Sent without waiting, commands pile up in the bulb: it falls behind, loses
     * some, and in the end stops answering or hangs up. Gives its answer, or null if it never confirms.
     */
    private fun command(f: ByteArray): ByteArray? {
        for (i in 1..3) {
            answers.clear()
            val at = SystemClock.elapsedRealtime()
            send(f)
            val a = answer(0x33, f[1].toInt() and 255, if (confirms == false) 350 else 1_500)
            if (a != null) {
                val took = SystemClock.elapsedRealtime() - at
                confirms = true
                confirmed++
                waited += took
                slowest = maxOf(slowest, took)
                return a
            }
            if (confirms != true) {
                confirms = false
                return null
            }
            repeated++
        }
        return null
    }

    /** The bulb says whether it knows this way of writing a color; if not, the older one is used from then on. */
    private fun tint(f: (Int) -> ByteArray) {
        val a = command(f(kind))
        if (!kindKnown && a != null && a[2].toInt() != 0) {
            kind = BulbWire.OLD_COLOR
            command(f(kind))
        }
        kindKnown = true
    }

    /** A bulb hangs up when nothing comes for a while. */
    fun stay() {
        if (gone) throw IOException("the light hung up" + if (code != 0) " ($code)" else "")
        if (SystemClock.elapsedRealtime() - lastSent >= 2_000) ask(BulbWire.POWER)
        if (events.size > 50) events.clear()
    }

    val lost get() = gone

    fun close() {
        gone = true
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Throwable) {
        }
        gatt = null
    }
}

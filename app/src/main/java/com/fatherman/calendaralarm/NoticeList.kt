package com.fatherman.calendaralarm

import android.content.Context
import android.util.Base64
import android.view.Gravity
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The one list of short sounds that Clock's notifications and the Lucid tab share: the same sounds, names, titles,
 * stars and order in both. The Lucid page calls them by its own ids; here they are Clock's keys.
 */
object SoundShare {
    val TITLES = listOf("note" to "Notification noises", "rc" to "Reality check noises", "cue" to "Dream cue noises")
    /** As a random sound's only entry: whatever the dream cues are set to, with their shares. */
    const val DREAM = "@dream"
    const val MOST = 8
    /** The rate of the page's own recordings. */
    private const val RATE = 22050

    /** How long each built-in one lasts, in ms (from the files in res/raw). */
    private val lengths = mapOf("n_bowl_crystal" to 5700, "n_bowl_deep" to 3600, "n_bowl_deeper" to 4200, "n_bowl_high" to 5700, "n_bowl_low" to 5700, "n_bowl_mid" to 5700, "n_bowl_ring" to 4500, "n_bowl_ring2" to 4500, "n_bowl_stick" to 3600, "n_chime" to 2000, "n_cue_a" to 3200, "n_cue_b" to 3200, "n_ding" to 2000, "n_double_ding" to 1800, "n_drop" to 450, "n_fall" to 1500, "n_glass" to 1800, "n_harp" to 2200, "n_kalimba" to 1700, "n_marimba" to 1400, "n_pop" to 300, "n_rc1" to 1900, "n_rc10" to 2600, "n_rc11" to 3200, "n_rc12" to 3000, "n_rc13" to 3000, "n_rc14" to 3000, "n_rc2" to 1900, "n_rc3" to 1000, "n_rc4" to 1200, "n_rc5" to 3200, "n_rc6" to 2800, "n_rc7" to 2600, "n_rc8" to 3000, "n_rc9" to 2800, "n_rise" to 1500, "n_wood" to 600)

    /** "1.9 s", as the page shows it; "" if it cannot be told. A notification is cut off at [Sounds.NOTICE_MS]. */
    fun length(ctx: Context, key: String): String {
        val ms = lengths[key] ?: Sounds.fileFor(ctx, key)?.let { f ->
            try {
                val r = android.media.MediaMetadataRetriever()
                try { r.setDataSource(f.absolutePath); r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toInt() } finally { r.release() }
            } catch (_: Throwable) { null }
        } ?: return ""
        return String.format(java.util.Locale.US, "%.1f s", ms / 1000f)
    }

    private val bowls = mapOf("bl" to "low", "bm" to "mid", "bh" to "high", "bc" to "crystal", "bs" to "stick", "bd" to "deep", "bx" to "deeper", "br" to "ring", "bq" to "ring2")

    private fun map(s: String) = try { JSONObject(s) } catch (_: Throwable) { JSONObject() }
    private fun strings(o: JSONObject) = o.keys().asSequence().associateWith { o.optString(it) }

    /** The page's ids of his own sounds, each with the key of its file here. */
    private fun owns(p: Prefs): Map<String, String> = strings(map(p.cueOwnIds))
    private fun keep(p: Prefs, m: Map<String, String>) { p.cueOwnIds = JSONObject(m).toString() }

    fun key(p: Prefs, id: String): String? = when {
        id == "A" -> "n_cue_a"
        id == "B" -> "n_cue_b"
        id in bowls -> "n_bowl_" + bowls[id]
        id.startsWith("rc") -> "n_$id"
        id.startsWith("n_") -> id
        else -> owns(p)[id]
    }

    fun title(p: Prefs, key: String): String {
        val own = map(p.soundTitles).optString(key)
        return when {
            own == "note" || own == "cue" || own == "rc" -> own
            key.startsWith("n_rc") -> "rc"
            key.startsWith("n_cue") || key.startsWith("n_bowl") -> "cue"
            else -> "note"
        }
    }

    fun setTitle(p: Prefs, key: String, title: String) {
        p.soundTitles = map(p.soundTitles).put(key, title).toString()
    }

    /** The dream cues as they are ticked now, each with its share. */
    fun dream(p: Prefs): List<Pair<String, Int>> {
        val out = try {
            val a = JSONArray(p.cueMix)
            (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("key") to o.getInt("p") } }
        } catch (_: Throwable) { emptyList() }
        return out.ifEmpty { listOf("n_cue_a" to 100) }
    }

    /** Something was changed here, so the page takes it over when it is next opened. */
    fun changed(p: Prefs) { p.shareChanged = true }

    private fun ownKeys(ctx: Context, p: Prefs): Map<String, String> {
        val there = Sounds.noticeImports(ctx)
        val m = owns(p).filterValues { it in there }.toMutableMap()
        for (k in there) if (k !in m.values) m["k" + k.removePrefix(Sounds.NOTE).substringBefore('~')] = k
        keep(p, m)
        return m
    }

    fun get(ctx: Context): String {
        val p = Prefs(ctx)
        val m = ownKeys(ctx, p)
        val ids = listOf("A", "B") + bowls.keys + (1..14).map { "rc$it" } +
            Sounds.notices.map { it.key }.filter { it.startsWith("n_") && !it.startsWith("n_bowl") && !it.startsWith("n_cue") && !it.startsWith("n_rc") } + m.keys
        val byKey = ids.mapNotNull { id -> key(p, id)?.let { it to id } }.toMap()
        val own = JSONArray()
        for ((id, k) in m) {
            val f = Sounds.fileFor(ctx, k) ?: continue
            own.put(JSONObject().put("id", id).put("name", Sounds.label(ctx, p, k)).put("v", f.length().toString() + "." + f.lastModified()))
        }
        val titles = JSONObject()
        val names = JSONObject()
        for (id in ids) {
            val k = key(p, id) ?: continue
            titles.put(id, title(p, k))
            if (p.soundName(k).isNotEmpty()) names.put(id, p.soundName(k))
        }
        return JSONObject().put("own", own).put("titles", titles).put("names", names).put("set", p.shareChanged)
            .put("pin", JSONArray(p.favoriteSounds.mapNotNull { byKey[it] }))
            .put("order", JSONArray(p.soundOrder.mapNotNull { byKey[it] })).toString()
    }

    fun set(ctx: Context, json: String) {
        val p = Prefs(ctx)
        val o = JSONObject(json)
        fun list(a: JSONArray) = (0 until a.length()).mapNotNull { key(p, a.getString(it)) }
        val all = Sounds.notices.map { it.key } + Sounds.noticeImports(ctx)
        val order = list(o.getJSONArray("order"))
        val pins = list(o.getJSONArray("pin"))
        // The alarm songs keep their own stars and places.
        p.favoriteSounds = p.favoriteSounds.filter { it !in all }.toSet() + pins
        p.soundOrder = order + p.soundOrder.filter { it !in all }
        val names = o.getJSONObject("names")
        val titles = o.getJSONObject("titles")
        for (id in titles.keys()) {
            val k = key(p, id) ?: continue
            setTitle(p, k, titles.getString(id))
            val name = names.optString(id)
            val usual = Sounds.notices.firstOrNull { it.key == k }?.label ?: Sounds.plain(k.substringAfter('~'))
            if (name.isNotEmpty()) p.nameSound(k, if (name == usual) "" else name)
        }
        val mix = o.getJSONArray("mix")
        val out = JSONArray()
        for (i in 0 until mix.length()) {
            val x = mix.getJSONObject(i)
            val k = key(p, x.getString("id")) ?: continue
            out.put(JSONObject().put("key", k).put("p", x.getInt("p")))
        }
        p.cueMix = out.toString()
        p.shareChanged = false
    }

    /** One of the page's own recordings, so notifications can use it too. */
    fun ownPut(ctx: Context, id: String, name: String, b64: String): Boolean = try {
        val p = Prefs(ctx)
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        val data = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(data)
        val m = owns(p).toMutableMap()
        val old = m[id]?.takeIf { Sounds.fileFor(ctx, it) != null }
        val safe = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(50).ifBlank { "my sound" }
        val key = old ?: (Sounds.NOTE + System.currentTimeMillis() + "~" + safe + ".wav")
        Clips.write(File(Sounds.noticeDir(ctx), key.removePrefix(Sounds.NOTE)), Clips.Sound(RATE, data))
        m[id] = key
        keep(p, m)
        true
    } catch (_: Throwable) { false }

    /** The sound of one imported here, as the page keeps its own: one channel, 16 bit. */
    fun ownGet(ctx: Context, id: String): String = try {
        val f = Sounds.fileFor(ctx, owns(Prefs(ctx))[id]!!)!!
        val s = Clips.decode(f.absolutePath)!!
        val n = minOf((s.data.size.toLong() * RATE / s.rate).toInt(), RATE * 30)
        val out = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until n) out.putShort(s.data[(i.toLong() * s.rate / RATE).toInt()])
        Base64.encodeToString(out.array(), Base64.NO_WRAP)
    } catch (_: Throwable) { "" }

    fun remove(ctx: Context, key: String) {
        val p = Prefs(ctx)
        Sounds.fileFor(ctx, key)?.delete()
        Clips.original(ctx, key.substringAfter(':')).delete()
        p.nameSound(key, "")
        p.favoriteSounds = p.favoriteSounds - key
        p.soundOrder = p.soundOrder - key
        keep(p, owns(p).filterValues { it != key })
        val mix = dream(p).filter { it.first != key }
        p.cueMix = JSONArray(mix.map { JSONObject().put("key", it.first).put("p", it.second) }).toString()
    }

    fun ownDelete(ctx: Context, id: String) {
        owns(Prefs(ctx))[id]?.let { remove(ctx, it) }
    }

    /** Shares that add up to 100, keeping the sizes of the unlocked ones relative to each other. [fixed] stays as set. */
    fun shares(list: List<RandomSound.Entry>, fixed: Int): List<RandomSound.Entry> {
        if (list.isEmpty()) return list
        if (list.size == 1) return listOf(list[0].copy(share = 100))
        val free = list.indices.filter { it != fixed && !list[it].locked }
        if (free.isEmpty()) return list
        var held = list.indices.filter { it !in free && it != fixed }.sumOf { list[it].share }
        val out = list.toMutableList()
        if (fixed >= 0) {
            val v = list[fixed].share.coerceIn(1, maxOf(1, 100 - held - free.size))
            out[fixed] = list[fixed].copy(share = v)
            held += v
        }
        var left = maxOf(free.size, 100 - held)
        val sum = free.sumOf { list[it].share }.coerceAtLeast(1)
        free.forEachIndexed { n, i ->
            val after = free.size - 1 - n
            val v = if (after == 0) left else Math.round(list[i].share * (100 - held) / sum.toFloat()).coerceIn(1, left - after)
            out[i] = list[i].copy(share = v)
            left -= v
        }
        return out
    }
}

/**
 * The shared list, for a notification: what is ticked with its share, "Same as the dream cues", and the three
 * titles with every sound under one of them. [usual] is the title that is open at first.
 */
fun Ui.noticeList(selected: String, open: MutableSet<String>, ringOf: (String) -> Ring, redraw: () -> Unit, onPick: (String) -> Unit) {
    val app = act as MainActivity
    val prefs = app.prefs
    val same = RandomSound.ticked(selected) == listOf(SoundShare.DREAM)
    val there = Sounds.noticeImports(app)
    fun exists(key: String) = Sounds.notices.any { it.key == key } || key in there
    val ticked: List<RandomSound.Entry> = when {
        same -> SoundShare.dream(prefs).filter { exists(it.first) }.map { RandomSound.Entry(it.first, it.second) }
        RandomSound.on(selected) -> RandomSound.entries(selected).filter { exists(it.key) }
        else -> listOf(RandomSound.Entry(Sounds.notice(app, selected), 100))
    }.ifEmpty { listOf(RandomSound.Entry(Sounds.notices[0].key, 100)) }
    fun put(list: List<RandomSound.Entry>) = onPick(if (list.size == 1) list[0].key else RandomSound.shared(list))
    fun name(key: String) = Sounds.label(app, prefs, key)

    if (RingTest.what == RingTest.SOUND) seekBar()
    note("Ticked (${ticked.size} of ${SoundShare.MOST})" + if (same) ": the dream cues" else "")
    for ((i, x) in ticked.withIndex()) {
        if (ticked.size == 1 || same) { text(name(x.key) + ": " + x.share + "%"); continue }
        var share = x.share
        // The name and its lock on one line, the share below, as on the Lucid tab.
        val line = hrow(8)
        line.addView(label2(name(x.key), 15f), LinearLayout.LayoutParams(0, -2, 1f))
        val lock = plainButton(if (x.locked) "\uD83D\uDD12" else "\uD83D\uDD13", false)
        lock.contentDescription = (if (x.locked) "Unlock " else "Lock ") + name(x.key)
        tapped(lock, lock.text.toString()) { put(ticked.mapIndexed { n, e -> if (n == i) e.copy(locked = !e.locked) else e }) }
        lock.minWidth = dp(64)
        lock.minimumWidth = dp(64)
        line.addView(lock, LinearLayout.LayoutParams(dp(64), -2))
        if (x.locked) text("Share: $share% (locked)")
        else slider("Share", share, 1, 100, {
            put(SoundShare.shares(ticked.mapIndexed { n, e -> if (n == i) e.copy(share = share) else e }, i))
        }) { share = it }
    }
    check("Same as the dream cues", same) { on -> onPick(if (on) RandomSound.of(listOf(SoundShare.DREAM)) else RandomSound.shared(ticked)) }

    fun tick(key: String) {
        val has = ticked.any { it.key == key }
        if (has && ticked.size == 1) return
        if (!has && ticked.size >= SoundShare.MOST) {
            android.widget.Toast.makeText(app, "${SoundShare.MOST} sounds at once is the most", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val next = if (has) ticked.filter { it.key != key } else ticked + RandomSound.Entry(key, maxOf(1, 100 / (ticked.size + 1)))
        put(SoundShare.shares(next.map { it.copy(locked = false) }, if (has) -1 else next.size - 1))
    }

    fun edit(key: String) {
        var typed = name(key)
        var title = SoundShare.title(prefs, key)
        val own = Sounds.fileFor(app, key) != null
        sheet("Sound settings") { d, again ->
            field(typed, "Name").addTextChangedListener(afterText { typed = it })
            note("Title")
            for ((t, words) in SoundShare.TITLES) button(words, main = t == title) { title = t; again() }
            if (own) button("Cut") { d.dismiss(); cutNotice(app, key, redraw) }
            val cancel = Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() }
            val save = Choice(0, "Save", main = true) {
                val usual = Sounds.notices.firstOrNull { it.key == key }?.label ?: Sounds.plain(key.substringAfter('~'))
                prefs.nameSound(key, typed.trim().let { if (it == usual) "" else it })
                SoundShare.setTitle(prefs, key, title)
                SoundShare.changed(prefs)
                open.add("nts_$title")
                d.dismiss()
                redraw()
            }
            val trash = Choice(R.drawable.ic_trash, "", "Delete ${name(key)}") {
                d.dismiss()
                RingTest.stop()
                SoundShare.remove(app, key)
                SoundShare.changed(prefs)
                val left = ticked.filter { it.key != key }
                if (left.size < ticked.size && !same) put(SoundShare.shares(left.ifEmpty { listOf(RandomSound.Entry(Sounds.notices[0].key, 100)) }, -1)) else redraw()
            }
            if (own) pictureRow(cancel, trash, save, high = 56) else pictureRow(cancel, save, high = 56)
        }
    }

    fun Ui.fill(key: String, r: LinearLayout) {
        val playing = RingTest.what == RingTest.SOUND && RingTest.key == key
        val stars = prefs.favoriteSounds
        soundCells(r, listOf(name(key), SoundShare.length(app, key)).filter { it.isNotEmpty() }.joinToString(" \u00B7 "), ticked.any { it.key == key }, key in stars, {
            prefs.favoriteSounds = if (key in stars) stars - key else stars + key
            SoundShare.changed(prefs)
            redraw()
        }, { if (!same) tick(key) }, { edit(key) }, playing) {
            if (playing) RingTest.stop() else {
                RingTest.start(act, ringOf(key), RingTest.SOUND, true, onEnd = redraw)
                redraw()
            }
        }
    }

    // The title of notifications stands first and is open at first.
    if (open.add("nts_seen")) open.add("nts_note")
    val (starred, others) = Sounds.ordered(app, true).partition { it in prefs.favoriteSounds }
    for ((t, words) in SoundShare.TITLES) {
        val mine = (starred + others).filter { SoundShare.title(prefs, it) == t }
        expander("nts_$t", "$words (${mine.count { k -> ticked.any { it.key == k } }} of ${mine.size})", "", open, redraw) {
            fun part(list: List<String>) = dragList(list, { moved ->
                // Dragging in one title keeps the order of the others.
                val all = starred.filter { it !in list } + moved + others.filter { it !in list }
                prefs.soundOrder = all + prefs.soundOrder.filter { it !in all }
                SoundShare.changed(prefs)
                redraw()
            }, SmallCell().high, small = SmallCell()) { key, r -> fill(key, r) }
            wider(SOUND_ROOM) {
                val top = mine.filter { it in starred }
                val rest = mine.filter { it !in starred }
                if (top.isNotEmpty()) part(top)
                if (rest.isNotEmpty()) part(rest)
                if (mine.isEmpty()) note("No sounds under this title")
            }
        }
    }
    button("Add my own sound") {
        app.pickSound({ key ->
            SoundShare.changed(prefs)
            if (same) redraw() else put(SoundShare.shares(ticked + RandomSound.Entry(key, maxOf(1, 100 / (ticked.size + 1))), ticked.size).take(SoundShare.MOST))
        }, redraw, true)
    }
}

/** Cuts one of his own notification sounds. The whole recording is kept, so the cut can be changed again. */
private fun Ui.cutNotice(app: MainActivity, key: String, redraw: () -> Unit) {
    val file = Sounds.fileFor(app, key) ?: return
    val original = Clips.original(app, key.substringAfter(':'))
    val whole = Clips.read(original) ?: Clips.decode(file.absolutePath) ?: return
    ClipPlayer.stopTest()
    var from = 0
    var to = minOf(whole.ms, Sounds.NOTICE_MS.toInt())
    sheet("Cut the sound") { d, _ ->
        val long = label2("", 15f, Theme.accent)
        long.gravity = Gravity.CENTER
        fun words() { long.text = String.format(java.util.Locale.US, "%.1f s long", (to - from) / 1000f) }
        words()
        box.addView(long, LinearLayout.LayoutParams(-1, -2))
        box.addView(TrimView(act, Clips.peaks(whole, 90), whole.ms, from, to, Theme.fit(Theme.accent, back), Theme.fit(Theme.dim, back), Theme.bg) { a, z ->
            ClipPlayer.stopTest()
            from = a
            to = z
            words()
        }, LinearLayout.LayoutParams(-1, dp(136)).also { it.topMargin = dp(6) })
        wideButton(R.drawable.ic_play, "Test") {
            val f = Clips.draft(app)
            Clips.write(f, Clips.cut(whole, Clip(from, to)))
            ClipPlayer.play(app, f, "draft") {}
        }
        pictureRow(
            Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() },
            Choice(0, "Save", main = true) {
                ClipPlayer.stopTest()
                if (!original.exists()) Clips.write(original, whole)
                Clips.write(file, Clips.cut(whole, Clip(from, to)))
                SoundShare.changed(app.prefs)
                d.dismiss()
                redraw()
            }, high = 56
        )
    }
}

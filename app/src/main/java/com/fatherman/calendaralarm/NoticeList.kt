package com.fatherman.calendaralarm

import android.widget.ScrollView
import android.view.ViewGroup
import android.view.View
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
    /** How "Same as the dream cues" was kept until December 2026: see [settle]. */
    private const val DREAM = "random:@dream"
    const val MOST = 8
    /** The rate of the page's own recordings. */
    private const val RATE = 22050

    /** How long each built-in one lasts, in ms (from the files in res/raw). */
    private val lengths = mapOf("n_bowl_crystal" to 5700, "n_bowl_deep" to 3600, "n_bowl_deeper" to 4200, "n_bowl_high" to 5700, "n_bowl_low" to 5700, "n_bowl_mid" to 5700, "n_bowl_ring" to 4500, "n_bowl_ring2" to 4500, "n_bowl_stick" to 3600, "n_chime" to 2000, "n_cue_a" to 3200, "n_cue_b" to 3200, "n_ding" to 2000, "n_double_ding" to 1800, "n_drop" to 450, "n_fall" to 1500, "n_glass" to 1800, "n_harp" to 2200, "n_kalimba" to 1700, "n_marimba" to 1400, "n_pop" to 300, "n_rc1" to 4500, "n_rc10" to 5000, "n_rc11" to 5000, "n_rc12" to 5000, "n_rc13" to 4200, "n_rc14" to 5000, "n_rc2" to 3800, "n_rc3" to 2600, "n_rc4" to 2800, "n_rc5" to 3200, "n_rc6" to 3600, "n_rc7" to 4000, "n_rc8" to 5000, "n_rc9" to 5500, "n_rise" to 1500, "n_wood" to 600)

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

    /** [key] with sounds of its own: what was "Same as the dream cues" gets those as they are now. */
    fun own(p: Prefs, key: String): String {
        if (key != DREAM) return key
        val mix = dream(p)
        return if (mix.size == 1) mix[0].first else RandomSound.shared(mix.map { RandomSound.Entry(it.first, it.second) })
    }

    /** Once: every alarm, folder, loadout and default that was "Same as the dream cues" keeps what it plays. Also after a restore. */
    fun settle(ctx: Context) {
        try {
            val to = own(Prefs(ctx), DREAM)
            for (file in listOf("settings", "alarms", "timers")) {
                val sp = Storage.ctx(ctx).getSharedPreferences(file, Context.MODE_PRIVATE)
                val old = sp.all.filterValues { it is String && DREAM in it }
                if (old.isEmpty()) continue
                val e = sp.edit()
                // The key of a sound holds nothing that JSON would write in another way.
                for ((k, v) in old) e.putString(k, (v as String).replace(DREAM, to))
                e.commit()
            }
        } catch (t: Throwable) {
            AlarmLog.add(ctx, "Dream cue sounds not copied: " + t.javaClass.simpleName)
        }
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
        // Nothing else may give way, so the one that was moved takes what the locked ones leave.
        if (free.isEmpty()) return if (fixed < 0) list else list.mapIndexed { i, e -> if (i == fixed) e.copy(share = maxOf(1, 100 - (list.sumOf { it.share } - e.share))) else e }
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

    /** [shares], and where the locks leave no way to 100 they are opened. */
    private fun whole(list: List<RandomSound.Entry>, fixed: Int): List<RandomSound.Entry> =
        shares(list, fixed).let { l -> if (l.sumOf { it.share } == 100) l else shares(list.map { it.copy(locked = false) }, fixed) }

    fun without(list: List<RandomSound.Entry>, key: String) = whole(list.filter { it.key != key }, -1)

    /** [key] ticked as well, with an even share; null when [most] are. */
    fun with(list: List<RandomSound.Entry>, key: String, most: Int = MOST): List<RandomSound.Entry>? = when {
        list.any { it.key == key } -> list
        list.size >= most -> null
        else -> whole(list + RandomSound.Entry(key, maxOf(1, 100 / (list.size + 1))), list.size)
    }
}

/**
 * Runs [act], which draws the list again, and scrolls so that [row] is where it was on the screen: what grows
 * above it moves up and away, not the button under his finger. Done before anything is drawn.
 */
private fun holdStill(row: View, act: () -> Unit) {
    val root = row.rootView
    val tag = row.tag
    fun all(v: View, out: MutableList<View>) {
        if (v.tag == tag) out.add(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), out)
    }
    // The same list can be open twice, so it is the same one of them.
    fun same() = mutableListOf<View>().also { all(root, it) }
    fun top(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }[1]
    val which = same().indexOf(row)
    val was = top(row)
    act()
    root.beforeDraw {
        val now = same().getOrNull(which) ?: return@beforeDraw
        var up = now.parent
        while (up != null && up !is ScrollView) up = up.parent
        (up as? ScrollView)?.scrollBy(0, top(now) - was)
    }
}

/** What is ticked, each with its share, its lock and an X; the shares always add up to 100. */
internal fun Ui.mixCard(title: String, ticked: List<RandomSound.Entry>, put: (List<RandomSound.Entry>) -> Unit) {
    fun name(key: String) = Sounds.label(act, Prefs(act), key)
    innerCard {
        note(title)
        for ((i, x) in ticked.withIndex()) {
            if (ticked.size == 1) { text(name(x.key) + ": 100%"); continue }
            var share = x.share
            // The name, its lock and its X on one line, the share below, as on the Sleep tab.
            val line = hrow(8)
            line.addView(label2(name(x.key), 15f), LinearLayout.LayoutParams(0, -2, 1f))
            val lock = plainButton(if (x.locked) "\uD83D\uDD12" else "\uD83D\uDD13", false)
            lock.contentDescription = (if (x.locked) "Unlock " else "Lock ") + name(x.key)
            tapped(lock, lock.text.toString()) { put(ticked.mapIndexed { n, e -> if (n == i) e.copy(locked = !e.locked) else e }) }
            lock.minWidth = dp(64)
            lock.minimumWidth = dp(64)
            line.addView(lock, LinearLayout.LayoutParams(dp(64), -2))
            // Not a trash can: the sound stays in the list, only its tick goes.
            val off = iconButton(R.drawable.ic_close, "Remove ${name(x.key)}") {}
            twiceTrash(off) { put(SoundShare.without(ticked, x.key)) }
            line.addView(off, LinearLayout.LayoutParams(dp(44), dp(44)).also { it.marginStart = dp(8) })
            if (x.locked) text("Share: $share% (locked)")
            else slider("Share", share, 1, 100, {
                put(SoundShare.shares(ticked.mapIndexed { n, e -> if (n == i) e.copy(share = share) else e }, i))
            }) { share = it }
        }
    }
}

/** The shared list, for a notification: a card with what is ticked and its share, and one drop-down with every sound under its title. */
fun Ui.noticeList(picked: String, open: MutableSet<String>, ringOf: (String) -> Ring, redraw: () -> Unit, onPick: (String) -> Unit) {
    val app = act as MainActivity
    val prefs = app.prefs
    val selected = SoundShare.own(prefs, picked)
    val there = Sounds.noticeImports(app)
    fun exists(key: String) = Sounds.notices.any { it.key == key } || key in there
    val ticked: List<RandomSound.Entry> = when {
        RandomSound.on(selected) -> RandomSound.entries(selected).filter { exists(it.key) }
        else -> listOf(RandomSound.Entry(Sounds.notice(app, selected), 100))
    }.ifEmpty { listOf(RandomSound.Entry(Sounds.notices[0].key, 100)) }
    fun put(list: List<RandomSound.Entry>) = onPick(if (list.size == 1) list[0].key else RandomSound.shared(list))
    fun name(key: String) = Sounds.label(app, prefs, key)
    fun most() = android.widget.Toast.makeText(app, "${SoundShare.MOST} sounds at once is the most", android.widget.Toast.LENGTH_SHORT).show()

    mixCard("Ticked (${ticked.size} of ${SoundShare.MOST})", ticked) { put(it) }

    fun tick(key: String) {
        if (ticked.any { it.key == key }) {
            if (ticked.size > 1) put(SoundShare.without(ticked, key))
        } else put(SoundShare.with(ticked, key) ?: return most())
    }

    fun edit(key: String) {
        val usual = Sounds.notices.firstOrNull { it.key == key }?.label ?: Sounds.plain(key.substringAfter('~'))
        // Everything counts at once, so there is nothing to save or cancel.
        sheet("Sound settings") { d, again ->
            field(name(key), "Name").addTextChangedListener(afterText {
                prefs.nameSound(key, it.trim().let { n -> if (n == usual) "" else n })
                SoundShare.changed(prefs)
            })
            val hint = label2("Tap to change", 12f, Theme.dim)
            hint.gravity = Gravity.CENTER
            box.addView(hint, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })
            val at = SoundShare.TITLES.indexOfFirst { it.first == SoundShare.title(prefs, key) }
            val title = plainButton(SoundShare.TITLES[at].second, false)
            title.setOnClickListener {
                askWords("Move to", SoundShare.TITLES.map { it.second }, at) {
                    SoundShare.setTitle(prefs, key, SoundShare.TITLES[it].first)
                    SoundShare.changed(prefs)
                    again()
                }
            }
            box.addView(title, LinearLayout.LayoutParams(-1, dp(50)).also { it.topMargin = dp(2) })
            if (Sounds.fileFor(app, key) != null) pictureRow(
                Choice(R.drawable.ic_trash, "", "Delete ${name(key)}") {
                    RingTest.stop()
                    SoundShare.remove(app, key)
                    SoundShare.changed(prefs)
                    if (ticked.any { it.key == key }) put(SoundShare.without(ticked, key).ifEmpty { listOf(RandomSound.Entry(Sounds.notices[0].key, 100)) })
                    d.dismiss()
                },
                Choice(0, "Cut") {
                    d.dismiss()
                    cutNotice(app, key, ringOf, redraw)
                }, high = 56
            )
        }.setOnDismissListener { redraw() }
    }

    fun Ui.fill(key: String, r: LinearLayout) {
        val playing = RingTest.what == RingTest.SOUND && RingTest.key == key
        val stars = prefs.favoriteSounds
        r.tag = "nts:$key"
        soundCells(r, listOf(name(key), SoundShare.length(app, key)).filter { it.isNotEmpty() }.joinToString(" \u00B7 "), ticked.any { it.key == key }, key in stars, {
            prefs.favoriteSounds = if (key in stars) stars - key else stars + key
            SoundShare.changed(prefs)
            redraw()
        }, { holdStill(r) { tick(key) } }, { edit(key) }, playing) {
            if (playing) RingTest.stop() else playRow(ringOf(key), true, false, redraw)
        }
    }

    // The title of notifications stands first.
    val (starred, others) = Sounds.ordered(app, true).partition { it in prefs.favoriteSounds }
    expander("nts_all", "Sounds", "${ticked.size}", open, redraw, plain = true) {
        for ((t, words) in SoundShare.TITLES) {
            val mine = (starred + others).filter { SoundShare.title(prefs, it) == t }
            text("$words (${mine.count { k -> ticked.any { it.key == k } }} of ${mine.size})", Theme.text, 16f, true).setPadding(0, dp(14), 0, dp(2))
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
            val more = SoundShare.with(ticked, key)
            if (more == null) most()
            if (more == null) redraw() else put(more)
        }, redraw, true)
    }
}

/** Cuts one of his own notification sounds. The whole recording is kept, so the cut can be changed again. */
private fun Ui.cutNotice(app: MainActivity, key: String, ringOf: (String) -> Ring, redraw: () -> Unit) {
    val file = Sounds.fileFor(app, key) ?: return
    val original = Clips.original(app, key.substringAfter(':'))
    val whole = Clips.read(original) ?: Clips.decode(file.absolutePath) ?: return
    RingTest.stop()
    var from = 0
    var to = minOf(whole.ms, Sounds.NOTICE_MS.toInt())
    sheet("Cut the sound") { d, _ ->
        val long = label2("", 15f, Theme.accent)
        long.gravity = Gravity.CENTER
        fun words() { long.text = String.format(java.util.Locale.US, "%.1f s long", (to - from) / 1000f) }
        words()
        box.addView(long, LinearLayout.LayoutParams(-1, -2))
        box.addView(TrimView(act, Clips.peaks(whole, 90), whole.ms, from, to, Theme.fit(Theme.accent, back), Theme.fit(Theme.dim, back), Theme.bg) { a, z ->
            RingTest.stop()
            from = a
            to = z
            words()
        }, LinearLayout.LayoutParams(-1, dp(136)).also { it.topMargin = dp(6) })
        testRow("Test", { ringOf(Sounds.DRAFT) }, { RingTest.what == RingTest.SOUND && RingTest.key == Sounds.DRAFT }) { bt ->
            Clips.write(Clips.draft(app), Clips.cut(whole, Clip(from, to)))
            RingTest.start(act, ringOf(Sounds.DRAFT), RingTest.SOUND, true, bt) {}
        }
        pictureRow(
            Choice(0, "Confirm", main = true) {
                RingTest.stop()
                if (!original.exists()) Clips.write(original, whole)
                Clips.write(file, Clips.cut(whole, Clip(from, to)))
                SoundShare.changed(app.prefs)
                d.dismiss()
                redraw()
            }, high = 56
        )
    }
}

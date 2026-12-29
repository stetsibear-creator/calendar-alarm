package com.fatherman.calendaralarm

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.fatherman.lucidalarms.Backup as LucidBackup
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Everything in the app as one file, and back. A file is first read whole into [NEW]. Then what is there goes to [TMP] and the new
 * takes its place; while [BUSY] exists that is not finished, and [recover] puts everything back. What was replaced stays in [OLD].
 */
object Backup {
    private const val NEW = "backup_new"
    private const val TMP = "backup_tmp"
    private const val OLD = "backup_old"
    private const val BUSY = "backup_busy"
    private const val TEXT_MOST = 20_000_000L
    private const val ENTRIES_MOST = 5_000
    /** Storage that stays free whatever a file holds. */
    private const val SPARE = 100_000_000L
    private val parts = BackupData.folders + BackupData.OLD_SOUND
    private const val LUCID_TMP = "lucid_backup.tmp"

    /** Something to tell him; everything else that goes wrong only says that the file can't be read. */
    class Refused(words: String) : Exception(words)

    /** What a file holds. */
    class Held(val date: Long, val alarms: Int, val sounds: Int)

    private fun root(ctx: Context) = Storage.ctx(ctx).filesDir
    private fun prefs(ctx: Context, file: String) = Storage.ctx(ctx).getSharedPreferences(file, Context.MODE_PRIVATE)

    fun canUndo(ctx: Context) = File(root(ctx), "$OLD/${BackupData.MANIFEST}").exists()

    // ---------- saving ----------

    /** The settings files as text. [whole] is for the copy on the phone: snoozed alarms and web addresses are in it too. */
    private fun texts(ctx: Context, whole: Boolean): Map<String, String> = BackupData.files.associateWith { file ->
        var values: Map<String, Any?> = prefs(ctx, file).all.filterKeys { it !in BackupData.here(file) }
        if (!whole) values = when (file) {
            BackupData.ALARMS -> AlarmStore(ctx).let { s -> values + ("list" to s.text(BackupData.settled(s.load()))) }
            "alexa" -> values + ("music" to BackupData.withoutAddresses(values["music"] as? String ?: ""))
            "stopwatch" -> BackupData.stopped(values, System.currentTimeMillis())
            else -> values
        }
        BackupData.write(values)
    }

    private fun manifest(ctx: Context, entries: Int): String {
        @Suppress("DEPRECATION")
        val version = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionCode
        return JSONObject().put("format", BackupData.FORMAT).put("version", version).put("date", System.currentTimeMillis()).put("entries", entries).toString()
    }

    /** The number of alarms in it. */
    internal fun write(ctx: Context, out: OutputStream, lucid: File? = null) {
        val texts = AlarmEngine.alone { texts(ctx, false) }
        val dir = root(ctx)
        val sounds = BackupData.folders.flatMap { folder ->
            File(dir, folder).listFiles().orEmpty().filter { it.isFile && it.length() > 0 && !it.name.endsWith(".part") }.map { "$folder/${it.name}" to it }
        } + listOf(BackupData.OLD_SOUND to File(dir, BackupData.OLD_SOUND)).filter { it.second.length() > 0 }
        val files = sounds.filter { BackupData.known(it.first) } + listOfNotNull(lucid?.let { BackupData.LUCID to it })
        ZipOutputStream(BufferedOutputStream(out)).use { z ->
            // Sounds hardly get any smaller.
            z.setLevel(Deflater.BEST_SPEED)
            fun text(name: String, s: String) {
                z.putNextEntry(ZipEntry(name))
                z.write(s.toByteArray())
                z.closeEntry()
            }
            // First, so a file of a newer app is known as one before anything else of it is read.
            text(BackupData.MANIFEST, manifest(ctx, 1 + texts.size + files.size))
            for ((file, s) in texts) text(BackupData.textOf(file), s)
            for ((name, f) in files) {
                z.putNextEntry(ZipEntry(name))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
    }

    // ---------- reading ----------

    /** Reads and checks all of a file. Nothing in the app is changed. */
    internal fun read(ctx: Context, input: InputStream): Held {
        val dir = File(root(ctx), NEW)
        dir.deleteRecursively()
        try {
            val seen = HashSet<String>()
            var left = root(ctx).usableSpace - SPARE
            ZipInputStream(BufferedInputStream(input)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory) continue
                    if (!BackupData.known(e.name) || !seen.add(e.name) || seen.size > ENTRIES_MOST) throw Refused("That is not a Clock backup")
                    val f = File(dir, e.name)
                    f.parentFile?.mkdirs()
                    left -= copy(z, f, if (BackupData.isText(e.name)) minOf(left, TEXT_MOST) else left)
                    if (e.name == BackupData.MANIFEST && JSONObject(f.readText()).getInt("format") > BackupData.FORMAT)
                        throw Refused("That file is from a newer Clock. Update this one first")
                }
            }
            if (BackupData.MANIFEST !in seen || BackupData.files.any { BackupData.textOf(it) !in seen }) throw Refused("That is not a Clock backup")
            val manifest = JSONObject(File(dir, BackupData.MANIFEST).readText())
            if (manifest.getInt("format") < 1 || manifest.getInt("entries") != seen.size) throw Refused("Part of that file is missing")
            val list = BackupData.files.associateWith { stored(dir, it) }.getValue(BackupData.ALARMS)["list"] as? String ?: "[]"
            val alarms = AlarmStore(ctx).parse(list)
            // One alarm that can't be read is passed over when the app starts, but here he has to know.
            if (alarms.size != JSONArray(list).length()) throw Refused("That file can't be read")
            return Held(
                manifest.getLong("date"), alarms.count { it.source != Alarm.SOURCE_CALENDAR },
                seen.count { it.startsWith("sounds/") || it.startsWith("notice_sounds/") || it == BackupData.OLD_SOUND }
            )
        } catch (t: Throwable) {
            dir.deleteRecursively()
            throw t
        }
    }

    private fun copy(from: InputStream, to: File, most: Long): Long {
        var n = 0L
        val part = ByteArray(64 * 1024)
        to.outputStream().use { out ->
            while (true) {
                val got = from.read(part)
                if (got < 0) return n
                n += got
                if (n > most) throw Refused("Not enough free storage for that file")
                out.write(part, 0, got)
            }
        }
    }

    private fun stored(dir: File, file: String) = BackupData.read(File(dir, BackupData.textOf(file)).readText())

    // ---------- the swap ----------

    /** Puts the file that was read last in the place of what is there now. */
    internal fun restore(ctx: Context) {
        swap(ctx, NEW)
        val old = File(root(ctx), OLD)
        old.deleteRecursively()
        // It is done by now: without a copy there is only no Undo.
        File(root(ctx), TMP).renameTo(old)
        File(root(ctx), NEW).deleteRecursively()
    }

    internal fun undo(ctx: Context) {
        swap(ctx, OLD)
        File(root(ctx), OLD).deleteRecursively()
        File(root(ctx), TMP).deleteRecursively()
    }

    private fun swap(ctx: Context, from: String) = AlarmEngine.alone<Unit> {
        if (AlarmService.running || AlarmEngine.ringing(ctx).isNotEmpty()) throw Refused("An alarm is ringing. Turn it off first")
        val dir = root(ctx)
        val stage = File(dir, from)
        val new = BackupData.files.associateWith { stored(stage, it) }.toMutableMap()
        val store = AlarmStore(ctx)
        val alarms = new.getValue(BackupData.ALARMS)
        val here = TimeZone.getDefault()
        val zone = (alarms["zone"] as? String)?.takeIf { it.isNotEmpty() }?.let { TimeZone.getTimeZone(it) } ?: here
        val list = BackupData.restored(store.parse(alarms["list"] as? String ?: "[]"), store.load(), System.currentTimeMillis(), zone, here)
        new[BackupData.ALARMS] = alarms + ("list" to store.text(list)) + ("zone" to here.id)
        val music = new.getValue("alexa")
        val mine = Alexa.all(ctx).filter { it.url.isNotEmpty() }
        if (mine.isNotEmpty()) new["alexa"] = music + ("music" to BackupData.withAddresses(music["music"] as? String ?: "", prefs(ctx, "alexa").getString("music", "") ?: ""))

        val tmp = File(dir, TMP)
        tmp.deleteRecursively()
        for ((file, s) in texts(ctx, true)) put(File(tmp, BackupData.textOf(file)), s)
        put(File(tmp, BackupData.MANIFEST), manifest(ctx, 0))
        val had = parts.filter { File(dir, it).exists() }
        // Under another name first: half a list would be worse than none.
        val mark = File(dir, "$BUSY.part")
        put(mark, (listOf(from) + had).joinToString("\n"))
        move(mark, File(dir, BUSY))
        try {
            for (p in parts) {
                if (p in had) move(File(dir, p), File(tmp, p))
                if (File(stage, p).exists()) move(File(stage, p), File(dir, p))
            }
            for ((file, values) in new) apply(ctx, file, values)
            if (!File(dir, BUSY).delete()) throw IOException("Not finished")
        } catch (t: Throwable) {
            recover(ctx)
            throw t
        }
    }

    /** Undoes a swap that did not come to its end, also one that was cut off with the app. Safe to do twice. */
    fun recover(ctx: Context) {
        val dir = root(ctx)
        val busy = File(dir, BUSY)
        if (!busy.exists()) return
        try {
            val lines = busy.readText().split('\n')
            val stage = File(dir, lines[0])
            val tmp = File(dir, TMP)
            for (p in parts) {
                val live = File(dir, p)
                val saved = File(tmp, p)
                // Still, or again, the one from before.
                if (p in lines.drop(1) && !saved.exists()) continue
                val back = File(stage, p)
                if (live.exists() && !back.exists()) live.renameTo(back)
                live.deleteRecursively()
                if (saved.exists()) move(saved, live)
            }
            for (file in BackupData.files) apply(ctx, file, stored(tmp, file))
            busy.delete()
            AlarmLog.add(ctx, "BACKUP: not restored, everything is as before")
        } catch (t: Throwable) {
            AlarmLog.add(ctx, "BACKUP: could not go back: " + t.javaClass.simpleName)
        }
    }

    /** All of one settings file in one write. What belongs to this phone or this moment stays. */
    private fun apply(ctx: Context, file: String, values: Map<String, Any>) {
        val sp = prefs(ctx, file)
        val stays = BackupData.here(file)
        val all = values.filterKeys { it !in stays } + sp.all.filterKeys { it in stays }
        val e = sp.edit().clear()
        for ((k, v) in all) when (v) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Long -> e.putLong(k, v)
            is Float -> e.putFloat(k, v)
            is String -> e.putString(k, v)
            is Set<*> -> e.putStringSet(k, v.mapTo(HashSet<String>()) { it.toString() })
        }
        if (!e.commit()) throw IOException("Not saved")
    }

    private fun move(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("Not moved: " + to.name)
    }

    private fun put(f: File, s: String) {
        f.parentFile?.mkdirs()
        FileOutputStream(f).use {
            it.write(s.toByteArray())
            it.fd.sync()
        }
    }

    // ---------- on the screen ----------

    @Volatile
    private var busy = false

    fun fileName(now: Long) = "Clock backup " + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now)) + ".zip"

    /** Runs [job] away from the screen, then what it gives back on it. One at a time. */
    private fun work(app: MainActivity, failed: String, job: () -> (() -> Unit)) {
        if (busy) return
        busy = true
        Thread {
            val then = try {
                job()
            } catch (t: Throwable) {
                if (t !is Refused) AlarmLog.add(app, "BACKUP: $failed: " + t.javaClass.simpleName)
                val say: () -> Unit = { app.toast((t as? Refused)?.message ?: failed) }
                say
            } finally {
                busy = false
            }
            app.runOnUiThread { if (!app.isDestroyed) then() }
        }.start()
    }

    /** [gathered]: the Lucid tab has put its data together. */
    fun save(app: MainActivity, to: Uri, gathered: Boolean) {
        app.toast("Saving...")
        work(app, "Not saved") {
            if (!gathered) throw Refused("Not saved: the Sleep tab did not answer")
            val lucid = File(root(app), LUCID_TMP)
            try {
                LucidBackup.pack(app, lucid)
                write(app, app.contentResolver.openOutputStream(to, "wt") ?: throw IOException("No file"), lucid)
            } finally {
                lucid.delete()
                LucidBackup.outDir(app).deleteRecursively()
            }
            AlarmLog.add(app, "BACKUP: saved to a file")
            return@work { app.toast(if (app.prefs.goveeKey.isEmpty()) "Saved" else "Saved, without the Govee key") }
        }
    }

    /** Reads the file, then asks. */
    fun open(app: MainActivity, from: Uri) {
        app.toast("Reading...")
        work(app, "That file can't be read") {
            val held = read(app, app.contentResolver.openInputStream(from) ?: throw IOException("No file"))
            return@work { ask(app, held) }
        }
    }

    internal fun ask(app: MainActivity, held: Held) {
        fun many(n: Int, what: String) = "$n $what" + if (n == 1) "" else "s"
        var chosen = false
        Ui(app, android.widget.LinearLayout(app)).sheet("Restore the backup from " + ClockFormat("MMM d, yyyy, h:mm a").format(Date(held.date)) + "?") { d, _ ->
            text("It holds " + many(held.alarms, "alarm") + " and " + many(held.sounds, "imported sound"), Theme.text, 16f)
            text("Everything now in Clock is replaced" + if (File(root(app), "$NEW/${BackupData.LUCID}").exists()) ", the Sleep tab too" else "", Theme.bad, 16f, true)
            pictureRow(Choice(0, "Cancel") { d.dismiss() }, Choice(0, "Restore", main = true) {
                chosen = true
                d.dismiss()
                val log = "RESTORED the backup from " + SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(held.date))
                val lucid = File(root(app), "$NEW/${BackupData.LUCID}")
                if (!lucid.exists()) change(app, log, "Restored") { restore(app) }
                else if (LucidBackup.busy()) app.toast("End the sleep session in the Sleep tab first")
                // What the tab holds now is kept first, for Undo.
                else app.withLucid { ok -> change(app, log, "Restored") {
                    if (!ok) throw Refused("Nothing was changed: the Sleep tab did not answer")
                    LucidBackup.keepUndo(app)
                    LucidBackup.prepare(app, lucid, "restore")
                    try {
                        restore(app)
                    } catch (t: Throwable) {
                        LucidBackup.marker(app).delete()
                        throw t
                    }
                } }
            }, high = 56)
        }.setOnDismissListener { if (!chosen && !busy) File(root(app), NEW).deleteRecursively() }
    }

    fun undoRestore(app: MainActivity) {
        val lucid = LucidBackup.undo(app)
        if (lucid.exists() && LucidBackup.busy()) return app.toast("End the sleep session in the Sleep tab first")
        change(app, "UNDONE: restoring the backup", "Everything is as before") {
            if (lucid.exists()) LucidBackup.prepare(app, lucid, "undo")
            try {
                undo(app)
            } catch (t: Throwable) {
                LucidBackup.marker(app).delete()
                throw t
            }
        }
    }

    private fun change(app: MainActivity, log: String, done: String, swap: () -> Unit) {
        Testing.stop(app)
        work(app, "Not restored, nothing was changed") {
            swap()
            SoundShare.settle(app)
            AlarmLog.add(app, "BACKUP: $log")
            // Android still has the alarms from before; this takes them away and sets the new ones.
            AlarmEngine.syncSafely(app)
            return@work {
                Draft.clear()
                Toast.makeText(app.applicationContext, done, Toast.LENGTH_LONG).show()
                app.resize()
            }
        }
    }
}

/** The phone's own screen for choosing where the file goes or which one to read. */
fun backupIntent(save: Boolean): Intent = Intent(if (save) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT).also {
    it.addCategory(Intent.CATEGORY_OPENABLE)
    // Some storage apps don't know a zip as one.
    it.type = if (save) "application/zip" else "*/*"
    if (save) it.putExtra(Intent.EXTRA_TITLE, Backup.fileName(System.currentTimeMillis()))
}

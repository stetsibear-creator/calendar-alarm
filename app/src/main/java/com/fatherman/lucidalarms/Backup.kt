package com.fatherman.lucidalarms

import android.content.Context
import android.util.Base64
import android.webkit.JavascriptInterface
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

// Where a backup is put together and unpacked. Not part of Android's own cloud backup.
object Backup {

    private fun root(c: Context) = File(c.noBackupFilesDir, "backup").apply { mkdirs() }
    fun outDir(c: Context) = File(root(c), "out")
    fun inDir(c: Context) = File(root(c), "in")
    fun undo(c: Context) = File(root(c), "undo.zip")
    fun marker(c: Context) = File(root(c), "apply")

    fun busy() = NightService.running || AlarmService.ringing || SleepRecService.running

    // ---- the part this tab has in Clock's own backup ----

    /** What the page gathered last (LucidTab.collect), as one file. */
    fun pack(c: Context, to: File) = FileOutputStream(to).use { write(c, it) }

    /** Unpacks [from] and leaves it ready; the restore page does the rest when the app opens again. */
    fun prepare(c: Context, from: File, kind: String) {
        marker(c).delete()
        from.inputStream().use { BackupFile.read(it, inDir(c)) }
        marker(c).writeText(kind)
    }

    // a restore was started and has not finished: it must be finished before the app is used
    fun pending(c: Context) = marker(c).exists() && File(inDir(c), "page.json").exists()

    fun write(c: Context, out: java.io.OutputStream) =
        BackupFile.write(out, outDir(c), SleepRecService.dir(c), System.currentTimeMillis(), @Suppress("DEPRECATION") c.packageManager.getPackageInfo(c.packageName, 0).versionCode)

    fun keepUndo(c: Context) {
        val tmp = File(root(c), "undo.tmp")
        FileOutputStream(tmp).use { write(c, it) }
        check(tmp.renameTo(undo(c)))
    }

    // the clip folder becomes what the backup holds; safe to run again if it was cut short
    fun putClips(c: Context) {
        val target = SleepRecService.dir(c)
        val fresh = File(target.parentFile, "clips.new")
        fresh.deleteRecursively()
        check(fresh.mkdirs())
        // (copies get today's date, so the 10-day clean-up does not remove restored clips at once)
        File(inDir(c), "clips").listFiles()?.forEach { it.copyTo(File(fresh, it.name), true) }
        check(target.deleteRecursively())
        check(fresh.renameTo(target))
    }

}

// The page calls these as window.LucidBackup.*
class BackupBridge(private val tab: LucidTab) {
    private val act = tab.act
    @JavascriptInterface
    fun state(): String = JSONObject().put("pending", if (Backup.pending(act)) Backup.marker(act).readText() else "").toString()

    @JavascriptInterface
    fun begin() { Backup.outDir(act).deleteRecursively(); File(Backup.outDir(act), "blobs").mkdirs() }

    @JavascriptInterface
    fun blob(n: Int, b64: String): Boolean = try {
        FileOutputStream(File(Backup.outDir(act), "blobs/$n"), true).use { it.write(Base64.decode(b64, Base64.DEFAULT)) }
        true
    } catch (e: Exception) { false }

    @JavascriptInterface
    fun page(json: String): Boolean = try { File(Backup.outDir(act), "page.json").writeText(json); true } catch (e: Exception) { false }

    @JavascriptInterface
    fun collected(ok: Boolean) = tab.collected(ok)

    @JavascriptInterface
    fun text(): String = File(Backup.inDir(act), "page.json").readText()

    @JavascriptInterface
    fun size(n: Int): Double = File(Backup.inDir(act), "blobs/$n").length().toDouble()

    @JavascriptInterface
    fun read(n: Int, at: Double, len: Int): String {
        RandomAccessFile(File(Backup.inDir(act), "blobs/$n"), "r").use { f ->
            f.seek(at.toLong())
            val b = ByteArray(minOf(len.toLong(), f.length() - at.toLong()).toInt())
            f.readFully(b)
            return Base64.encodeToString(b, Base64.NO_WRAP)
        }
    }

    @JavascriptInterface
    fun clips(): Boolean = try { Backup.putClips(act); true } catch (e: Exception) { false }

    // the restore failed part way: put back what was there before
    @JavascriptInterface
    fun rollback(): Boolean {
        if (!Backup.undo(act).exists()) return false
        return try { Backup.prepare(act, Backup.undo(act), "rollback"); true } catch (e: Exception) { false }
    }

    @JavascriptInterface
    fun finish() {
        val kind = try { Backup.marker(act).readText() } catch (e: Exception) { "" }
        Backup.marker(act).delete()
        // after an undo (or a roll back) the app is back to what the undo file holds
        if (kind != "restore") Backup.undo(act).delete()
        if (kind == "rollback") act.runOnUiThread { act.toast("The Sleep tab could not be restored. It is as before.") }
        // the reality checks planned here go; the page puts back those of the backup
        try { DayCue.replaced(act) } catch (e: Exception) { NightService.err(act, "dayBack", e) }
        Backup.inDir(act).deleteRecursively()
        Backup.outDir(act).deleteRecursively()
        tab.restoreDone()
    }
}

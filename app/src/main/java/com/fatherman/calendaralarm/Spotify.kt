package com.fatherman.calendaralarm

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** A playlist of his. [count] is how many songs it has, or 0 if Spotify does not say. */
data class Playlist(val uri: String, val name: String, val count: Int)

/** Something Spotify can play on. */
data class Speaker(val id: String, val name: String, val locked: Boolean)

/** Talks to Spotify with his own account. Everything that goes online must be called off the main thread. */
object Spotify {
    /** Where Spotify sends the phone back to after signing in. The same text stands in his Spotify app settings. */
    const val BACK = "clock-alarm-login://callback"
    private const val API = "https://api.spotify.com/v1"
    private const val DAY = 24 * AlarmLogic.HOUR
    /** Spotify ends every sign-in after 6 months; he is reminded a little earlier. */
    private const val REMIND_AFTER = 170 * DAY

    /** The sign-in is over or missing. */
    class SignIn : IllegalStateException("Sign in to Spotify again")
    /** Spotify answered, but not with what was asked. */
    class Refused(val code: Int, why: String) : IllegalStateException(why)

    /** A problem in his words. */
    fun why(t: Throwable): String = if (t is java.io.IOException) "No internet, or Spotify did not answer" else t.message ?: t.javaClass.simpleName

    private fun sp(ctx: Context) = Storage.ctx(ctx).getSharedPreferences("spotify", Context.MODE_PRIVATE)
    private fun get(ctx: Context, key: String) = sp(ctx).getString(key, "") ?: ""

    /** Android turns an empty (null) value into the word "null". */
    private fun words(o: JSONObject, key: String) = if (o.isNull(key)) "" else o.optString(key)

    fun clientId(ctx: Context) = get(ctx, "client")
    fun setClientId(ctx: Context, id: String) = sp(ctx).edit().putString("client", id).apply()
    fun signedIn(ctx: Context) = get(ctx, "refresh").isNotEmpty()

    fun signOut(ctx: Context) = sp(ctx).edit().remove("refresh").remove("access").remove("until").remove("signedAt").apply()

    /** Told when a sign-in ends, well or not, while the app is open. */
    @Volatile
    var onChange: ((String) -> Unit)? = null

    /** The Spotify pop-up of an alarm, drawn again after a sign-in. */
    var onSheet: (() -> Unit)? = null

    /** Which start of the music was the last one, so an old "stop after" cannot stop newer music. */
    fun turn(ctx: Context) = sp(ctx).getLong("turn", 0L)
    fun setTurn(ctx: Context, turn: Long) = sp(ctx).edit().putLong("turn", turn).commit()

    // ---------- signing in ----------

    private fun random(n: Int): String {
        val letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val r = SecureRandom()
        return (1..n).map { letters[r.nextInt(letters.length)] }.joinToString("")
    }

    /** Spotify's own sign-in page. The password is only ever typed there. */
    fun signInPage(ctx: Context): Intent {
        val verifier = random(64)
        val state = random(20)
        sp(ctx).edit().putString("verifier", verifier).putString("state", state).apply()
        val hash = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val page = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId(ctx))
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", BACK)
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", "user-read-playback-state user-modify-playback-state playlist-read-private playlist-read-collaborative")
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", Base64.encodeToString(hash, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
            .build()
        return Intent(Intent.ACTION_VIEW, page)
    }

    /** Finishes the sign-in with what Spotify sent back. */
    fun finish(ctx: Context, back: Uri) {
        val wanted = get(ctx, "state")
        if (wanted.isEmpty() || back.getQueryParameter("state") != wanted) throw IllegalStateException("That sign-in was not started here")
        sp(ctx).edit().remove("state").apply()
        val code = back.getQueryParameter("code") ?: throw IllegalStateException("Not signed in to Spotify")
        onKeys {
            keep(ctx, token(mapOf(
                "grant_type" to "authorization_code", "code" to code, "redirect_uri" to BACK,
                "client_id" to clientId(ctx), "code_verifier" to get(ctx, "verifier")
            )))
        }
        sp(ctx).edit().remove("verifier").putLong("signedAt", System.currentTimeMillis()).apply()
    }

    private fun token(form: Map<String, String>): JSONObject {
        val body = form.entries.joinToString("&") { it.key + "=" + URLEncoder.encode(it.value, "UTF-8") }
        val (code, text) = wire("POST", "https://accounts.spotify.com/api/token", body, "application/x-www-form-urlencoded", null)
        val o = try { JSONObject(text) } catch (_: Throwable) { JSONObject() }
        if (code == 400 && o.optString("error") == "invalid_grant") throw SignIn()
        if (code !in 200..299) throw Refused(code, "Spotify sign-in error $code " + o.optString("error_description", o.optString("error")))
        return o
    }

    private fun keep(ctx: Context, o: JSONObject) {
        val e = sp(ctx).edit().putString("access", o.getString("access_token"))
            .putLong("until", System.currentTimeMillis() + (o.optLong("expires_in", 3600) - 120) * 1000)
        // Each one may only be used once, so a new one replaces it.
        words(o, "refresh_token").takeIf { it.isNotEmpty() }?.let { e.putString("refresh", it) }
        // On disk before it is used: a lost one would mean signing in again.
        e.commit()
    }

    /**
     * Keys are only fetched on this one thread. Two fetches at once would use the same key twice, and breaking
     * one off (a newer alarm does that to the older one's music) would lose the new key; both end the sign-in.
     */
    private val keys = Executors.newSingleThreadExecutor { Thread(it, "spotify-keys").also { t -> t.isDaemon = true } }

    private fun <T> onKeys(work: () -> T): T = try {
        keys.submit(Callable { work() }).get()
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }

    /** [refused] is a key Spotify just turned down. */
    private fun access(ctx: Context, refused: String = ""): String =
        good(ctx, refused) ?: onKeys { good(ctx, refused) ?: refresh(ctx) }

    private fun good(ctx: Context, refused: String): String? = get(ctx, "access").takeIf {
        it.isNotEmpty() && it != refused && System.currentTimeMillis() < sp(ctx).getLong("until", 0L)
    }

    private fun refresh(ctx: Context): String {
        val sent = get(ctx, "refresh")
        if (sent.isEmpty()) throw SignIn()
        val o = try {
            token(mapOf("grant_type" to "refresh_token", "refresh_token" to sent, "client_id" to clientId(ctx)))
        } catch (e: SignIn) {
            if (get(ctx, "refresh") == sent) signOut(ctx)
            throw e
        }
        // He signed out while it was on its way.
        if (get(ctx, "refresh") != sent) throw SignIn()
        keep(ctx, o)
        return get(ctx, "access")
    }

    /** Days since he signed in decide whether it is time to ask for a new sign-in. */
    fun signInRunsOut(ctx: Context): Boolean {
        val at = sp(ctx).getLong("signedAt", 0L)
        return signedIn(ctx) && at > 0 && System.currentTimeMillis() - at > REMIND_AFTER
    }

    // ---------- asking ----------

    /** What goes online; tests put their own answers here. */
    @Volatile
    internal var wire: (String, String, String?, String, String?) -> Pair<Int, String> = { method, url, body, type, access -> send(method, url, body, type, access) }

    private fun send(method: String, url: String, body: String?, type: String, access: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 10_000
            c.requestMethod = method
            if (access != null) c.setRequestProperty("Authorization", "Bearer $access")
            if (body != null || method != "GET") {
                val bytes = (body ?: "").toByteArray()
                c.setRequestProperty("Content-Type", type)
                c.doOutput = true
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code == 429) Thread.sleep(((c.getHeaderField("Retry-After")?.toLongOrNull() ?: 2L) * 1000).coerceIn(1_000L, 20_000L))
            return code to text
        } finally {
            c.disconnect()
        }
    }

    private fun ask(ctx: Context, method: String, path: String, body: JSONObject? = null): JSONObject? {
        val url = if (path.startsWith("https://")) path else API + path
        // Only ever Spotify gets the key.
        if (!url.startsWith("$API/")) throw IllegalStateException("Unexpected address")
        var key = access(ctx)
        fun go() = wire(method, url, body?.toString(), "application/json", key)
        var (code, text) = go()
        if (code == 401) {
            key = access(ctx, key)
            go().let { code = it.first; text = it.second }
        }
        if (code == 429) go().let { code = it.first; text = it.second }
        if (code == 401) throw SignIn()
        val o = try { JSONObject(text) } catch (_: Throwable) { null }
        if (code !in 200..299) {
            val e = o?.optJSONObject("error")
            throw Refused(code, when {
                e?.optString("reason") == "PREMIUM_REQUIRED" -> "Spotify Premium is needed"
                code == 404 -> "The Echo did not answer"
                code >= 500 -> "Spotify did not answer ($code)"
                code == 403 -> "Spotify refused: " + (e?.optString("message") ?: text.take(120).ifBlank { "not allowed" })
                else -> "Spotify error $code " + (e?.optString("message") ?: "")
            })
        }
        return o
    }

    /** His playlists, as last loaded. */
    fun playlists(ctx: Context): List<Playlist> = try {
        val a = JSONArray(get(ctx, "lists").ifEmpty { "[]" })
        (0 until a.length()).map { a.getJSONObject(it).let { o -> Playlist(o.getString("uri"), o.getString("name"), o.optInt("count")) } }
    } catch (_: Throwable) {
        emptyList()
    }

    fun loadPlaylists(ctx: Context): List<Playlist> {
        val out = LinkedHashMap<String, Playlist>()
        var next = "/me/playlists?limit=50"
        for (page in 1..20) {
            val o = ask(ctx, "GET", next) ?: break
            val items = o.optJSONArray("items") ?: break
            for (i in 0 until items.length()) {
                val p = items.optJSONObject(i) ?: continue
                val uri = p.optString("uri")
                // Newer answers call the songs "items", older ones "tracks".
                val songs = p.optJSONObject("items") ?: p.optJSONObject("tracks")
                if (uri.isNotEmpty()) out[uri] = Playlist(uri, words(p, "name").ifBlank { "No name" }, songs?.optInt("total") ?: 0)
            }
            next = if (o.isNull("next")) "" else o.optString("next")
            if (next.isEmpty()) break
        }
        val a = JSONArray()
        for (p in out.values) a.put(JSONObject().put("uri", p.uri).put("name", p.name).put("count", p.count))
        sp(ctx).edit().putString("lists", a.toString()).apply()
        return out.values.toList()
    }

    fun speakers(ctx: Context): List<Speaker> {
        val a = ask(ctx, "GET", "/me/player/devices")?.optJSONArray("devices") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Speaker(words(it, "id"), words(it, "name"), it.optBoolean("is_restricted"))
        }
    }

    /** The speaker he picked, or null. */
    fun speaker(ctx: Context): Speaker? = get(ctx, "speakerId").takeIf { it.isNotEmpty() }?.let { Speaker(it, get(ctx, "speakerName"), false) }

    fun setSpeaker(ctx: Context, s: Speaker) = sp(ctx).edit().putString("speakerId", s.id).putString("speakerName", s.name).apply()

    /** The picked speaker as Spotify knows it now; its id can change, its name does not. Not listed: the last known one. */
    fun findSpeaker(ctx: Context): Speaker {
        val mine = speaker(ctx) ?: throw IllegalStateException("No speaker picked")
        val all = speakers(ctx).filter { it.id.isNotEmpty() }
        val now = all.firstOrNull { it.id == mine.id } ?: all.firstOrNull { it.name.equals(mine.name, true) } ?: return mine
        if (now.id != mine.id) setSpeaker(ctx, now)
        return now
    }

    // ---------- playing ----------

    /** What is playing now: on which speaker, from which playlist, how loud. */
    class Now(val speaker: String, val name: String, val from: String, val playing: Boolean, val volume: Int)

    fun now(ctx: Context): Now? {
        val o = ask(ctx, "GET", "/me/player") ?: return null
        val d = o.optJSONObject("device") ?: return null
        return Now(words(d, "id"), words(d, "name"), o.optJSONObject("context")?.let { words(it, "uri") } ?: "",
            o.optBoolean("is_playing"), if (d.isNull("volume_percent")) -1 else d.optInt("volume_percent", -1))
    }

    fun wake(ctx: Context, id: String) {
        ask(ctx, "PUT", "/me/player", JSONObject().put("device_ids", JSONArray().put(id)).put("play", false))
    }

    fun volume(ctx: Context, id: String, percent: Int) {
        ask(ctx, "PUT", "/me/player/volume?volume_percent=${percent.coerceIn(0, 100)}&device_id=" + Uri.encode(id))
    }

    fun shuffle(ctx: Context, id: String, on: Boolean) {
        ask(ctx, "PUT", "/me/player/shuffle?state=$on&device_id=" + Uri.encode(id))
    }

    /** [from] is the song to begin with, or -1 for the playlist's own start. */
    fun play(ctx: Context, id: String, playlist: String, from: Int) {
        val body = JSONObject().put("context_uri", playlist)
        if (from >= 0) body.put("offset", JSONObject().put("position", from))
        ask(ctx, "PUT", "/me/player/play?device_id=" + Uri.encode(id), body)
    }

    fun next(ctx: Context, id: String) {
        ask(ctx, "POST", "/me/player/next?device_id=" + Uri.encode(id))
    }

    fun pause(ctx: Context, id: String) {
        ask(ctx, "PUT", "/me/player/pause?device_id=" + Uri.encode(id))
    }
}

/** Where the phone lands after Spotify's sign-in page. It has nothing to show and goes straight on to the settings. */
class SpotifyLogin : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val back = intent?.data
        val app = applicationContext
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_TAB, MainActivity.SETTINGS).putExtra(MainActivity.EXTRA_PANEL, SettingsScreen.SPOTIFY)
        )
        finish()
        if (back == null) return
        Thread {
            val said = try {
                Spotify.finish(app, back)
                try {
                    Spotify.loadPlaylists(app)
                    "Signed in to Spotify"
                } catch (t: Throwable) {
                    "Signed in, but no playlists: " + Spotify.why(t)
                }
            } catch (t: Throwable) {
                AlarmLog.add(app, "Spotify sign-in: " + (t.message ?: t.javaClass.simpleName))
                Spotify.why(t)
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Spotify.onChange?.invoke(said)
                Spotify.onSheet?.invoke()
            }
        }.start()
    }
}

package com.zul3.dengar.lyrics

import com.zul3.dengar.data.Library
import com.zul3.dengar.data.Song
import com.zul3.dengar.download.Http
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

data class LyricLine(val timeMs: Long, val text: String)

sealed interface Lyrics {
    /** [lyricsDurationSec] is the length of the recording these lyrics were timed to. */
    data class Synced(val lines: List<LyricLine>, val lyricsDurationSec: Double = 0.0) : Lyrics
    data class Plain(val text: String) : Lyrics
    data object Instrumental : Lyrics
    data object NotFound : Lyrics
}

/**
 * Lyrics come from LRCLIB (lrclib.net), a free, open lyrics database with
 * time-synced lyrics. Results are saved on the phone, so each song is looked up once.
 */
object LyricsRepo {
    private const val API = "https://lrclib.net/api/search"
    private const val GET = "https://lrclib.net/api/get"
    /** Bumped when matching improves, so older saved lyrics are looked up again. */
    private const val CACHE_VERSION = 2
    private const val UA = "Dengar/1.0 (personal Android music player)"

    private fun cacheFile(song: Song) = File(Library.lyricsDir, "${song.id}.json")

    fun load(song: Song, refresh: Boolean = false): Lyrics {
        val cache = cacheFile(song)
        if (!refresh && cache.exists()) {
            runCatching {
                val o = JSONObject(cache.readText())
                if (o.optInt("v") == CACHE_VERSION) return fromJson(o)
            }
        }
        val (found, reachedServer) = search(song)
        val obj = (found ?: JSONObject().put("notFound", true)).put("v", CACHE_VERSION)
        // Only remember "not found" when the server actually answered (not when offline).
        if (found != null || reachedServer) runCatching { cache.writeText(obj.toString()) }
        return fromJson(obj)
    }

    private fun fromJson(o: JSONObject): Lyrics {
        if (o.optBoolean("notFound")) return Lyrics.NotFound
        if (o.optBoolean("instrumental")) return Lyrics.Instrumental
        val synced = o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        if (synced != null) {
            val lines = parseLrc(synced)
            if (lines.isNotEmpty()) return Lyrics.Synced(lines, o.optDouble("duration", 0.0))
        }
        val plain = o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        return if (plain != null) Lyrics.Plain(plain) else Lyrics.NotFound
    }

    fun parseLrc(lrc: String): List<LyricLine> {
        val stamp = Regex("\\[(\\d{1,3}):(\\d{1,2}(?:[.:]\\d{1,3})?)]")
        val out = ArrayList<LyricLine>()
        lrc.lineSequence().forEach { raw ->
            val stamps = stamp.findAll(raw).toList()
            if (stamps.isEmpty()) return@forEach
            val text = raw.substring(stamps.last().range.last + 1).trim()
            stamps.forEach { m ->
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].replace(':', '.').toDouble()
                out += LyricLine(min * 60_000 + (sec * 1000).toLong(), text)
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /** Turns "Artist - Song (Official Video) [HD]" into ("Artist", "Song"). */
    fun guess(song: Song): Pair<String, String> {
        var t = song.title
            .replace(Regex("\\s*[(\\[【][^)\\]】]*[)\\]】]"), " ")
            .replace(Regex("(?i)\\s+(ft\\.?|feat\\.?|featuring)\\s+.*$"), "")
            .substringBefore(" | ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val parts = t.split(Regex("\\s+[-–—]\\s+"), limit = 2)
        return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            parts[0].trim() to parts[1].trim().trim('"', '\'')
        } else {
            t = t.trim('"', '\'')
            song.artist to t
        }
    }

    /**
     * Finds lyrics timed to a recording of the same length as the downloaded song.
     * Music videos often have longer intros than the album track, so length decides:
     * first LRCLIB's exact lookup (within about 2 seconds), then every search result,
     * closest length first. Synced lyrics more than 15 seconds off are not used.
     */
    private fun search(song: Song): Pair<JSONObject?, Boolean> {
        val (artist, track) = guess(song)
        var reached = false
        if (song.durationSec > 0) {
            runCatching { exact(track, artist, song.durationSec) }
                .onSuccess { reached = true }
                .getOrNull()?.takeIf { hasSynced(it) }?.let { return it to true }
        }
        val all = ArrayList<JSONObject>()
        val tries = listOf(
            mapOf("track_name" to track, "artist_name" to artist),
            mapOf("q" to "$artist $track"),
            mapOf("q" to track),
        )
        for (params in tries) {
            val results = runCatching { query(params) }.getOrNull() ?: continue
            reached = true
            all += (0 until results.length()).map { results.getJSONObject(it) }
            best(all, song.durationSec, 3.0)?.let { return it to true }
        }
        return best(all, song.durationSec, 15.0) to reached
    }

    private fun hasSynced(o: JSONObject) = o.optString("syncedLyrics").let { it.isNotBlank() && it != "null" }
    private fun hasPlain(o: JSONObject) = o.optString("plainLyrics").let { it.isNotBlank() && it != "null" }

    private fun best(list: List<JSONObject>, durationSec: Long, maxDiff: Double): JSONObject? {
        fun diff(o: JSONObject) = if (durationSec <= 0) 0.0 else abs(o.optDouble("duration", 0.0) - durationSec)
        val fitting = list.filter { diff(it) <= maxDiff }.sortedBy { diff(it) }
        return fitting.firstOrNull { hasSynced(it) }
            ?: if (maxDiff > 3.0) list.filter { it.optBoolean("instrumental") || hasPlain(it) }.minByOrNull { diff(it) } else null
    }

    private fun exact(track: String, artist: String, durationSec: Long): JSONObject? {
        val url = GET.toHttpUrl().newBuilder()
            .addQueryParameter("track_name", track)
            .addQueryParameter("artist_name", artist)
            .addQueryParameter("duration", durationSec.toString())
            .build()
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        Http.client.newCall(req).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw java.io.IOException("Lyrics lookup failed (${r.code})")
            return JSONObject(r.body?.string() ?: "{}")
        }
    }

    private fun query(params: Map<String, String>): JSONArray {
        val url = API.toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("Lyrics search failed (${r.code})")
            return JSONArray(r.body?.string() ?: "[]")
        }
    }
}

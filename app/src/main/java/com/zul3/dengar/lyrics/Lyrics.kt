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
    data class Synced(val lines: List<LyricLine>) : Lyrics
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
    private const val UA = "Dengar/1.0 (personal Android music player)"

    private fun cacheFile(song: Song) = File(Library.lyricsDir, "${song.id}.json")

    fun load(song: Song, refresh: Boolean = false): Lyrics {
        val cache = cacheFile(song)
        if (!refresh && cache.exists()) {
            runCatching { return fromJson(JSONObject(cache.readText())) }
        }
        val (found, reachedServer) = search(song)
        val obj = found ?: JSONObject().put("notFound", true)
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
            if (lines.isNotEmpty()) return Lyrics.Synced(lines)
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

    private fun search(song: Song): Pair<JSONObject?, Boolean> {
        val (artist, track) = guess(song)
        val tries = listOf(
            mapOf("track_name" to track, "artist_name" to artist) to 15L,
            mapOf("q" to "$artist $track") to 10L,
            mapOf("q" to track) to 4L,
        )
        var reached = false
        for ((params, maxDiff) in tries) {
            val results = runCatching { query(params) }.getOrNull() ?: continue
            reached = true
            best(results, song.durationSec, maxDiff)?.let { return it to true }
        }
        return null to reached
    }

    private fun best(arr: JSONArray, durationSec: Long, maxDiff: Long): JSONObject? {
        val list = (0 until arr.length()).map { arr.getJSONObject(it) }
        val fitting = list.filter { durationSec <= 0 || abs(it.optDouble("duration", 0.0) - durationSec) <= maxDiff }
        return fitting.firstOrNull { it.optString("syncedLyrics").let { s -> s.isNotBlank() && s != "null" } }
            ?: fitting.firstOrNull { it.optBoolean("instrumental") || it.optString("plainLyrics").let { s -> s.isNotBlank() && s != "null" } }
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

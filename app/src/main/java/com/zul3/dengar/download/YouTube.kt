package com.zul3.dengar.download

import okhttp3.Request
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import java.io.File
import java.io.IOException
import kotlin.math.abs

object YouTube {
    private val listParam = Regex("[?&]list=([A-Za-z0-9_-]+)")

    data class PlaylistResult(val id: String, val name: String, val items: List<StreamInfoItem>)

    /** Pulls the first link out of shared text like "Check this out https://youtu.be/xyz". */
    fun extractUrl(text: String): String? =
        Regex("https?://\\S+").find(text)?.value?.trimEnd('.', ',', ')')

    /** A link counts as a playlist when it has list=..., except endless YouTube "Mix" lists. */
    fun isPlaylist(url: String): Boolean {
        val id = listParam.find(url)?.groupValues?.get(1) ?: return false
        return !id.startsWith("RD")
    }

    fun playlist(url: String): PlaylistResult {
        val listId = listParam.find(url)!!.groupValues[1]
        val norm = "https://www.youtube.com/playlist?list=$listId"
        val info = PlaylistInfo.getInfo(norm)
        val all = ArrayList<StreamInfoItem>(info.relatedItems)
        var page: Page? = info.nextPage
        while (Page.isValid(page) && all.size < 2000) {
            val more = PlaylistInfo.getMoreItems(ServiceList.YouTube, norm, page)
            all += more.items
            page = more.nextPage
        }
        return PlaylistResult("yt-$listId", info.name, all.filter { it.url.isNotBlank() }.distinctBy { it.url })
    }

    private fun kbps(s: AudioStream) = if (s.averageBitrate > 0) s.averageBitrate else s.bitrate / 1000

    /**
     * Picks the smallest audio stream that still sounds fine.
     * Opus is preferred: around 50 to 70 kbps it sounds close to a 128 kbps MP3,
     * at roughly half the size. Falls back to the smallest AAC (m4a).
     * With [highQuality], picks the best audio-only stream instead (usually Opus 128 to 160 kbps).
     */
    fun pickAudio(info: StreamInfo, highQuality: Boolean = false, preferAac: Boolean = false): AudioStream {
        val usable = info.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        if (usable.isEmpty()) throw IOException("No downloadable audio for this video")
        val original = usable.filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }
            .ifEmpty { usable }
        val opus = original.filter { it.format == MediaFormat.WEBMA_OPUS }
        val aac = original.filter { it.format == MediaFormat.M4A }
        // On a retry, the other format sometimes downloads when the first was refused.
        val pool = (if (preferAac) aac.ifEmpty { opus } else opus.ifEmpty { aac }).ifEmpty { original }
        return if (highQuality) pool.maxBy { kbps(it) } else pool.minBy { kbps(it) }
    }

    /**
     * Finds the same song on YouTube Music (usually the label's audio upload), for videos
     * YouTube won't share. Only accepts a song whose length is within 10 seconds.
     * Returns a watch link, or null.
     */
    fun findMusicCopy(title: String, artist: String, durationSec: Long): String? {
        val clean = title
            .replace(Regex("\\s*[(\\[][^)\\]]*(official|video|lyric|audio|hd|4k|mv)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ").trim()
        val query = if (artist.isNotBlank() && !clean.contains(artist, ignoreCase = true)) "$artist $clean" else clean
        val service = ServiceList.YouTube
        val handler = service.searchQHFactory.fromQuery(
            query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), "",
        )
        val items = SearchInfo.getInfo(service, handler).relatedItems.filterIsInstance<StreamInfoItem>()
        val best = items.take(5).filter { durationSec <= 0 || it.duration <= 0 || abs(it.duration - durationSec) <= 10 }
            .minByOrNull { if (durationSec > 0 && it.duration > 0) abs(it.duration - durationSec) else 0L }
            ?: return null
        val id = Regex("[?&]v=([A-Za-z0-9_-]{11})").find(best.url)?.groupValues?.get(1) ?: return best.url
        return "https://www.youtube.com/watch?v=$id"
    }

    fun extensionFor(s: AudioStream): String = when (s.format) {
        MediaFormat.M4A -> "m4a"
        MediaFormat.MP3 -> "mp3"
        else -> "webm"
    }

    /** Downloads in 1 MB ranges, which YouTube serves at full speed. */
    fun download(url: String, dest: File, onProgress: (done: Long, total: Long) -> Unit) {
        val tmp = File(dest.path + ".part")
        val chunk = 1L shl 20
        var pos = 0L
        var total = -1L
        tmp.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val req = Request.Builder().url(url)
                    .header("User-Agent", Http.USER_AGENT)
                    .header("Range", "bytes=$pos-${pos + chunk - 1}")
                    .build()
                var read = 0L
                Http.client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("Download failed (HTTP ${r.code})")
                    val body = r.body ?: throw IOException("Empty response")
                    if (r.code == 206) {
                        total = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: total
                    } else {
                        total = body.contentLength()
                    }
                    body.byteStream().use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            pos += n
                            read += n
                            onProgress(pos, total)
                        }
                    }
                    if (r.code == 200) total = pos
                }
                if (read == 0L || (total in 0..pos) || (total < 0 && read < chunk)) break
            }
        }
        if (pos == 0L) {
            tmp.delete()
            throw IOException("Downloaded nothing")
        }
        dest.delete()
        if (!tmp.renameTo(dest)) throw IOException("Could not save file")
    }

    fun downloadSmall(url: String, dest: File) {
        val req = Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()
        Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return
            r.body?.byteStream()?.use { input -> dest.outputStream().use { input.copyTo(it) } }
        }
    }
}

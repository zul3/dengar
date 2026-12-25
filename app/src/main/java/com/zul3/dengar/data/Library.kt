package com.zul3.dengar.data

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val durationSec: Long,
    val fileName: String,
    val thumbFile: String?,
    val sourceUrl: String,
    val sizeBytes: Long,
    val addedAt: Long,
    /** Karaoke (minus one) version, if made. */
    val instrumentalFile: String? = null,
    /** Downloaded with "High quality" ticked. The karaoke copy then uses a high bitrate too. */
    val highQuality: Boolean = false,
    /** Already made small on the phone (32 kbps Opus), or found not worth shrinking. */
    val small: Boolean = false,
    /** Its karaoke copy is small too. */
    val instSmall: Boolean = false,
    /** Saved with High quality ticked after small songs came in, so it is left at full size. */
    val keepFull: Boolean = false,
)

data class Playlist(
    val id: String,
    val name: String,
    val songIds: List<String>,
    val sourceUrl: String?,
    /** Kept in the user's chosen folder too, so it survives an uninstall. */
    val saved: Boolean = false,
    /** Its songs show in the Songs tab. */
    val inSongs: Boolean = true,
)

data class LibraryState(
    val songs: List<Song> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
) {
    val totalBytes: Long get() = songs.sumOf { it.sizeBytes }
    val karaokeCount: Int get() = songs.count { it.instrumentalFile != null }
    fun song(id: String) = songs.firstOrNull { it.id == id }

    fun isFavourite(id: String) = playlists.firstOrNull { it.id == Library.FAVOURITES_ID }?.songIds?.contains(id) == true

    /**
     * Songs for the Songs tab: songs in at least one playlist that is shown there, plus songs
     * in no playlist at all. A song in a hidden playlist still shows if another shown playlist has it.
     */
    fun songsTabSongs(): List<Song> {
        if (playlists.all { it.inSongs }) return songs
        val shown = playlists.filter { it.inSongs }.flatMap { it.songIds }.toSet()
        val inAny = playlists.flatMap { it.songIds }.toSet()
        return songs.filter { it.id in shown || it.id !in inAny }
    }
}

/** All music lives on the phone, in this app's own Music folder. */
object Library {
    /** Playlist that holds songs added from a single link, not from a playlist. */
    const val STANDALONE_ID = "standalone"
    const val FAVOURITES_ID = "favourites"
    const val FAVOURITES_NAME = "Favourites"
    const val SUGGESTIONS_ID = "suggestions"
    const val SUGGESTIONS_NAME = "Suggestions"
    const val STANDALONE_NAME = "Standalone"

    lateinit var musicDir: File; private set
    lateinit var thumbDir: File; private set
    lateinit var lyricsDir: File; private set
    private lateinit var dbFile: File

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state

    fun init(ctx: Context) {
        val base = ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: File(ctx.filesDir, "music")
        musicDir = File(base, "songs").apply { mkdirs() }
        thumbDir = File(base, "covers").apply { mkdirs() }
        lyricsDir = File(ctx.filesDir, "lyrics").apply { mkdirs() }
        dbFile = File(ctx.filesDir, "library.json")
        load()
        if (_state.value.songs.isNotEmpty()) ensureStandalone()
    }

    fun fileOf(song: Song) = File(musicDir, song.fileName)
    fun thumbOf(song: Song) = song.thumbFile?.let { File(thumbDir, it) }?.takeIf { it.exists() }
    fun song(id: String) = _state.value.song(id)
    fun instrumentalOf(song: Song) = song.instrumentalFile?.let { File(musicDir, it) }?.takeIf { it.exists() }

    /** Deletes a song's karaoke copy, keeping the song. */
    @Synchronized
    fun removeInstrumental(id: String) {
        val s = _state.value
        s.song(id)?.let { instrumentalOf(it)?.delete() }
        commit(s.copy(songs = s.songs.map { if (it.id == id) it.copy(instrumentalFile = null) else it }))
    }

    @Synchronized
    fun setInstrumental(id: String, fileName: String) {
        val s = _state.value
        commit(s.copy(songs = s.songs.map { if (it.id == id) it.copy(instrumentalFile = fileName, instSmall = false) else it }))
    }

    /** The song's file was replaced in place by a small copy (or wasn't worth shrinking). */
    @Synchronized
    fun markSmall(id: String) {
        val s = _state.value
        commit(s.copy(songs = s.songs.map {
            if (it.id == id) it.copy(small = true, highQuality = false, sizeBytes = fileOf(it).length()) else it
        }))
    }

    @Synchronized
    fun markInstSmall(id: String) {
        val s = _state.value
        commit(s.copy(songs = s.songs.map { if (it.id == id) it.copy(instSmall = true) else it }))
    }

    /**
     * Makes the Standalone playlist if it's missing. The first time, it also takes in the songs
     * that are in no playlist yet, since those were added from single links.
     */
    @Synchronized
    fun ensureStandalone() {
        val s = _state.value
        if (s.playlists.any { it.id == STANDALONE_ID }) return
        val inPlaylists = s.playlists.flatMap { it.songIds }.toSet()
        val loose = s.songs.sortedBy { it.addedAt }.map { it.id }.filterNot { it in inPlaylists }
        commit(s.copy(playlists = s.playlists + Playlist(STANDALONE_ID, STANDALONE_NAME, loose, null)))
    }

    /** Adds the song to the Favourites playlist, or takes it out. Makes the playlist the first time. */
    @Synchronized
    fun toggleFavourite(songId: String) {
        val s = _state.value
        val fav = s.playlists.firstOrNull { it.id == FAVOURITES_ID }
        val lists = when {
            fav == null -> listOf(Playlist(FAVOURITES_ID, FAVOURITES_NAME, listOf(songId), null)) + s.playlists
            songId in fav.songIds -> s.playlists.map { if (it.id == FAVOURITES_ID) it.copy(songIds = it.songIds - songId) else it }
            else -> s.playlists.map { if (it.id == FAVOURITES_ID) it.copy(songIds = it.songIds + songId) else it }
        }
        commit(s.copy(playlists = lists))
    }

    /** Shows or hides a playlist's songs in the Songs tab. */
    @Synchronized
    fun setInSongs(id: String, show: Boolean) {
        val s = _state.value
        commit(s.copy(playlists = s.playlists.map { if (it.id == id) it.copy(inSongs = show) else it }))
    }

    /** Marks a playlist to be kept in the save folder, or not. */
    @Synchronized
    fun setSaved(id: String, saved: Boolean) {
        val s = _state.value
        commit(s.copy(playlists = s.playlists.map { if (it.id == id) it.copy(saved = saved) else it }))
    }

    /** Adds songs and playlists read back from the save folder. Songs already here are kept. */
    @Synchronized
    fun restore(songs: List<Song>, playlists: List<Playlist>) {
        val s = _state.value
        val have = s.songs.map { it.id }.toSet()
        val allSongs = s.songs + songs.filterNot { it.id in have }
        val known = allSongs.map { it.id }.toSet()
        var lists = s.playlists
        for (p in playlists) {
            val ids = p.songIds.filter { it in known }
            val old = lists.firstOrNull { it.id == p.id }
            lists = if (old == null) lists + p.copy(songIds = ids, saved = true)
            else lists.map { if (it.id == p.id) it.copy(songIds = (it.songIds + ids).distinct(), saved = true) else it }
        }
        commit(LibraryState(allSongs, lists))
    }

    @Synchronized
    fun upsertPlaylist(id: String, name: String, sourceUrl: String?) {
        val s = _state.value
        val existing = s.playlists.firstOrNull { it.id == id }
        val updated = if (existing != null) {
            s.playlists.map { if (it.id == id) it.copy(name = name) else it }
        } else {
            s.playlists + Playlist(id, name, emptyList(), sourceUrl)
        }
        commit(s.copy(playlists = updated))
    }

    @Synchronized
    fun addSong(song: Song, playlistId: String?) {
        val s = _state.value
        val songs = s.songs.filterNot { it.id == song.id } + song
        commit(s.copy(songs = songs, playlists = withSong(s.playlists, playlistId, song.id)))
    }

    @Synchronized
    fun addToPlaylist(playlistId: String?, songId: String) {
        if (playlistId == null) return
        val s = _state.value
        commit(s.copy(playlists = withSong(s.playlists, playlistId, songId)))
    }

    private fun withSong(list: List<Playlist>, playlistId: String?, songId: String) =
        list.map {
            if (it.id == playlistId && songId !in it.songIds) it.copy(songIds = it.songIds + songId) else it
        }

    /** Deletes songs from the phone and from every playlist. */
    @Synchronized
    fun deleteSongs(ids: Set<String>) {
        val s = _state.value
        s.songs.filter { it.id in ids }.forEach { song ->
            fileOf(song).delete()
            thumbOf(song)?.delete()
            instrumentalOf(song)?.delete()
            File(lyricsDir, "${song.id}.json").delete()
        }
        commit(
            LibraryState(
                songs = s.songs.filterNot { it.id in ids },
                playlists = s.playlists.map { p -> p.copy(songIds = p.songIds.filterNot { it in ids }) },
            )
        )
    }

    @Synchronized
    fun removeFromPlaylist(playlistId: String, ids: Set<String>) {
        val s = _state.value
        commit(s.copy(playlists = s.playlists.map {
            if (it.id == playlistId) it.copy(songIds = it.songIds.filterNot { id -> id in ids }) else it
        }))
    }

    /** Deletes playlists. If [deleteSongs], their songs go too, unless another playlist still uses them. */
    @Synchronized
    fun deletePlaylists(ids: Set<String>, deleteSongs: Boolean) {
        val s = _state.value
        val remaining = s.playlists.filterNot { it.id in ids }
        Settings.forgetSavedPlaylists(s.playlists.filter { it.id in ids && it.saved }.map { it.id })
        commit(s.copy(playlists = remaining))
        if (deleteSongs) {
            val stillUsed = remaining.flatMap { it.songIds }.toSet()
            val toDelete = s.playlists.filter { it.id in ids }.flatMap { it.songIds }.filterNot { it in stillUsed }
            deleteSongs(toDelete.toSet())
        }
    }

    private fun commit(newState: LibraryState) {
        _state.value = newState
        save(newState)
    }

    private fun load() {
        if (!dbFile.exists()) return
        runCatching {
            val o = JSONObject(dbFile.readText())
            val songs = o.optJSONArray("songs").objects().map {
                Song(
                    id = it.getString("id"),
                    title = it.getString("title"),
                    artist = it.optString("artist"),
                    durationSec = it.optLong("durationSec"),
                    fileName = it.getString("fileName"),
                    thumbFile = it.optString("thumbFile").ifBlank { null },
                    sourceUrl = it.optString("sourceUrl"),
                    sizeBytes = it.optLong("sizeBytes"),
                    addedAt = it.optLong("addedAt"),
                    instrumentalFile = it.optString("instrumentalFile").ifBlank { null }
                        ?.takeIf { f -> File(musicDir, f).exists() },
                    highQuality = it.optBoolean("highQuality"),
                    small = it.optBoolean("small"),
                    instSmall = it.optBoolean("instSmall"),
                    keepFull = it.optBoolean("keepFull"),
                )
            }.filter { File(musicDir, it.fileName).exists() }
            val playlists = o.optJSONArray("playlists").objects().map { p ->
                Playlist(
                    id = p.getString("id"),
                    name = p.getString("name"),
                    songIds = p.optJSONArray("songIds")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                    sourceUrl = p.optString("sourceUrl").ifBlank { null },
                    saved = p.optBoolean("saved"),
                    inSongs = p.optBoolean("inSongs", true),
                )
            }
            _state.value = LibraryState(songs, playlists)
        }
    }

    private fun save(s: LibraryState) {
        val o = JSONObject()
        o.put("songs", JSONArray().apply {
            s.songs.forEach {
                put(JSONObject()
                    .put("id", it.id).put("title", it.title).put("artist", it.artist)
                    .put("durationSec", it.durationSec).put("fileName", it.fileName)
                    .put("thumbFile", it.thumbFile ?: "").put("sourceUrl", it.sourceUrl)
                    .put("sizeBytes", it.sizeBytes).put("addedAt", it.addedAt)
                    .put("instrumentalFile", it.instrumentalFile ?: "")
                    .put("highQuality", it.highQuality)
                    .put("small", it.small).put("instSmall", it.instSmall).put("keepFull", it.keepFull))
            }
        })
        o.put("playlists", JSONArray().apply {
            s.playlists.forEach {
                put(JSONObject().put("id", it.id).put("name", it.name)
                    .put("songIds", JSONArray(it.songIds)).put("sourceUrl", it.sourceUrl ?: "")
                    .put("saved", it.saved).put("inSongs", it.inSongs))
            }
        })
        val tmp = File(dbFile.path + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(dbFile)
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
}

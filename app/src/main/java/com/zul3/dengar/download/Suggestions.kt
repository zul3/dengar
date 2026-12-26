package com.zul3.dengar.download

import com.zul3.dengar.data.Library
import com.zul3.dengar.data.LibraryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Songs to try, from YouTube Music. The genres come from the names of your own playlists
 * (the bigger the playlist, the more it counts), and each genre gets its top songs and its
 * newest songs. Your most-kept artists add a section too. Songs already on the phone never show.
 */
object Suggestions {
    data class Section(val title: String, val items: List<YouTube.SearchHit>)

    data class State(
        val loading: Boolean = false,
        val sections: List<Section> = emptyList(),
        val genres: List<String> = emptyList(),
        val error: String? = null,
    ) {
        val items get() = sections.flatMap { it.items }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val skipNames = setOf(Library.STANDALONE_ID, Library.FAVOURITES_ID, Library.SUGGESTIONS_ID)

    private fun norm(s: String) = s.lowercase()
        .replace(Regex("[(\\[][^)\\]]*[)\\]]"), " ")
        .replace(Regex("\\b(official|music|video|lyrics?|audio|mv|hd|4k|feat\\.?|ft\\.?)\\b"), " ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    /**
     * A check for songs already on the phone: same video, or the same title by the same artist
     * (another upload of the same song). Built once per library, then cheap to call.
     */
    fun onPhoneMatcher(lib: LibraryState): (YouTube.SearchHit) -> Boolean {
        val ids = lib.songs.map { it.id }.toHashSet()
        val songs = lib.songs.map { norm(it.title) to norm(it.artist) }.filter { it.first.isNotBlank() }
        val titles = songs.map { it.first }.toHashSet()
        return { hit ->
            if (hit.id in ids) true else {
                val t = norm(hit.title)
                val a = norm(hit.artist)
                t.isNotBlank() && songs.any { (st, sa) ->
                    (st == t && (a.isBlank() || sa.isBlank() || sa == a)) ||
                        (sa.isNotBlank() && sa == a && (t.contains(st) || st.contains(t)))
                } || (t in titles && a.isBlank())
            }
        }
    }

    /** Playlist names used as genres, biggest first. Years and filler words are dropped. */
    private fun genresOf(lib: LibraryState): List<String> =
        lib.playlists.filter { it.id !in skipNames && it.songIds.isNotEmpty() }
            .sortedByDescending { it.songIds.size }
            .map { it.name.replace(Regex("\\b(19|20)\\d{2}\\b"), " ").replace(Regex("\\s+"), " ").trim() }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase() }
            .take(3)

    fun load(force: Boolean = false) {
        val now = _state.value
        if (now.loading || (!force && now.sections.isNotEmpty())) return
        _state.update { it.copy(loading = true, error = null) }
        scope.launch {
            try {
                val lib = Library.state.value
                val year = Calendar.getInstance().get(Calendar.YEAR)
                val genres = genresOf(lib)
                val fav = lib.playlists.firstOrNull { it.id == Library.FAVOURITES_ID }?.songIds.orEmpty().mapNotNull { lib.song(it) }
                val recent = lib.songs.sortedByDescending { it.addedAt }.take(60)
                val counts = HashMap<String, Int>()
                fav.forEach { s -> s.artist.trim().takeIf { it.isNotBlank() }?.let { counts[it] = (counts[it] ?: 0) + 2 } }
                recent.forEach { s -> s.artist.trim().takeIf { it.isNotBlank() }?.let { counts[it] = (counts[it] ?: 0) + 1 } }
                val artists = counts.entries.sortedByDescending { it.value }.map { it.key }.take(2)

                // Each query becomes one section on the tab.
                val queries = ArrayList<Pair<String, String>>()
                for (g in genres) {
                    queries += "Top $g" to "top $g songs"
                    queries += "Latest $g" to "new $g songs $year"
                }
                for (a in artists) queries += "More like $a" to a
                if (queries.isEmpty()) {
                    queries += "Top songs" to "top songs $year"
                    queries += "Latest songs" to "new songs $year"
                }

                val onPhone = onPhoneMatcher(lib)
                val seen = HashSet<String>()
                val sections = queries.mapNotNull { (title, q) ->
                    val hits = runCatching { YouTube.search(q, videos = false) }.getOrDefault(emptyList())
                        .filter { (it.durationSec <= 0 || it.durationSec in 60..600) && !onPhone(it) && seen.add(it.id) }
                        .take(8)
                    if (hits.isEmpty()) null else Section(title, hits)
                }
                _state.value = if (sections.isEmpty()) {
                    State(error = "Couldn't get suggestions from YouTube Music. Try Refresh.", genres = genres)
                } else {
                    State(sections = sections, genres = genres)
                }
            } catch (e: Exception) {
                _state.value = State(error = "Couldn't get suggestions. ${Downloads.friendly(e)}")
            }
        }
    }

    /** Finds a stream link to play the song online, without downloading it. Call off the main thread. */
    fun previewUrl(hit: YouTube.SearchHit): String {
        val info = org.schabi.newpipe.extractor.stream.StreamInfo.getInfo(hit.url)
        return YouTube.pickAudio(info, highQuality = false).content
    }

    /** Takes a song off the list once it is being downloaded. */
    fun remove(id: String) = _state.update { s ->
        s.copy(sections = s.sections.map { it.copy(items = it.items.filterNot { h -> h.id == id }) }.filter { it.items.isNotEmpty() })
    }
}

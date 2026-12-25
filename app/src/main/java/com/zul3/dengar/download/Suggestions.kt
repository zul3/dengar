package com.zul3.dengar.download

import com.zul3.dengar.data.Library
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Songs to try, from YouTube Music: songs by the artists you keep most (Favourites first,
 * then your newest songs), leaving out songs already on the phone.
 */
object Suggestions {
    data class State(
        val loading: Boolean = false,
        val items: List<YouTube.SearchHit> = emptyList(),
        val basedOn: List<String> = emptyList(),
        val error: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun load(force: Boolean = false) {
        val now = _state.value
        if (now.loading || (!force && now.items.isNotEmpty())) return
        _state.update { it.copy(loading = true, error = null) }
        scope.launch {
            try {
                val lib = Library.state.value
                val fav = lib.playlists.firstOrNull { it.id == Library.FAVOURITES_ID }?.songIds.orEmpty().mapNotNull { lib.song(it) }
                val recent = lib.songs.sortedByDescending { it.addedAt }.take(60)
                // Favourites count double, so they steer the suggestions most.
                val counts = HashMap<String, Int>()
                fav.forEach { s -> s.artist.trim().takeIf { it.isNotBlank() }?.let { counts[it] = (counts[it] ?: 0) + 2 } }
                recent.forEach { s -> s.artist.trim().takeIf { it.isNotBlank() }?.let { counts[it] = (counts[it] ?: 0) + 1 } }
                val top = counts.entries.sortedByDescending { it.value }.map { it.key }
                // The two strongest artists always, plus a few others for variety.
                val artists = (top.take(2) + top.drop(2).take(10).shuffled().take(4)).ifEmpty { listOf("top songs") }
                val have = lib.songs.map { it.id }.toSet()
                val lists = artists.map { a ->
                    runCatching { YouTube.search(a, videos = false) }.getOrDefault(emptyList())
                        .filter { it.id !in have && (it.durationSec <= 0 || it.durationSec in 60..600) }
                        .take(8)
                }
                // Take turns between artists so the list is mixed.
                val mixed = ArrayList<YouTube.SearchHit>()
                val seen = HashSet<String>()
                var round = 0
                while (mixed.size < 40 && lists.any { it.size > round }) {
                    for (l in lists) if (round < l.size && seen.add(l[round].id)) mixed += l[round]
                    round++
                }
                if (mixed.isEmpty() && lists.all { it.isEmpty() }) {
                    _state.value = State(error = "Couldn't get suggestions from YouTube Music. Try Refresh.", basedOn = artists)
                } else {
                    _state.value = State(items = mixed.take(40), basedOn = artists)
                }
            } catch (e: Exception) {
                _state.value = State(error = "Couldn't get suggestions. ${Downloads.friendly(e)}")
            }
        }
    }

    /** Takes a song off the list once it is being downloaded. */
    fun remove(id: String) = _state.update { s -> s.copy(items = s.items.filterNot { it.id == id }) }
}

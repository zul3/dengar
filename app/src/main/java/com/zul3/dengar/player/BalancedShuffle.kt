package com.zul3.dengar.player

import com.zul3.dengar.data.Library
import kotlin.random.Random

/**
 * Shuffle that gives every playlist a fair share. Songs are grouped by playlist, and the
 * order goes round the playlists one song each (in a fresh random order every round),
 * so a playlist with 300 songs doesn't drown out one with 20. Once a small playlist has
 * played all its songs, the rounds carry on with the playlists that still have songs left.
 */
object BalancedShuffle {
    private const val NO_PLAYLIST = "\u0000none"

    /** Each song's group: the smallest playlist it is in, so songs in many playlists help the small ones. */
    private fun groupsOf(ids: List<String>): List<String> {
        val home = HashMap<String, String>()
        for (p in Library.state.value.playlists.sortedBy { it.songIds.size }) {
            for (s in p.songIds) home.putIfAbsent(s, p.id)
        }
        return ids.map { home[it] ?: NO_PLAYLIST }
    }

    /** A play order of all [ids] by index, starting with [first]. */
    fun order(ids: List<String>, first: Int, rnd: Random = Random): IntArray {
        val groups = groupsOf(ids)
        val buckets = ids.indices
            .filter { it != first }
            .groupBy { groups[it] }
            .map { (g, idx) -> g to idx.shuffled(rnd).toMutableList() }
            .toMutableList()
        val out = IntArray(ids.size)
        var k = 0
        var lastGroup: String? = null
        if (first in ids.indices) {
            out[k++] = first
            lastGroup = groups[first]
        }
        while (buckets.isNotEmpty()) {
            buckets.shuffle(rnd)
            // Don't play two songs from the same playlist back to back across rounds.
            if (buckets.size > 1 && buckets[0].first == lastGroup) {
                val t = buckets[0]; buckets[0] = buckets[1]; buckets[1] = t
            }
            for ((g, list) in buckets) {
                out[k++] = list.removeAt(list.lastIndex)
                lastGroup = g
            }
            buckets.removeAll { it.second.isEmpty() }
        }
        return out
    }

    /** A random first song, picked by playlist first so every playlist has the same chance. */
    fun pickStart(ids: List<String>, rnd: Random = Random): Int {
        if (ids.isEmpty()) return 0
        val groups = groupsOf(ids)
        val byGroup = ids.indices.groupBy { groups[it] }.values.toList()
        return byGroup.random(rnd).random(rnd)
    }
}

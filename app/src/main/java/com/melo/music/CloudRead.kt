package com.melo.music

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class PlaylistBatch(
    val entries: List<NeteasePlaylistData>, val consumed: Int, val more: Boolean?
)
internal data class TrackDirectory(
    val order: Map<String, Long>, val included: List<NeteaseTrackData>,
    val total: Int?, val rowCount: Int = order.size, val name: String = ""
)
internal data class ListDirectory(val lists: List<NeteasePlaylistData>, val warning: String = "")
internal data class ResolvedTracks(val entries: List<NeteaseTrackData>, val expected: Int) {
    val missing get() = (expected - entries.size).coerceAtLeast(0)
}
/** Offset advances by raw rows, including duplicates and unusable entries. */
internal suspend fun readDirectory(
    pageSize: Int = 200,
    request: suspend (offset: Int, size: Int) -> PlaylistBatch
): ListDirectory {
    val seen = linkedMapOf<String,NeteasePlaylistData>()
    var offset = 0
    var warning = ""
    while (true) {
        currentCoroutineContext().ensureActive()
        val batch = request(offset,pageSize)
        val before = seen.size
        for (entry in batch.entries) seen.putIfAbsent(entry.id,entry)
        if (batch.entries.size < batch.consumed) warning = "平台返回的部分歌单缺少编号"
        val more = batch.more ?: (batch.consumed >= pageSize)
        if (batch.consumed <= 0 || seen.size == before) {
            if (more || batch.consumed > 0) warning = "平台未返回新一页，已保留读取到的歌单"
            break
        }
        if (!more) break
        offset = Math.addExact(offset,batch.consumed)
    }
    return ListDirectory(seen.values.toList(), warning)
}

/**
 * Playlist responses may contain a complete ID sequence but only a prefix of track information.
 * Resolve only listed IDs, in batches, and keep playlist order and per-playlist add times.
 * No lyric, playing URL or audio request is issued by this routine.
 */
internal suspend fun resolveTracks(
    source: TrackDirectory, expected: Int? = null,
    known: MutableMap<String,NeteaseTrackData> = hashMapOf(),
    lookup: suspend (ids: List<String>) -> List<NeteaseTrackData>
): ResolvedTracks {
    currentCoroutineContext().ensureActive()
    val ids = source.order.keys
    source.included.forEach { if (it.id in ids) known[it.id] = it }
    val missing = ids.filterNot { known.containsKey(it) }
    for (chunk in missing.chunked(100)) {
        currentCoroutineContext().ensureActive()
        val requested = chunk.toSet()
        val values = lookup(chunk)
        currentCoroutineContext().ensureActive()
        values.forEach { if(it.id in requested)known[it.id] = it }
    }
    val values=ids.mapNotNull {id->
        val item=known[id] ?: return@mapNotNull null
        val added = source.order[id] ?: 0
        if(added>0L && item.addedAtMs!=added)item.copy(addedAtMs=added)else item
    }
    return ResolvedTracks(values,maxOf(ids.size,source.total ?: expected ?: 0,source.rowCount))
}

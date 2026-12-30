package com.melo.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal fun mediaAddress(raw: String): String? = runCatching {
    val url = URI(raw.trim())
    require(url.scheme in setOf("https", "http") && url.userInfo == null && url.port == -1 && url.fragment == null)
    val host = url.host?.lowercase() ?: return null
    require(host == "music.163.com" || host.endsWith(".music.163.com") || host.endsWith(".music.126.net"))
    "https:" + url.rawSchemeSpecificPart
}.getOrNull()

data class CloudTrack(val songId: String, val playable: Boolean, val heart: Boolean?)
data class CloudPlaylist(val id: String, val name: String, val cover: String?, val count: Int?, val creator: String, val description: String, val plays: Long?)
data class CloudArtist(
    val id: String, val name: String, val avatar: String?, val alias: String = "",
    val description: String = "", val songs: Int? = null, val albums: Int? = null,
)
data class CloudAlbum(
    val id: String, val name: String, val artist: String, val cover: String?, val count: Int? = null,
    val description: String = "", val publishedAt: Long = 0L,
)
data class CloudSearchPage(
    val songs: List<Song> = emptyList(), val artists: List<CloudArtist> = emptyList(),
    val albums: List<CloudAlbum> = emptyList(), val playlists: List<CloudPlaylist> = emptyList(),
    val total: Int? = null, val nextOffset: Int? = null,
) {
    val isEmpty get() = songs.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty()
}
data class CloudLyrics(val lines: List<Line> = emptyList(), val plain: String = "", val message: String = "", val retry: Boolean = false)
enum class CloudKind(val title: String) {
    LISTS("我的歌单"), ARTIST("歌手"), ALBUM("专辑"), LIBRARY("网易云音乐库"), LIKED("我喜欢的音乐"),
    RECENT("最近播放"), DETAIL("歌单"), LYRIC("歌词"), CHARTS("网易云榜单"), RADAR("私人雷达"), DAILY("每日推荐"), RECOMMEND("推荐歌单")
}
data class CloudRoute(val kind: CloudKind, val id: String = "", val owner: String = "")
data class CloudPage(
    val lists: List<CloudPlaylist> = emptyList(), val tracks: List<Song> = emptyList(),
    val albums: List<CloudAlbum> = emptyList(),
    val total: Int? = null, val error: String = "", val loading: Boolean = false, val loaded: Boolean = false,
    val title: String = "", val stopPolling: Boolean = false,
)

internal fun cloudMessage(e: Exception): String = when (e) {
    is CloudFailure -> e.detail
    is NeteaseException -> e.message ?: "网易云音乐暂时无法完成请求，请重试"
    is IOException -> "网络暂不可用，请检查网络后重试"
    else -> "网易云数据暂时无法读取，请重试"
}
internal fun nextOffset(offset: Int, size: Int, total: Int?, limit: Int): Int? {
    if (size <= 0 || size < limit) return null
    val end = offset + size
    return end.takeIf { total == null || end < total }
}
internal fun timedLyrics(original: String, translation: String): List<Line> {
    val lines = parseLyrics(original)
    if (translation.isBlank()) return lines
    val translated = parseLyrics(translation).associateBy { it.at }
    return lines.map { row -> translated[row.at]?.let { row.copy(translation = it.text) } ?: row }
}

/**
 * Reconciles a server snapshot of 我喜欢的音乐 with heart writes that happened while that
 * snapshot was in flight. An unconfirmed write must never disappear behind a stale GET.
 */
internal fun reconcileLikedSnapshot(
    server: List<Song>, previous: List<Song>, overrides: Map<String, Boolean>,
): List<Song> {
    if (overrides.isEmpty()) return server
    val seen = HashSet<String>()
    val merged = ArrayList<Song>(server.size + overrides.size)
    // Keep locally added tracks at the top in the same order as the optimistic UI.
    for (row in previous) {
        val id = row.cloud?.songId ?: continue
        if (overrides[id] == true && seen.add(id)) {
            merged += row.copy(cloud = row.cloud.copy(heart = true))
        }
    }
    for (row in server) {
        val id = row.cloud?.songId
        if (id != null && overrides[id] == false) continue
        if (id != null && !seen.add(id)) continue
        merged += if (id != null && overrides[id] == true) {
            row.copy(cloud = row.cloud.copy(heart = true))
        } else row
    }
    return merged
}

// The in-memory catalogue belongs to one verified sign-in. Nothing is written to disk,
// and every list page is fetched directly from NetEase when it is opened or explicitly refreshed.
class CloudLibrary internal constructor(
    private val client: NeteaseClient,
    private val auth: NeteaseAuth,
    internal val uid: Long,
    private val onExpired: (CloudLibrary) -> Unit = {},
    private val onMessage: (String) -> Unit = {},
) {
    val owner = UUID.randomUUID().toString()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val isOpen get() = scope.isActive
    private val cache = ConcurrentHashMap<CloudRoute, MutableStateFlow<CloudPage>>()
    private val lyrics = android.util.LruCache<String, CloudLyrics>(36)
    private val lyricJobs = mutableMapOf<String,kotlinx.coroutines.Deferred<CloudLyrics>>()
    internal fun cachedLyrics(id:String)=lyrics.get(id)
    internal fun warmLyrics(id:String) {
        if (isOpen && cachedLyrics(id)==null) scope.launch { lyricsFor(id) }
    }
    private val catalogue = ConcurrentHashMap<String, Song>()
    private val slots = Semaphore(3)
    private val likeInFlight = MutableStateFlow<Set<String>>(emptySet())
    internal val likePending get() = likeInFlight.asStateFlow()
    private val heartMutex = Mutex()
    @Volatile private var heartsLoaded = false
    private val likedIds = MutableStateFlow<Set<String>>(emptySet())
    /** Local writes made in this session while a fresh liked snapshot was already in flight. */
    private val heartOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val heartStatesFlow = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    /** UI state for hearts, keyed by NetEase song id. Search snapshots and the player read this too. */
    internal val heartStates get() = heartStatesFlow.asStateFlow()
    private data class ResolvedStream(val url: String, val at: Long)
    private val streams = ConcurrentHashMap<String, ResolvedStream>()
    private val prefetching = ConcurrentHashMap.newKeySet<String>()
    private val streamTtlMs = 5 * 60 * 1000L
    internal val size get() = catalogue.size

    private fun syncHeartStates() {
        val states = HashMap<String, Boolean>()
        if (heartsLoaded) {
            catalogue.values.forEach { row -> row.cloud?.songId?.let { states[it] = false } }
            likedIds.value.forEach { states[it] = true }
        }
        states.putAll(heartOverrides.value)
        heartStatesFlow.value = states
    }

    /**
     * Applies one heart change to every already displayed page. It never creates or loads a
     * liked playlist as a side effect; opening 我喜欢的音乐 fetches its current server state.
     */
    private fun applyLocalLike(song: Song, liked: Boolean, override: Boolean = liked) {
        val track = song.cloud ?: return
        val id = track.songId
        val known = catalogue[song.id] ?: song
        val updated = known.copy(cloud = (known.cloud ?: track).copy(heart = liked))
        catalogue[updated.id] = updated
        heartOverrides.value = heartOverrides.value + (id to override)
        syncHeartStates()
        for ((route, state) in cache) {
            val page = state.value
            val at = page.tracks.indexOfFirst { it.cloud?.songId == id }
            when {
                route.kind == CloudKind.LIKED && liked -> {
                    if (at >= 0) {
                        if (page.tracks[at] != updated) {
                            state.value = page.copy(tracks = page.tracks.toMutableList().also { it[at] = updated })
                        }
                    } else if (page.loaded || page.loading) {
                        state.value = page.copy(tracks = listOf(updated) + page.tracks,
                            total = (page.total ?: page.tracks.size) + 1)
                    }
                }
                route.kind == CloudKind.LIKED && !liked -> if (at >= 0) {
                    state.value = page.copy(tracks = page.tracks.filterIndexed { index, _ -> index != at },
                        total = ((page.total ?: page.tracks.size) - 1).coerceAtLeast(0))
                }
                at >= 0 && page.tracks[at] != updated -> {
                    state.value = page.copy(tracks = page.tracks.toMutableList().also { it[at] = updated })
                }
            }
        }
    }

    /**
     * Optimistically writes a red heart and rolls the complete local snapshot back when NetEase
     * rejects it. Mutations are serialized; requests keep one attempt per deliberate tap.
     */
    internal fun setLiked(song: Song, liked: Boolean) {
        val track = song.cloud ?: return
        val id = track.songId
        if (!isOpen || id.toLongOrNull() == null) return
        if (id in likeInFlight.value) return
        val current = catalogue[song.id] ?: song
        val wasLiked = heartStatesFlow.value[id] ?: (current.cloud?.heart == true)
        if (wasLiked == liked) return
        val previousOverride = heartOverrides.value[id]
        // Paint the heart on the same main-thread turn as the tap. Network work is never on that path.
        likeInFlight.value = likeInFlight.value + id
        applyLocalLike(current, liked)
        scope.launch {
            try {
                request { client.like(id.toLong(), liked, auth) }
                onMessage(if (liked) "已添加到我的喜欢" else "已从我的喜欢移除")
            } catch (e: CancellationException) {
                if (isOpen) {
                    applyLocalLike(current, wasLiked, previousOverride ?: wasLiked)
                    if (previousOverride == null) heartOverrides.value = heartOverrides.value - id
                }
                throw e
            } catch (e: Exception) {
                if (isOpen) {
                    invalid(e)
                    applyLocalLike(current, wasLiked, previousOverride ?: wasLiked)
                    if (previousOverride == null) heartOverrides.value = heartOverrides.value - id
                    onMessage("红心未保存：" + cloudMessage(e))
                }
            } finally {
                likeInFlight.value = likeInFlight.value - id
            }
        }
    }

    private fun mediaId(id: String) = "melo-cloud://$owner/$id"
    internal fun lookup(id: String?):Song? = if (id == null) null else catalogue[id]
    private fun NeteaseTrackData.toSong(forceLiked:Boolean=false):Song = Song(
        id = mediaId(id), title = name, artist = artist, album = album,
        duration = durationMs.coerceAtLeast(0L), added = addedAtMs,
        cloud = CloudTrack(id, playable = true,
            heart = if (forceLiked) true else heartStatesFlow.value[id] ?: if (heartsLoaded) false else null),
        image = mediaAddress(cover.orEmpty())
    )
    private fun NeteasePlaylistData.toCloud() = CloudPlaylist(id,name,cover,count,creator,description,plays)
    private fun NeteaseArtistData.toCloud() = CloudArtist(id,name,avatar,alias,description,songs,albums)
    private fun NeteaseAlbumData.toCloud() = CloudAlbum(id,name,artist,cover,count,description,publishedAt)
    private fun mutable(route: CloudRoute) = cache.getOrPut(route.copy(owner="")) { MutableStateFlow(CloudPage()) }
    fun page(route:CloudRoute):StateFlow<CloudPage> = mutable(route)

    private fun invalid(e:Exception) {
        if(e is NeteaseException && e.kind == NeteaseErrorKind.NOT_LOGGED_IN)
            scope.launch { if(isOpen)onExpired(this@CloudLibrary) }
    }
    private suspend fun <T> request(block:()->T):T {
        currentCoroutineContext().ensureActive()
        if(!isOpen)throw CancellationException()
        return slots.withPermit {
            try {withContext(Dispatchers.IO){block()}}
            catch(e:Exception){invalid(e);throw e}
        }
    }
    private fun register(rows:List<Song>){
        if(!isOpen)return
        rows.forEach { catalogue[it.id]=it }
        if (rows.isNotEmpty() && heartsLoaded) syncHeartStates()
    }
    private fun publish(route:CloudRoute,rows:List<Song>,expected:Int=rows.size,notice:String=""){
        if(!isOpen)return
        val state=mutable(route)
        val visible=if(route.kind==CloudKind.LIKED)
            reconcileLikedSnapshot(rows,state.value.tracks,heartOverrides.value) else rows
        val count=(expected+(visible.size-rows.size)).coerceAtLeast(visible.size)
        register(visible)
        state.value=CloudPage(tracks=visible,total=count,error=notice,loaded=true)
    }
    private fun publishLists(route: CloudRoute, lists: List<CloudPlaylist>, notice: String = "") {
        if (!isOpen) return
        mutable(route).value = CloudPage(lists = lists, total = lists.size, error = notice, loaded = true)
    }

    /** Fetches heart membership only. No playlist tracks are requested or cached by this path. */
    private suspend fun ensureHearts() {
        if (heartsLoaded) return
        heartMutex.withLock {
            if (heartsLoaded) return
            val ids = request { client.likedIds(uid, auth) }.toSet()
            if (!isOpen) return
            likedIds.value = ids
            heartsLoaded = true
            syncHeartStates()
        }
    }

    private suspend fun freshHeartIds(): List<String> = heartMutex.withLock {
        val pending = likeInFlight.value
        val settled = heartOverrides.value.filterKeys { it !in pending }
        val ids = request { client.likedIds(uid, auth) }
        if (!isOpen) throw CancellationException()
        // Discard only writes already settled before this read. Changes from another client
        // must eventually win, but never replace an in-flight tap with a stale response.
        heartOverrides.value = heartOverrides.value.filter { (id,value) ->
            id in likeInFlight.value || settled[id] != value
        }
        likedIds.value = ids.toSet()
        heartsLoaded = true
        syncHeartStates()
        ids.toList()
    }

    private var likedPlaylistId: Long? = null

    // The membership API is a set. The account's own special playlist carries the order.
    private suspend fun likedDirectory(ids: List<String>): TrackDirectory {
        val unordered = TrackDirectory(ids.associateWith { 0L }, emptyList(), ids.size)
        if (ids.size < 2) return unordered
        val detail = try {
            val id = likedPlaylistId ?: request { client.userPlaylists(uid,auth,0,200) }.entries
                .firstOrNull { it.specialType == 5 && it.creatorId == uid.toString() }
                ?.id?.toLongOrNull()?.also { likedPlaylistId = it } ?: return unordered
            request { client.playlistDetail(id,auth) }
        } catch (e:NeteaseException) {
            if (e.requiresStop()) throw e
            likedPlaylistId=null
            return unordered
        }
        val members = ids.toHashSet()
        val order = linkedMapOf<String,Long>()
        // A new heart may reach the membership API before playlist detail replication.
        ids.filterNot { it in detail.order }.forEach { order[it] = 0L }
        detail.order.forEach { (key,time) -> if (key in members) order[key] = time }
        return TrackDirectory(order, detail.included, ids.size)
    }

    private suspend fun resolvePage(source: TrackDirectory, old: CloudPage, reuse: Boolean, liked: Boolean): CloudPage =
        withContext(Dispatchers.Default) {
            val known = hashMapOf<String,NeteaseTrackData>()
            // Polls only reuse metadata for unchanged IDs. Membership and order are always fresh.
            if (reuse) for (song in old.tracks) {
                val id = song.cloud?.songId ?: continue
                if (id in source.order) known[id] = NeteaseTrackData(id,song.title,song.artist,
                    song.album,song.duration,song.image)
            }
            val resolved = resolveTracks(source,null,known) { keys -> request {client.songDetails(keys,auth)} }
            val notice = if (resolved.missing > 0) "有 "+resolved.missing+" 首歌曲未提供完整信息" else ""
            CloudPage(tracks=resolved.entries.map { it.toSong(liked) }, total=resolved.expected,
                error=notice, title=source.name)
        }

    /** Scoped by the top destination and RESUMED lifecycle, cancelled on leaving either. */
    internal suspend fun watchPage(route: CloudRoute, intervalMs: Long = 15_000L) {
        if (!isOpen || (route.owner.isNotEmpty() && route.owner != owner)) return
        load(route,refresh=true)
        if (route.kind !in setOf(CloudKind.LISTS,CloudKind.DETAIL,CloudKind.LIKED)) return
        var failures = 0
        while (currentCoroutineContext().isActive && isOpen) {
            val snapshot = page(route).first { !it.loading }
            if (snapshot.stopPolling) {
                // Keep polling suspended until an explicit refresh succeeds.
                page(route).first { !it.loading && !it.stopPolling }
                continue
            }
            failures = if (snapshot.error.isBlank()) 0 else (failures + 1).coerceAtMost(3)
            delay(intervalMs * (1L shl failures))
            if (!page(route).value.stopPolling) load(route,refresh=true,automatic=true)
        }
    }

    private var recommendationJob:Job?=null
    private fun recommendations(refresh:Boolean){
        if(recommendationJob?.isActive==true)return
        val routes=listOf(CloudKind.RADAR,CloudKind.RECOMMEND)
        if(!refresh && routes.all {mutable(CloudRoute(it)).value.loaded})return
        routes.forEach {val state=mutable(CloudRoute(it));state.value=state.value.copy(loading=true,error="")}
        recommendationJob=scope.launch{
            try{
                val lists=request {client.personalized(auth).distinctBy {it.id}}
                publishLists(CloudRoute(CloudKind.RADAR),lists.filter {it.isRadar}.map {it.toCloud()})
                publishLists(CloudRoute(CloudKind.RECOMMEND),lists.filterNot {it.isRadar}.map {it.toCloud()})
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                routes.forEach { val state=mutable(CloudRoute(it));state.value=state.value.copy(loading=false,loaded=true,error=cloudMessage(e)) }
            }
        }
    }

    private suspend fun warmHearts() {
        try { ensureHearts() }
        catch (e: CancellationException) { if (isOpen) throw e }
        catch (_: Exception) {}
    }

    fun load(route:CloudRoute,refresh:Boolean=false,automatic:Boolean=false){
        if(!isOpen||route.owner.isNotEmpty()&&route.owner!=owner)return
        val flow=mutable(route)
        val old=flow.value
        if(old.loading||(!refresh&&old.loaded))return
        if(route.kind==CloudKind.RECOMMEND||route.kind==CloudKind.RADAR){
            recommendations(refresh);return
        }
        flow.value=old.copy(loading=true,error="",stopPolling=false)
        scope.launch {
            try {
                // Heart icons need the membership of the liked playlist. This is only that
                // lightweight ID read, not a track or playlist-directory scan.
                if (route.kind !in setOf(CloudKind.LIKED,CloudKind.LISTS,CloudKind.CHARTS)) warmHearts()
                val batch=when(route.kind) {
                    CloudKind.LISTS->{
                        val directory=readDirectory {offset,limit->
                            request {client.userPlaylists(uid,auth,offset,limit)}
                        }
                        likedPlaylistId=directory.lists.firstOrNull {
                            it.creatorId == uid.toString() && it.specialType == 5
                        }?.id?.toLongOrNull()
                        CloudPage(lists=directory.lists.map {it.toCloud()},total=directory.lists.size,error=directory.warning)
                    }
                    CloudKind.LIKED->{
                        val ids=freshHeartIds()
                        resolvePage(likedDirectory(ids),old,automatic,true)
                    }
                    CloudKind.CHARTS->{
                        val lists=request {client.toplists(auth).distinctBy {it.id}.map {it.toCloud()}}
                        CloudPage(lists=lists,total=lists.size)
                    }
                    CloudKind.RECENT, CloudKind.DAILY->{
                        val rows=request {
                            val source=if(route.kind==CloudKind.RECENT)client.recent(auth,uid)else client.daily(auth)
                            source.distinctBy {it.id}.map {it.toSong()}
                        }
                        CloudPage(tracks=rows,total=rows.size)
                    }
                    CloudKind.DETAIL->{
                        val numeric=route.id.toLongOrNull()?:throw NeteaseException(NeteaseErrorKind.API_CHANGED,"无效的歌单编号")
                        val source=request{client.playlistDetail(numeric,auth)}
                        resolvePage(source,old,automatic,false)
                    }
                    CloudKind.ARTIST->{
                        val id=route.id.toLongOrNull()?:throw NeteaseException(NeteaseErrorKind.API_CHANGED,"无效的歌手编号")
                        val detail=request {client.artist(id,auth)}
                        val tracks=withContext(Dispatchers.Default){detail.songs.distinctBy {it.id}.map {it.toSong()}}
                        var albums=emptyList<CloudAlbum>()
                        var notice=""
                        try{
                            albums=request {client.artistAlbums(id,auth).albums.distinctBy {it.id}.map {it.toCloud()}}
                        }catch(e:CancellationException){throw e}
                        catch(e:Exception){notice=cloudMessage(e)}
                        CloudPage(tracks=tracks,total=tracks.size,albums=albums,error=notice)
                    }
                    CloudKind.ALBUM->{
                        val id=route.id.toLongOrNull()?:throw NeteaseException(NeteaseErrorKind.API_CHANGED,"无效的专辑编号")
                        val detail=request {client.album(id,auth)}
                        val tracks=withContext(Dispatchers.Default){detail.songs.distinctBy {it.id}.map {it.toSong()}}
                        CloudPage(tracks=tracks,total=tracks.size,
                            error=if(tracks.isEmpty())"这张专辑暂未提供可展示的曲目" else "")
                    }
                    else->error("Unsupported collection")
                }
                currentCoroutineContext().ensureActive()
                val rendered=if(route.kind==CloudKind.LIKED){
                    val visible=reconcileLikedSnapshot(batch.tracks,flow.value.tracks,heartOverrides.value)
                    val count=(batch.total?:batch.tracks.size)+(visible.size-batch.tracks.size)
                    batch.copy(tracks=visible,total=count.coerceAtLeast(visible.size))
                }else batch
                register(rendered.tracks)
                flow.value=rendered.copy(loaded=true,loading=false)
            } catch(e:CancellationException){throw e}
            catch(e:Exception){
                if(isOpen) flow.value=flow.value.copy(loaded=true,loading=false,error=cloudMessage(e),
                    stopPolling=e is NeteaseException && e.kind!=NeteaseErrorKind.NETWORK && e.requiresStop())
            }
        }
    }

    private suspend fun NeteaseSearchResult.toCloudPage():CloudSearchPage{
        val rows=withContext(Dispatchers.Default){songs.map {it.toSong()}}
        register(rows)
        return CloudSearchPage(
            songs=rows,
            artists=artists.map {it.toCloud()},
            albums=albums.map {it.toCloud()},
            playlists=playlists.map {it.toCloud()},
            total=total,
            nextOffset=nextOffset,
        )
    }

    private data class SearchKey(val query:String,val category:Category,val limit:Int)
    private data class CachedPage(val page:CloudSearchPage,val at:Long)
    private val recentSearches=android.util.LruCache<SearchKey,CachedPage>(56)
    private val searchSlots=Semaphore(4)
    private val previews=listOf(Category.SONG to 12,Category.ARTIST to 4,Category.ALBUM to 4,Category.PLAYLIST to 6)

    private fun cached(key:SearchKey):CloudSearchPage? {
        val entry=recentSearches.get(key) ?: return null
        return entry.page.takeIf { isOpen && android.os.SystemClock.elapsedRealtime()-entry.at in 0L..90_000L }
    }
    internal fun recentSearch(query:String,category:Category?,limit:Int):CloudSearchPage? {
        if(query.isEmpty())return null
        if(category!=null)return cached(SearchKey(query,category,limit))
        var all=CloudSearchPage()
        for((kind,n) in previews) {
            val page=cached(SearchKey(query,kind,n)) ?: return null
            all=all.withCategory(kind,page)
        }
        return all
    }
    private fun CloudSearchPage.withCategory(kind:Category,page:CloudSearchPage)=when(kind) {
        Category.SONG->copy(songs=page.songs,total=page.total)
        Category.ARTIST->copy(artists=page.artists)
        Category.ALBUM->copy(albums=page.albums)
        Category.PLAYLIST->copy(playlists=page.playlists)
    }

    internal suspend fun search(
        query:String,type:Category,offset:Int=0,limit:Int=30
    ):CloudSearchPage{
        val key=SearchKey(query,type,limit)
        if(offset==0)cached(key)?.let{return it}
        if(!isOpen)throw CancellationException()
        val result=searchSlots.withPermit {
            try {withContext(Dispatchers.IO) { client.search(query,type,offset,limit,auth) }}
            catch(e:Exception){invalid(e);throw e}
        }
        currentCoroutineContext().ensureActive()
        val page=result.toCloudPage()
        if(offset==0 && isOpen)recentSearches.put(key,CachedPage(page,android.os.SystemClock.elapsedRealtime()))
        return page
    }

    /** Merge on the caller's context in response order, keeping display order stable. */
    internal suspend fun searchAll(query:String,partial:(CloudSearchPage)->Unit={}):CloudSearchPage=coroutineScope {
        recentSearch(query,null,0)?.let{return@coroutineScope it}
        val responses=kotlinx.coroutines.channels.Channel<Pair<Category,Result<CloudSearchPage>>>(previews.size)
        for((kind,limit) in previews)launch {
            val page=try { Result.success(search(query,kind,0,limit)) }
                catch(e:Exception){currentCoroutineContext().ensureActive();Result.failure(e)}
            responses.send(kind to page)
        }
        var merged=CloudSearchPage()
        var failure:Throwable?=null
        repeat(previews.size) {
            val (kind,page)=responses.receive()
            page.onSuccess {
                merged=merged.withCategory(kind,it)
                if(!it.isEmpty)partial(merged)
            }.onFailure { if(failure==null)failure=it }
        }
        failure?.let{throw it}
        merged
    }

    internal suspend fun restoreTracks(keys:List<String>):List<Song>{
        val missing=keys.distinct().filter {it.toLongOrNull()!=null && !catalogue.containsKey(mediaId(it))}
        for(batch in missing.chunked(100)){
            val allowed=batch.toSet()
            val found=request{client.songDetails(batch,auth).filter {it.id in allowed}.map {it.toSong()}}
            currentCoroutineContext().ensureActive()
            register(found)
        }
        return keys.mapNotNull {lookup(mediaId(it))}
    }

    suspend fun lyricsFor(id: String): CloudLyrics {
        lyrics.get(id)?.let { return it }
        val song=lookup(id)?.cloud ?: return CloudLyrics(message="登录后可查看歌词")
        val job=synchronized(lyricJobs) {
            lyrics.get(id)?.let { return it }
            lyricJobs[id] ?: scope.async(start=kotlinx.coroutines.CoroutineStart.LAZY) {
                fetchLyrics(id,song)
            }.also { pending ->
                lyricJobs[id]=pending
                pending.invokeOnCompletion { synchronized(lyricJobs) { lyricJobs.remove(id,pending) } }
            }
        }
        return job.await()
    }

    private suspend fun fetchLyrics(id:String,song:CloudTrack): CloudLyrics {
        return try {
            val result = withContext(Dispatchers.IO) {
                val data = client.lyrics(song.songId, auth)
                val lines = timedLyrics(data.original, data.translation)
                CloudLyrics(
                    lines = lines,
                    plain = if (lines.isEmpty()) data.original.trim() else "",
                    message = if (data.pureMusic) "纯音乐" else "暂无歌词",
                )
            }
            if (scope.isActive) lyrics.put(id, result)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            invalid(e)
            CloudLyrics(message = cloudMessage(e), retry = true)
        }
    }

    // ExoPlayer calls this on its loader thread, including reopens after a seek.
    // Only the player may take the short-lived cache. Direct callers validate against
    // the account first, so revoked credentials never receive a cached address.
    internal fun stream(id: String, allowCached: Boolean = false): String {
        if (allowCached) {
            val cached=streams[id]
            if(cached!=null && android.os.SystemClock.elapsedRealtime()-cached.at in 0 until streamTtlMs)return cached.url
        }
        val track = lookup(id)?.cloud ?: throw CloudFailure(10003, "歌曲尚未加载，请返回列表后重试")
        val data = try { client.streamUrl(track.songId, auth) } catch(e:Exception){invalid(e); throw e}
        if(!isOpen)throw CloudFailure(1406,"账号已退出")
        if (data.isTrial) throw CloudFailure(10004, "此曲仅提供试听，当前账号未获完整播放授权")
        val url = data.url ?: throw CloudFailure(
            10004,
            when (data.fee) {
                1, 4 -> "此歌曲需要会员或购买后播放"
                else -> "未取得可用的播放地址，可能受版权、地区或账号权限限制"
            },
        )
        val safe = mediaAddress(url) ?: throw CloudFailure(10003, "未取得可用的播放地址")
        if(isOpen)streams[id]=ResolvedStream(safe,android.os.SystemClock.elapsedRealtime())
        return safe
    }

    /** Resolve nearby queue entries off the main thread, so next/previous can start without a network wait. */
    internal fun prefetch(ids: List<String>) {
        if(!isOpen)return
        ids.distinct().forEach { id ->
            val cached=streams[id]
            if(cached!=null && android.os.SystemClock.elapsedRealtime()-cached.at in 0 until streamTtlMs)return@forEach
            if(!prefetching.add(id))return@forEach
            scope.launch {
                try { withContext(Dispatchers.IO) { runCatching { stream(id) } } }
                catch(_:CancellationException){}
                finally { prefetching.remove(id) }
            }
        }
    }

    internal fun close() {
        scope.cancel()
        cache.values.forEach { it.value = CloudPage() }
        cache.clear()
        heartsLoaded=false
        likedIds.value=emptySet()
        heartStatesFlow.value=emptyMap()
        heartOverrides.value=emptyMap()
        lyrics.evictAll()
        recentSearches.evictAll()
        streams.clear()
        prefetching.clear()
        catalogue.clear()
    }
}

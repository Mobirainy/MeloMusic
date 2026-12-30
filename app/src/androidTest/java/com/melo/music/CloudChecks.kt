package com.melo.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Offline NetEase-shaped responses. This file is never compiled into the player APK. */
internal class CloudChecks {
    @Volatile var revoked = false
    @Volatile var unreachable = false
    @Volatile var preview = false
    @Volatile var likeRejected = false
    val likeCalls = AtomicInteger(0)
    @Volatile var holdDetail = false
    @Volatile var detailEntered = CountDownLatch(1)
    @Volatile var releaseDetail = CountDownLatch(1)
    private val qrStep = AtomicInteger(0)
    private val directoryCalls = AtomicInteger(0)
    private val detailCalls = AtomicInteger(0)
    @Volatile private var liveOrder: List<Long>? = null
    @Volatile private var mismatch = false
    private val songDetailCalls = AtomicInteger(0)
    private val searchCalls = AtomicInteger(0)
    @Volatile private var pagedSearch = false
    val calls: MutableList<String> = CopyOnWriteArrayList()
    private val base = 1_700_000_000_000L

    private fun track(id: Long) = JSONObject().put("id", id).put("name", "测试信号 $id")
        .put("ar", JSONArray().put(JSONObject().put("name", "Melo Lab")))
        .put("al", JSONObject().put("name", "测试专辑").put("picUrl", "https://p1.music.126.net/album.jpg"))
        .put("dt", 6000L)

    private fun playlist(id: Long, name: String, owner: Long, count: Int, special: Int = 0, radar: Boolean = false) =
        JSONObject().put("id", id).put("name", name).put("trackCount", count)
            .put("coverImgUrl", "https://p1.music.126.net/cover.jpg")
            .put("creator", JSONObject().put("userId", owner).put("nickname", "测试账户"))
            .put("description", "离线测试歌单").put("playCount", 12).put("specialType", special).put("radar", radar)

    private fun artist(id: Long) = JSONObject().put("id", id)
        .put("name", if (id == 5001L) "测试歌手" else "测试歌手 $id")
        .put("picUrl", "https://p1.music.126.net/avatar.jpg")
        .put("alias", JSONArray().put("TestAlias")).put("briefDesc", "用于离线检查的歌手介绍")
        .put("musicSize", 12).put("albumSize", 3)

    private fun album(id: Long, name: String = "测试专辑 $id") = JSONObject().put("id", id).put("name", name)
        .put("picUrl", "https://p1.music.126.net/album.jpg")
        .put("artists", JSONArray().put(JSONObject().put("name", "测试歌手")))
        .put("size", 2).put("description", "用于离线检查的专辑介绍").put("publishTime", base)

    private fun ok(body: JSONObject): NeteaseRaw {
        val root = JSONObject().put("code", 200)
        val keys = body.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            root.put(key, body.opt(key))
        }
        return NeteaseRaw(200, root.toString())
    }

    private fun user() = JSONObject().put("code", 200)
        .put("profile", JSONObject().put("userId", 123).put("nickname", "instrumentation")
            .put("avatarUrl", "https://p1.music.126.net/avatar.jpg").put("follows", 2).put("followeds", 3)
            .put("level", 7))
        .put("account", JSONObject().put("vipType", 10))

    private fun directoryPage(page: Int): NeteaseRaw = ok(JSONObject()
        .put("playlist", if (page == 0) JSONArray()
            .put(playlist(900, "我喜欢的音乐", 123, 3, special = 5))
            .put(playlist(901, "创建的歌单 A", 123, 32))
            .put(playlist(902, "收藏的歌单", 456, 3))
        else JSONArray()
            .put(playlist(901, "创建的歌单 A", 123, 32))
            .put(playlist(903, "创建的歌单 B", 123, 3)))
        .put("more", page == 0))

    /** The first page explicitly says more=true while carrying only 3 raw rows, to cover raw-row offsets. */
    private fun playlistDetail(): NeteaseRaw {
        // Synchronize reads the liked playlist (900) from its real playlist detail first.
        val sequence = detailCalls.getAndIncrement()
        val which = if (liveOrder!=null) 1 else sequence % 4
        val returnedId = if(mismatch) 999 else listOf(900,901,903,902)[which]
        val ids: List<Long> = liveOrder ?: when (which) {
            0 -> (1001L..1003L).toList()
            1 -> (1001L..1032L).toList()
            2 -> (2001L..2003L).toList()
            else -> (3001L..3003L).toList()
        }
        // Detail responses often include only a prefix (or just a few) of the track objects.
        val included = when (which) {
            0 -> ids
            1 -> ids.take(4)
            2 -> ids
            else -> listOf(ids.last())
        }
        val tracks = JSONArray(); val trackIds = JSONArray()
        // Deliberately wrong metadata order and a stale song no longer in trackIds.
        included.reversed().forEach { tracks.put(track(it)) }
        tracks.put(track(890123L))
        ids.forEach { trackIds.put(JSONObject().put("id", it).put("at", base + it)) }
        return ok(JSONObject().put("playlist", JSONObject().put("id",returnedId)
            .put("name","歌单 $returnedId").put("tracks", tracks)
            .put("trackIds", trackIds).put("trackCount", ids.size)))
    }

    private fun allDetails(): List<Long> = (1001L..1035L).toList() + (2001L..2003L) + (3001L..3003L)

    private fun searchBody(): JSONObject {
        val songs: List<Long>; val total: Int
        if (pagedSearch) {
            when (searchCalls.getAndIncrement()) {
                0 -> { songs = (7001L..7030L).toList(); total = 53 }
                1 -> { songs = (7031L..7053L).toList(); total = 53 }
                else -> error("unexpected search page")
            }
        } else {
            songs = (7001L..7012L).toList(); total = songs.size
        }
        val artists = if (pagedSearch) emptyList() else (5001L..5004L).map(::artist)
        val albums = if (pagedSearch) emptyList() else (6001L..6004L).map { album(it) }
        val playlists = if (pagedSearch) emptyList() else (8101L..8106L).map {
            playlist(it, "搜索歌单 $it", 456, 5)
        }
        return JSONObject()
            .put("songs", JSONArray().apply { songs.forEach { put(track(it)) } })
            .put("artists", JSONArray(artists)).put("albums", JSONArray(albums))
            .put("playlists", JSONArray(playlists))
            .put("songCount", total)
            .put("artistCount", if (pagedSearch) 0 else artists.size)
            .put("albumCount", if (pagedSearch) 0 else albums.size)
            .put("playlistCount", if (pagedSearch) 0 else playlists.size)
            .put("more", pagedSearch && searchCalls.get() == 1)
    }

    val transport = NeteaseTransport { path, _, _, _ ->
        calls += path
        if (revoked) throw NeteaseException(NeteaseErrorKind.FORBIDDEN, "测试登录失效")
        if (unreachable) throw java.io.IOException("offline test")
        try {
            when {
                path == "/weapi/login/qrcode/unikey" -> ok(JSONObject().put("unikey", "test-unikey-1234"))
                path == "/weapi/login/qrcode/client/login" -> when (qrStep.getAndIncrement()) {
                    0 -> ok(JSONObject().put("code", 800))
                    1 -> ok(JSONObject().put("code", 801))
                    2 -> ok(JSONObject().put("code", 802))
                    else -> NeteaseRaw(200, JSONObject().put("code", 803).toString(),
                        listOf("MUSIC_U=user-test; Path=/; Secure; HttpOnly", "__csrf=token-test; Path=/"))
                }
                path == "/weapi/w/nuser/account/get" || path.startsWith("/weapi/v1/user/detail/") ->
                    NeteaseRaw(200, user().toString())
                path == "/weapi/user/playlist" ->
                    directoryPage(Math.floorMod(directoryCalls.getAndIncrement(), 2))
                path == "/weapi/v6/playlist/detail" -> playlistDetail()
                path == "/weapi/song/like/get" -> {
                    if (holdDetail) {
                        detailEntered.countDown()
                        check(releaseDetail.await(15, TimeUnit.SECONDS)) { "Timed out releasing the stale liked snapshot" }
                    }
                    ok(JSONObject().put("ids", JSONArray().put(1002L).put(1003L).put(1001L)))
                }
                path == "/weapi/radio/like" -> {
                    likeCalls.incrementAndGet()
                    if (likeRejected) ok(JSONObject().put("code", 400).put("msg", "like rejected"))
                    else ok(JSONObject())
                }
                path == "/weapi/v3/song/detail" -> {
                    songDetailCalls.incrementAndGet()
                    val songs = JSONArray(); allDetails().reversed().forEach { songs.put(track(it)) }
                    ok(JSONObject().put("songs", songs))
                }
                path == "/weapi/v1/play/record" -> ok(JSONObject().put("allData", JSONArray()
                    .put(JSONObject().put("playTime", base + 9001).put("song", track(2001)))
                    .put(JSONObject().put("playTime", base + 9002).put("song", track(2002)))))
                path == "/weapi/v3/discovery/recommend/songs" -> ok(JSONObject().put("data",
                    JSONObject().put("dailySongs", JSONArray().put(track(4001)))))
                path == "/weapi/personalized/playlist" -> ok(JSONObject().put("result", JSONArray()
                    .put(playlist(910, "私人雷达", 0, 20, radar = true))
                    .put(playlist(911, "推荐歌单 A", 0, 20)).put(playlist(912, "推荐歌单 B", 0, 20))))
                path == "/weapi/toplist" -> ok(JSONObject().put("list", JSONArray().put(playlist(905, "测试榜单", 0, 20))))
                path == "/weapi/song/lyric" -> ok(JSONObject()
                    .put("lrc", JSONObject().put("lyric", "[00:01.000]A\n[00:02.000]B"))
                    .put("tlyric", JSONObject().put("lyric", "[00:01.000]甲")))
                path == "/weapi/song/enhance/player/url/v1" -> ok(JSONObject().put("data", JSONArray().put(
                    JSONObject().put("url", "https://p1.music.126.net/test-signal.mp3").put("fee", 0).apply {
                        if (preview) put("freeTrialInfo", JSONObject().put("start", 0).put("end", 30))
                    })))
                path == "/weapi/cloudsearch/pc" -> ok(JSONObject().put("result", searchBody()))
                path.startsWith("/weapi/v1/artist/") -> {
                    val id = path.substringAfterLast('/').toLongOrNull() ?: error("bad artist id")
                    ok(JSONObject().put("artist", artist(id)).put("hotSongs", JSONArray()
                        .put(track(5101)).put(track(5102))))
                }
                path.startsWith("/weapi/artist/albums/") -> ok(JSONObject()
                    .put("hotAlbums", JSONArray().put(album(6001)).put(album(6002)))
                    .put("total", 2).put("more", false))
                path.startsWith("/weapi/v1/album/") -> {
                    val id = path.substringAfterLast('/').toLongOrNull() ?: error("bad album id")
                    ok(JSONObject().put("album", album(id)).put("songs", JSONArray()
                        .put(track(6101)).put(track(6102))))
                }
                else -> error("Unexpected NetEase request: $path")
            }
        } catch (e: Throwable) {
            if (e is NeteaseException) throw e
            throw NeteaseException(NeteaseErrorKind.API_CHANGED, "测试桩 $path 异常：${e::class.java.simpleName}: ${e.message}")
        }
    }

    fun resetForSession() {
        directoryCalls.set(0)
        detailCalls.set(0)
        songDetailCalls.set(0)
        searchCalls.set(0)
        likeCalls.set(0)
        pagedSearch = false
        holdDetail = false
        detailEntered = CountDownLatch(1)
        releaseDetail = CountDownLatch(1)
    }

    private suspend fun loadAndWait(cloud: CloudLibrary, route: CloudRoute, refresh: Boolean = false): CloudPage {
        withContext(Dispatchers.Main) { cloud.load(route, refresh = refresh) }
        return withTimeout(20_000) { cloud.page(route).first { it.loaded && !it.loading } }
    }

    /** Counts only content requests. QR, account and user-detail requests are intentionally excluded. */
    fun libraryRequestCount(): Int = directoryCalls.get() + detailCalls.get() + songDetailCalls.get() + likeCalls.get()

    fun checkNoLibraryScan(stage: String) {
        check(directoryCalls.get() == 0 && detailCalls.get() == 0 && songDetailCalls.get() == 0) {
            "${stage}不应自动扫描：directory=${directoryCalls.get()} detail=${detailCalls.get()} songs=${songDetailCalls.get()} calls=${calls.joinToString()}"
        }
    }

    suspend fun verify(cloud: CloudLibrary) {
        // Signing in verifies the account only. It must not scan the directory or read any tracks.
        checkNoLibraryScan("登录后")
        for (route in listOf(
            CloudRoute(CloudKind.LIKED), CloudRoute(CloudKind.LISTS), CloudRoute(CloudKind.RECENT),
            CloudRoute(CloudKind.DETAIL, "901"), CloudRoute(CloudKind.CHARTS), CloudRoute(CloudKind.DAILY),
        )) {
            check(!cloud.page(route).value.loaded) { "登录后不应预载：$route" }
        }

        // Opening 我喜欢的音乐 reads the latest liked IDs and only the tracks in that page.
        val liked = loadAndWait(cloud, CloudRoute(CloudKind.LIKED))
        check(liked.loaded && liked.error.isEmpty()) { "我喜欢读取异常：${liked.error}" }
        check(directoryCalls.get() == 1 && detailCalls.get() == 1 && songDetailCalls.get()==0) {
            "红心顺序应取自自己的特殊歌单且无需遍历其他歌单"
        }
        directoryCalls.set(0)
        detailCalls.set(0)
        check(liked.tracks.size == 3 && liked.tracks.map { it.cloud?.songId } == listOf("1001", "1002", "1003")) {
            "我喜欢读取错误：${liked.tracks.map { it.title }}"
        }
        check(liked.tracks.all { it.cloud?.heart == true }) { "红心标记异常" }
        val heart = liked.tracks.first()
        check(heart.title == "测试信号 1001" && heart.artist == "Melo Lab" && heart.album == "测试专辑") { "歌曲资料异常：$heart" }

        // Opening 我的歌单 fetches every directory page directly and does not fetch playlist tracks.
        val lists = loadAndWait(cloud, CloudRoute(CloudKind.LISTS))
        check(lists.loaded && lists.error.isEmpty()) { "我的歌单读取异常：${lists.error}" }
        check(directoryCalls.get() == 2) { "目录分页未逐页读取：${directoryCalls.get()}" }
        check(detailCalls.get() == 0) { "打开目录时不应扫描歌单详情：${detailCalls.get()}" }
        check(lists.lists.map { it.id } == listOf("900", "901", "902", "903")) {
            "歌单目录未保持网易云顺序或缺少喜欢的音乐：${lists.lists.map { it.id }}"
        }

        // Playlist details are fetched when opened. The fixture returns incomplete rows for 901/902,
        // so the missing-track path is exercised as well.
        detailCalls.set(1)
        val first = loadAndWait(cloud, CloudRoute(CloudKind.DETAIL, "901"))
        check(detailCalls.get() == 2) { "Opening playlist A did not request its realtime detail: ${detailCalls.get()}" }
        check(first.loaded && first.error.isEmpty()) { "歌单 A 读取异常：${first.error}" }
        check(first.total == 32 && first.tracks.size == 32) { "歌单 A 曲目不完整：${first.tracks.size}/${first.total}" }
        check(first.tracks.mapNotNull { it.cloud?.songId } == (1001L..1032L).map { it.toString() }) { "歌单 A 顺序异常" }
        check(first.tracks.map { it.added } == (1001L..1032L).map { base + it }) { "歌单 A 收藏时间未保留" }
        check(first.tracks.take(3).all { it.cloud?.heart == true } && first.tracks.drop(3).all { it.cloud?.heart == false }) {
            "红心状态异常：tracks=${first.tracks.take(5).map { it.cloud }} states=${cloud.heartStates.value.filterKeys { it in setOf("1001", "1002", "1003", "1004") }}"
        }

        val detailBeforeRefresh = detailCalls.get()
        detailCalls.set(5)
        val refreshed = loadAndWait(cloud, CloudRoute(CloudKind.DETAIL, "901"), refresh = true)
        check(detailCalls.get() > detailBeforeRefresh && detailCalls.get() == 6) {
            "Realtime playlist refresh did not hit NetEase: $detailBeforeRefresh -> ${detailCalls.get()}"
        }
        check(refreshed.loaded && refreshed.error.isEmpty() && refreshed.tracks.size == 32) {
            "Refreshed playlist rows were lost: ${refreshed.error}"
        }

        detailCalls.set(2)
        val second = loadAndWait(cloud, CloudRoute(CloudKind.DETAIL, "903"))
        check(second.loaded && second.error.isEmpty()) { "第二个自建歌单读取异常：${second.error}" }
        check(second.total == 3 && second.tracks.mapNotNull { it.cloud?.songId } == listOf("2001", "2002", "2003")) {
            "分页第二页的自建歌单缺失：${second.tracks.map { it.title }}"
        }
        check(second.tracks.map { it.added } == (2001L..2003L).map { base + it }) { "第二页歌单顺序/时间异常" }

        detailCalls.set(3)
        val collectedPage = loadAndWait(cloud, CloudRoute(CloudKind.DETAIL, "902"))
        check(collectedPage.loaded && collectedPage.error.isEmpty()) { "收藏歌单读取异常：${collectedPage.error}" }
        check(collectedPage.tracks.mapNotNull { it.cloud?.songId } == listOf("3001", "3002", "3003")) { "缺失曲目未补齐/乱序" }
        check(collectedPage.tracks.map { it.added } == (3001L..3003L).map { base + it }) { "收藏歌单时间异常" }

        // While the detail is visible change the order, remove one item and insert another,
        // with the same total count. Verify periodic refresh and cancellation, not just retry.
        val route=CloudRoute(CloudKind.DETAIL,"901")
        liveOrder=(1001L..1032L).toList()
        try {
            withContext(Dispatchers.Main) {
                val before=detailCalls.get()
                val job=launch { cloud.watchPage(route,160L) }
                try {
                    withTimeout(6000){cloud.page(route).first { detailCalls.get()>before && !it.loading }}
                    val newOrder=listOf(1035L,1002L,1001L)+(1003L..1031L)
                    liveOrder=newOrder
                    val updated=withTimeout(6000) { cloud.page(route).first { state ->
                        !state.loading && state.tracks.firstOrNull()?.cloud?.songId=="1035"
                    }}
                    check(updated.tracks.map { it.cloud?.songId }==newOrder.map { it.toString() })
                    check(updated.title=="歌单 901" && updated.total==32)
                } finally { job.cancelAndJoin() }
                val done=detailCalls.get()
                delay(300)
                check(done==detailCalls.get())
            }
            mismatch=true
            val wrong=loadAndWait(cloud,route,true)
            check("编号" in wrong.error && wrong.tracks.first().cloud?.songId=="1035")
            mismatch=false
            liveOrder=emptyList()
            val empty=loadAndWait(cloud,route,true)
            check(empty.tracks.isEmpty() && empty.total==0 && empty.error.isBlank())
            liveOrder=(1001L..1032L).toList()
            check(loadAndWait(cloud,route,true).tracks.size==32)
        } finally { liveOrder=null; mismatch=false; detailCalls.set(0) }

        // A heart writes through to the real liked route and is reflected everywhere immediately.
        val playlistA = cloud.page(CloudRoute(CloudKind.DETAIL, "901")).value
        val toLike = playlistA.tracks.first { it.cloud?.songId == "1004" }
        check(toLike.cloud?.heart == false) { "测试前提异常：1004 should not be liked" }
        withContext(Dispatchers.Main) { cloud.setLiked(toLike, true) }
        withTimeout(20_000) { cloud.likePending.first { it.isEmpty() } }
        check(likeCalls.get() == 1 && cloud.lookup(toLike.id)?.cloud?.heart == true) {
            "Like was not written through: calls=${likeCalls.get()}"
        }
        val likedAfterAdd = cloud.page(CloudRoute(CloudKind.LIKED)).value
        check(likedAfterAdd.total == 4 && likedAfterAdd.tracks.any { it.id == toLike.id }) {
            "Liked playlist did not gain the song immediately: ${likedAfterAdd.total}"
        }
        check(cloud.page(CloudRoute(CloudKind.DETAIL, "901")).value.tracks.any { it.id == toLike.id && it.cloud?.heart == true }) {
            "Liked playlist details did not update"
        }
        withContext(Dispatchers.Main) { cloud.setLiked(cloud.lookup(toLike.id)!!, false) }
        withTimeout(20_000) { cloud.likePending.first { it.isEmpty() } }
        check(likeCalls.get() == 2 && cloud.lookup(toLike.id)?.cloud?.heart == false) { "Unlike did not write through" }
        check(cloud.page(CloudRoute(CloudKind.LIKED)).value.let { it.total == 3 && it.tracks.none { t -> t.id == toLike.id } }) {
            "Liked playlist did not drop the unliked song immediately"
        }

        // Rejected writes restore the catalogue, list rows and counts as one snapshot.
        val rollback = cloud.lookup(playlistA.tracks.first { it.cloud?.songId == "1005" }.id)!!
        likeRejected = true
        withContext(Dispatchers.Main) { cloud.setLiked(rollback, true) }
        withTimeout(20_000) { cloud.likePending.first { it.isEmpty() } }
        likeRejected = false
        check(likeCalls.get() == 3 && cloud.lookup(rollback.id)?.cloud?.heart == false) { "Rejected like was not rolled back" }
        check(cloud.page(CloudRoute(CloudKind.LIKED)).value.let { it.total == 3 && it.tracks.none { t -> t.id == rollback.id } }) {
            "Rejected like left a phantom liked row"
        }
        check(cloud.page(CloudRoute(CloudKind.DETAIL, "901")).value.tracks.first { it.id == rollback.id }.cloud?.heart == false) { "Rollback missed the song list" }

        // A refresh started before a heart tap reads a stale liked-ID snapshot. The optimistic write
        // must survive the publish (and an unlike must stay removed) until the next real refresh.
        holdDetail = true
        withContext(Dispatchers.Main) { cloud.load(CloudRoute(CloudKind.LIKED), refresh = true) }
        check(withContext(Dispatchers.IO) { detailEntered.await(10, TimeUnit.SECONDS) }) { "Refresh did not reach the liked-ID request" }
        val newlyLiked = cloud.lookup(playlistA.tracks.first { it.cloud?.songId == "1006" }.id)!!
        val newlyUnliked = cloud.lookup(playlistA.tracks.first { it.cloud?.songId == "1002" }.id)!!
        withContext(Dispatchers.Main) {
            cloud.setLiked(newlyLiked, true)
            cloud.setLiked(newlyUnliked, false)
        }
        withTimeout(20_000) { cloud.likePending.first { it.isEmpty() } }
        releaseDetail.countDown()
        val settled = withTimeout(30_000) { cloud.page(CloudRoute(CloudKind.LIKED)).first { it.loaded && !it.loading } }
        check(settled.error.isEmpty()) { "Like race refresh failed: ${settled.error}" }
        check(settled.tracks.mapNotNull { it.cloud?.songId } == listOf("1006", "1001", "1003") && settled.total == 3) {
            "Stale liked snapshot overwrote optimistic hearts: ${settled.tracks.mapNotNull { it.cloud?.songId }} / ${settled.total}"
        }
        check(cloud.lookup(newlyLiked.id)?.cloud?.heart == true && cloud.lookup(newlyUnliked.id)?.cloud?.heart == false) {
            "Heart state did not survive the concurrent refresh"
        }

        val recent = loadAndWait(cloud, CloudRoute(CloudKind.RECENT), refresh = true)
        check(recent.loaded && recent.error.isEmpty() && recent.tracks.map { it.title } == listOf("测试信号 2001", "测试信号 2002")) {
            "最近播放未按需实时读取：${recent.tracks.map { it.title }} / ${recent.error}"
        }

        val radar = loadAndWait(cloud, CloudRoute(CloudKind.RADAR), refresh = true)
        check(radar.error.isEmpty() && radar.lists.map { it.id } == listOf("910")) { "私人雷达异常：$radar" }
        // RADAR and RECOMMEND publish to separate flows. Observing radar
        // does not guarantee that its sibling has been published yet.
        val recommend = withTimeout(10_000) {
            cloud.page(CloudRoute(CloudKind.RECOMMEND)).first { !it.loading && (it.loaded || it.error.isNotEmpty()) }
        }
        check(recommend.error.isEmpty() && recommend.lists.map { it.id } == listOf("911", "912")) { "推荐歌单异常：$recommend" }
        val charts = loadAndWait(cloud, CloudRoute(CloudKind.CHARTS), refresh = true)
        check(charts.error.isEmpty() && charts.lists.single().id == "905") { "榜单异常：$charts" }
        val daily = loadAndWait(cloud, CloudRoute(CloudKind.DAILY), refresh = true)
        check(daily.error.isEmpty() && daily.tracks.single().title == "测试信号 4001") { "每日推荐异常：$daily" }

        val artist = loadAndWait(cloud, CloudRoute(CloudKind.ARTIST, "5001"), refresh = true)
        check(artist.error.isEmpty() && artist.tracks.map { it.title } == listOf("测试信号 5101", "测试信号 5102")) {
            "歌手详情曲目异常：$artist"
        }
        check(artist.albums.map { it.id } == listOf("6001", "6002")) { "歌手专辑异常：${artist.albums}" }
        val album = loadAndWait(cloud, CloudRoute(CloudKind.ALBUM, "6001"), refresh = true)
        check(album.error.isEmpty() && album.tracks.map { it.title } == listOf("测试信号 6101", "测试信号 6102")) {
            "专辑详情曲目异常：$album"
        }

        val partial=mutableListOf<CloudSearchPage>()
        val mixed = cloud.searchAll("Melo 测试") { partial.add(it) }
        check(partial.size==4 && partial.first()!=mixed && partial.last()==mixed)
        val callsAfterSearch=calls.count{it.endsWith("/cloudsearch/pc")}
        check(cloud.searchAll("Melo 测试")==mixed)
        check(calls.count{it.endsWith("/cloudsearch/pc")}==callsAfterSearch)
        check(mixed.songs.size == 12 && mixed.artists.size == 4 && mixed.albums.size == 4 && mixed.playlists.size == 6) {
            "综合搜索分类异常：songs=${mixed.songs.size} artists=${mixed.artists.size} albums=${mixed.albums.size} playlists=${mixed.playlists.size}"
        }
        check(mixed.songs.first().title == "测试信号 7001" && mixed.artists.first().alias == "TestAlias") { "综合搜索内容异常" }
        check(mixed.albums.first().artist == "测试歌手" && mixed.playlists.first().creator == "测试账户") { "综合搜索资料解析异常" }
        val artistSearch: CloudSearchPage = cloud.search("Melo", Category.ARTIST)
        check(artistSearch.artists.size == 4 && artistSearch.artists.first().id == "5001" && artistSearch.nextOffset == null) { "歌手搜索异常：size=${artistSearch.artists.size} ids=${artistSearch.artists.map { it.id }} next=${artistSearch.nextOffset} total=${artistSearch.total} calls=${calls.takeLast(4)}" }
        val albumSearch: CloudSearchPage = cloud.search("Melo", Category.ALBUM)
        check(albumSearch.albums.size == 4 && albumSearch.albums.first().artist == "测试歌手") { "专辑搜索异常" }
        val listSearch: CloudSearchPage = cloud.search("Melo", Category.PLAYLIST)
        check(listSearch.playlists.size == 6 && listSearch.playlists.first().cover?.startsWith("https://p1.music.126.net/") == true) { "歌单搜索异常" }

        synchronized(this) { pagedSearch = true; searchCalls.set(0) }
        try {
            val pageOne = cloud.search("Melo 翻页", Category.SONG, 0, 30)
            check(pageOne.songs.size == 30 && pageOne.total == 53 && pageOne.nextOffset == 30) { "搜索第一页异常：${pageOne.nextOffset}/${pageOne.total}" }
            val pageTwo = cloud.search("Melo 翻页", Category.SONG, 30, 30)
            check(pageTwo.songs.size == 23 && pageTwo.total == 53 && pageTwo.nextOffset == null) { "搜索第二页异常：${pageTwo.nextOffset}/${pageTwo.total}" }
            check(pageTwo.songs.first().title == "测试信号 7031" && pageTwo.songs.last().title == "测试信号 7053") { "搜索翻页内容异常" }
        } finally {
            synchronized(this) { pagedSearch = false; searchCalls.set(0) }
        }

        val beforeLyrics=calls.count{it.endsWith("/song/lyric")}
        cloud.warmLyrics(heart.id)
        val lines = cloud.lyricsFor(heart.id).lines
        check(cloud.cachedLyrics(heart.id)?.lines==lines)
        check(cloud.lyricsFor(heart.id).lines==lines)
        check(calls.count{it.endsWith("/song/lyric")}==beforeLyrics+1)
        check(lines.size == 2 && lines.first().translation == "甲" && lines.last().at == 2000L) { "歌词/翻译解析异常：$lines" }
        preview = true
        check(runCatching { cloud.stream(heart.id) }.exceptionOrNull() is CloudFailure) { "试听曲目应停止播放并提示" }
        preview = false
        check(cloud.stream(heart.id) == "https://p1.music.126.net/test-signal.mp3") { "完整音源地址异常" }
        revoked = true
        check(runCatching { cloud.stream(heart.id) }.exceptionOrNull() is NeteaseException) { "失效登录不应换取播放地址" }
        val failed = loadAndWait(cloud, CloudRoute(CloudKind.RADAR), refresh = true)
        check(failed.error.contains("失效")) { "失败时未给出原因：${failed.error}" }
        revoked = false
    }
}

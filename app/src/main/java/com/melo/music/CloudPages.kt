package com.melo.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

@Composable
internal fun CloudLibrary.observe(kind: CloudKind, id: String = "", screen: Page? = null): CloudPage {
    val route = remember(kind, id, owner) { CloudRoute(kind, id, owner) }
    val state by page(route).collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val n = nav
    val visible = !n.full && n.sheet.isEmpty() && n.prompt == null &&
        (if (screen != null) n.current === screen else n.primary && !n.searching &&
            (n.tab == 0 || (n.tab == 1 && kind == CloudKind.CHARTS)))
    LaunchedEffect(this, route, lifecycle, visible) {
        if (visible) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            watchPage(route)
        }
    }
    return state
}

private fun CloudPlaylist.artwork(owner: String) = Song(
    "melo-cloud://$owner/list/$id", name, creator, name, 0, image = cover,
)
private fun CloudArtist.artwork(owner: String) = Song(
    "melo-cloud://$owner/artist/$id", name, alias, "歌手", 0, image = avatar,
)
private fun CloudAlbum.artwork(owner: String) = Song(
    "melo-cloud://$owner/album/$id", name, artist, name, 0, image = cover,
)

private fun CloudPlaylist.summary(): String = listOfNotNull(
    count?.let { "$it 首" },
    creator.takeIf { it.isNotBlank() },
    plays?.let { "$it 次播放" }?.takeIf { creator.isBlank() },
).joinToString("  ·  ").ifBlank { description.ifBlank { "网易云音乐" } }

@Composable
internal fun CloudListRow(list: CloudPlaylist, owner: String) {
    val n = nav
    Row(
        Modifier.fillMaxWidth().press { n.online(CloudKind.DETAIL, list.id, list.name) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(list.artwork(owner), Modifier.size(52.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Label(list.name, 15, weight = FontWeight.Bold)
            Gap(3)
            Label(list.summary(), 12, colors.muted)
        }
        Arrow()
    }
}

@Composable
internal fun CloudStrip(page: CloudPage, cloud: CloudLibrary, state: LazyListState) {
    val n = nav
    Card {
        LazyRow(state = state, contentPadding = PaddingValues(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(page.lists, key = { it.id }) { list ->
                Column(Modifier.width(128.dp).press { n.online(CloudKind.DETAIL, list.id, list.name) }) {
                    Cover(list.artwork(cloud.owner), Modifier.size(128.dp), 14.dp)
                    Gap(7)
                    Label(list.name, 14, lines = 2)
                    Gap(3)
                    Label(list.plays?.let { "$it 次播放" } ?: list.summary(), 11, colors.muted)
                }
            }
        }
    }
}

@Composable
internal fun CloudRadar(list: CloudPlaylist, cloud: CloudLibrary) {
    val n = nav
    Section("私人雷达", "网易云音乐") { n.online(CloudKind.RADAR) }
    Card(click = { n.online(CloudKind.DETAIL, list.id, list.name) }) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(list.artwork(cloud.owner), Modifier.size(68.dp), 13.dp)
            Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                Label(list.name, 13, colors.soft)
                Gap(2)
                Label(list.description.ifBlank { "听听今天的推荐" }, 16, weight = FontWeight.Bold)
                Gap(3)
                Label(list.summary(), 12, colors.muted)
            }
            Arrow()
        }
    }
}

@Composable
internal fun CloudCenter(cloud: CloudLibrary) {
    val n = nav
    val login by n.app.account.state.collectAsStateWithLifecycle()
    val user = login.profile ?: return
    Gap(10)
    Card(click = { n.go("账号登录") }) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            AccountAvatar(user.avatar)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Label(user.nickname, 18, weight = FontWeight.Bold)
                Gap(3)
                Label("网易云 ID  " + user.id, 12, colors.muted)
                user.membership?.let { Label(it, 12, colors.soft) }
            }
            Arrow()
        }
    }
    Gap(12)
    Section("我的音乐", "按页实时读取")
    Card {
        Entry(CloudKind.LIKED.title, subtitle = "网易云红心歌单") { n.online(CloudKind.LIKED) }
        Rule()
        Entry(CloudKind.LISTS.title, subtitle = "实时读取创建与收藏的歌单") { n.online(CloudKind.LISTS) }
        Rule()
        Entry(CloudKind.RECENT.title, subtitle = "网易云收听记录") { n.online(CloudKind.RECENT) }
    }
    Section("为你推荐")
    Card {
        listOf(CloudKind.DAILY, CloudKind.RADAR, CloudKind.RECOMMEND, CloudKind.CHARTS).forEachIndexed { i, kind ->
            if (i > 0) Rule()
            Entry(kind.title) { n.online(kind) }
        }
    }
    Label(
        "Melo 不会在登录或打开 App 时同步整个音乐库。歌单打开时会自动检查更新，也可以下拉刷新。点按红心会直接更新你喜欢的状态。Melo 不会改动网易云歌单本身，也不会上传本机文件。",
        12, colors.muted, mod = Modifier.padding(12.dp), lines = 5,
    )
}

internal fun Nav.playCloud(tracks: List<Song>, s: Song) {
    if (s.cloud?.playable == false) {
        repo.message("平台未开放此曲完整播放，可查看歌词")
        online(CloudKind.LYRIC, s.id)
    } else vm.play(tracks, tracks.indexOf(s).coerceAtLeast(0))
}

@Composable
private fun CloudText(cloud: CloudLibrary, id: String) {
    val n = nav
    val song = cloud.lookup(id)
    if (song == null) {
        Card { Empty("歌曲已失效，请返回音乐库刷新") }
        return
    }
    var attempt by androidx.compose.runtime.remember(id) { androidx.compose.runtime.mutableIntStateOf(0) }
    val lyrics by androidx.compose.runtime.produceState(CloudLyrics(message = "正在读取歌词…"), cloud, id, attempt) {
        value = CloudLyrics(message = "正在读取歌词…")
        value = cloud.lyricsFor(id)
    }
    Gap(10)
    Card {
        Track(song) { if (song.cloud?.playable == true) n.vm.play(listOf(song)) else n.repo.message("平台未开放此曲完整播放") }
        Rule()
        Label(song.album + "  ·  网易云音乐", 13, colors.muted, mod = Modifier.padding(16.dp), lines = 3)
    }
    Gap()
    Card {
        when {
            lyrics.retry -> Empty("歌词读取失败", lyrics.message, "重试") { attempt++ }
            lyrics.lines.isNotEmpty() -> Column(Modifier.padding(18.dp)) {
                lyrics.lines.forEach { line ->
                    Label(line.text, 18, weight = FontWeight.Bold, lines = 20)
                    if (line.translation.isNotBlank()) Label(line.translation, 14, colors.muted, lines = 20)
                    Gap()
                }
            }
            lyrics.plain.isNotEmpty() -> Label(lyrics.plain, 17, mod = Modifier.padding(16.dp), lines = Int.MAX_VALUE)
            else -> Empty(lyrics.message)
        }
    }
}

@Composable
private fun CloudAlbumStrip(albums: List<CloudAlbum>, owner: String) {
    val n = nav
    Card {
        LazyRow(contentPadding = PaddingValues(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(albums, key = { it.id }) { album ->
                Column(Modifier.width(128.dp).press { n.online(CloudKind.ALBUM, album.id, album.name) }) {
                    Cover(album.artwork(owner), Modifier.size(128.dp), 14.dp)
                    Gap(7)
                    Label(album.name, 14, lines = 2)
                    Gap(3)
                    Label(listOfNotNull(album.artist, album.count?.let { "$it 首" }).joinToString(" · "), 11, colors.muted)
                }
            }
        }
    }
}

@Composable
internal fun cloudPage(p: Page, route: CloudRoute, cloud: CloudLibrary?): LazyListScope.() -> Unit {
    val n = nav
    if (cloud == null || route.owner != cloud.owner) return {
        item { Card { Empty("请重新打开音乐库", "当前账号的登录状态已变化", "账号管理") { n.go("账号登录") } } }
    }
    val key = route.copy(owner = "")
    if (route.kind == CloudKind.LIBRARY) return { item { CloudCenter(cloud) } }
    if (route.kind == CloudKind.LYRIC) return { item { CloudText(cloud, route.id) } }
    val state = cloud.observe(route.kind, route.id, p)
    LaunchedEffect(state.title) {
        if (route.kind == CloudKind.DETAIL && state.title.isNotBlank()) p.liveName = state.title
    }
    val shown = remember(state.tracks, p.filter) {
        if (p.filter.isBlank()) state.tracks else state.tracks.filter {
            (it.title + " " + it.artist + " " + it.album).contains(p.filter.trim(), true)
        }
    }
    val lists = remember(state.lists,p.filter) {
        if (p.filter.isBlank()) state.lists else state.lists.filter {
            (it.name+" "+it.creator).contains(p.filter.trim(),true)
        }
    }
    val albums = remember(state.albums,p.filter) {
        if (p.filter.isBlank()) state.albums else state.albums.filter {
            (it.name+" "+it.artist).contains(p.filter.trim(),true)
        }
    }
    val playable = remember(shown) { shown.filter { it.cloud?.playable == true } }
    val hasContent = shown.isNotEmpty() || lists.isNotEmpty() || albums.isNotEmpty()
    return {
        item("filter-space") { Spacer(Modifier.height(filterHeight)) }
        item("options") {
            if (shown.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Label(
                        "播放全部 · ${shown.size} 首", 14,
                        mod = Modifier.weight(1f).press {
                            if (playable.isNotEmpty()) n.vm.play(playable) else n.repo.message("没有可播放歌曲")
                        }.padding(vertical = 16.dp),
                    )
                    Glyph(Icons.Rounded.Shuffle, "随机播放") { n.vm.play(playable, shuffle = true) }
                }
                if (playable.size < shown.size) {
                    Label("受限歌曲仅展示资料，点按可查看歌词。", 12, colors.muted, mod = Modifier.padding(bottom = 10.dp), lines = 2)
                }
            }
        }
        if (albums.isNotEmpty()) {
            item("albums") {
                Section("专辑", "${albums.size} 张")
                CloudAlbumStrip(albums, cloud.owner)
            }
        }
        items(lists, key = { "p-" + it.id }) { list ->
            Card { CloudListRow(list, cloud.owner) }
            Gap(10)
        }
        itemsIndexed(shown, key = { _, s -> s.id }) { i, s ->
            Column(
                Modifier.background(
                    colors.card,
                    RoundedCornerShape(
                        if (i == 0) 19.dp else 0.dp, if (i == 0) 19.dp else 0.dp,
                        if (i == shown.lastIndex) 19.dp else 0.dp, if (i == shown.lastIndex) 19.dp else 0.dp,
                    ),
                ),
            ) {
                Track(s, if (route.kind == CloudKind.DETAIL && p.filter.isBlank()) i+1 else 0) { n.playCloud(shown, s) }
            }
        }
        item("footer") {
            Gap(8)
            when {
                !state.loaded || (state.loading && !hasContent) -> Card { Empty("正在读取网易云音乐…") }
                state.error.isNotBlank() -> Card {
                    Empty(
                        if (hasContent) "部分内容未完整" else "暂时无法读取", state.error, "重试",
                    ) { cloud.load(key, refresh = true) }
                }
                !hasContent -> Card {
                    Empty(if (p.filter.isNotBlank()) "没有匹配的歌曲" else "这里还没有内容")
                }
            }
        }
    }
}

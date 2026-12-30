@file:Suppress("DEPRECATION")
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.melo.music

import android.content.*
import android.os.Build
import kotlinx.coroutines.flow.first
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.itos.coui.backdrop.*
import kotlinx.coroutines.*
import kotlin.math.*

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.*

const val hint="搜索歌曲、歌手、专辑和歌单…"
@Composable
fun Field(value:String,placeholder:String,mod:Modifier=Modifier,submit:()->Unit={},change:(String)->Unit) {
    val c=colors
    BasicTextField(value,change,mod.fillMaxWidth().height(44.dp)
        .background(if(c.dark)c.tag else Color(0xffe0e1e3),CircleShape),singleLine=true,
        cursorBrush=SolidColor(c.highlight),textStyle=androidx.compose.ui.text.TextStyle(color=c.ink,fontSize=14.sp),
        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),keyboardActions=KeyboardActions(onSearch={submit()})) { input->
        Row(verticalAlignment=Alignment.CenterVertically){
            Icon(Icons.Outlined.Search,null,Modifier.padding(horizontal=11.dp).size(20.dp),c.ink)
            Box(Modifier.weight(1f)){ if(value.isEmpty())Label(placeholder,13,c.soft,FontWeight.Medium); input() }
            if(value.isNotBlank())Glyph(Icons.Rounded.Cancel,"清除",18,c.muted){change("")}
        }
    }
}
@Composable fun CompactSearch(amount:Float,search:Boolean) {
    val n=nav
    val req=remember { FocusRequester() }
    val k=LocalSoftwareKeyboardController.current
    LaunchedEffect(search){ if(search){delay(260);runCatching { req.requestFocus();k?.show() }} }
    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.CenterEnd){
        if(!search&&amount<.01f)Glyph(Icons.Outlined.Search,"搜索",22,mod=Modifier.glass()){n.searching=true;n.query="";n.filter=0}
        else Row(Modifier.width(44.dp+(maxWidth-44.dp)*amount),verticalAlignment=Alignment.CenterVertically){
            Field(n.query,hint,Modifier.weight(1f).focusRequester(req),{n.saveQuery();k?.hide()}){n.query=it}
            Spacer(Modifier.width(8.dp*amount))
            Box(Modifier.width(64.dp*amount).height(44.dp).glass().alpha(amount).press {k?.hide();n.back()},contentAlignment=Alignment.Center){
                Label("取消",15,if(colors.dark)Color.White else Color.Black)
            }
        }
    }
}
// Keep just the visible search while a nested artist, album or playlist is on top.
// A predictive pop can then reveal a fully laid out result without a new request.
internal data class SearchSnapshot(val owner:String,val query:String,val category:Category?,val page:CloudSearchPage)
internal val searchCategories=listOf("综合","单曲","歌手","专辑","歌单")

@Composable internal fun SearchCategories() {
    val n=nav
    val keyboard=LocalSoftwareKeyboardController.current
    val select:(Int)->Unit={index->
        if(n.filter!=index)n.filter=index
        n.saveQuery()
        keyboard?.hide()
    }
    Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal=16.dp),contentAlignment=Alignment.Center) {
        if(Build.VERSION.SDK_INT>=31) {
            com.itos.coui.segmentbutton.SegmentedControl(
                modifier=Modifier.fillMaxWidth(),labels=searchCategories,
                selectedIndex=n.filter,onSelected=select,dark=colors.dark,commitOnRelease=true)
        } else LegacyCategories(n.filter,select)
    }
}

// Android 9–11: keep the candidate local until a successful up event.
@Composable private fun LegacyCategories(selected:Int,select:(Int)->Unit) {
    var candidate by remember { mutableIntStateOf(-1) }
    val submit by rememberUpdatedState(select)
    Row(Modifier.fillMaxWidth().height(40.dp).background(colors.tag,CircleShape).padding(3.dp)
        .pointerInput(Unit) {
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false)
                fun index(x:Float)=(searchCategories.size*x/size.width.coerceAtLeast(1)).toInt()
                    .coerceIn(searchCategories.indices)
                candidate=index(down.position.x)
                try {
                    do {
                        val change=awaitPointerEvent().changes.firstOrNull{it.id==down.id} ?: break
                        if(change.isConsumed)break
                        candidate=index(change.position.x)
                        if(!change.pressed){
                            if(change.position.y in 0f..size.height.toFloat())submit(candidate)
                            break
                        }
                        change.consume()
                    }while(true)
                }finally{candidate=-1}
            }
        }) {
        searchCategories.forEachIndexed { index,name ->
            val current=if(candidate<0)selected else candidate
            Box(Modifier.weight(1f).fillMaxHeight()
                .background(if(index==current)colors.card else Color.Transparent,CircleShape)
                .semantics { this.selected=selected==index;role=Role.Tab;onClick { select(index);true } },
                contentAlignment=Alignment.Center){Label(name,14)}
        }
    }
}

@Composable
fun SearchResults(head:Dp,tail:Dp) {
    val n = nav
    val q = n.query.trim()
    val keyboard = LocalSoftwareKeyboardController.current
    val history by n.repo.history.collectAsStateWithLifecycle()
    val account by n.app.account.state.collectAsStateWithLifecycle()
    val cloud = account.cloud
    val category = Category.entries.getOrNull(n.filter - 1)
    val list = n.resultsList
    val scope = rememberCoroutineScope()
    val restored=remember(q,category,cloud){
        n.lastSearch?.takeIf {it.owner==cloud?.owner && it.query==q && it.category==category}?.page
    }
    var result by remember(q,category,cloud) {
        mutableStateOf(restored ?: cloud?.recentSearch(q,category,SEARCH_PAGE_SIZE))
    }
    val snapshot=remember(result,cloud,q,category) {
        if(cloud==null)null else result?.let{SearchSnapshot(cloud.owner,q,category,it)}
    }
    var loading by remember(q,category,cloud) { mutableStateOf(false) }
    var error by remember(q,category,cloud) { mutableStateOf("") }
    var retry by remember(q,category,cloud) { mutableIntStateOf(0) }
    var loadingMore by remember(q,category,cloud) { mutableStateOf(false) }
    var moreError by remember(q,category,cloud) { mutableStateOf("") }
    SideEffect { n.lastSearch=if(n.searching && !loading && error.isEmpty())snapshot else null }
    var generation by remember { mutableIntStateOf(0) }
    fun commit() { n.saveQuery(); keyboard?.hide() }

    LaunchedEffect(q, category, cloud, retry) {
        val current = ++generation
        if(restored==null)
            list.requestScrollToItem(0)
        if(result!=null && retry==0)return@LaunchedEffect
        error=""
        if(q.isBlank() || cloud==null)return@LaunchedEffect
        loading=true
        try {
            if(retry==0 && n.submitted!=q) {
                kotlinx.coroutines.withTimeoutOrNull(185L){ snapshotFlow { n.submitted }.first { it==q } }
            }
            val page=if(category==null)cloud.searchAll(q) { available->
                if(current==generation && n.app.account.state.value.cloud===cloud)result=available
            } else cloud.search(q,category,0,SEARCH_PAGE_SIZE)
            if(current==generation)result=page
        } catch(e:CancellationException) { throw e }
          catch(e:Exception) { if(current==generation)error=cloudMessage(e) }
        finally { if(current==generation)loading=false }
    }

    fun loadMore() {
        val page = result ?: return
        val next = page.nextOffset ?: return
        val selected = category ?: return
        val library = cloud ?: return
        if (loading || loadingMore) return
        val current = generation
        loadingMore = true
        moreError = ""
        scope.launch {
            try {
                val more = library.search(q, selected, next, SEARCH_PAGE_SIZE)
                if (current == generation && n.app.account.state.value.cloud === library) {
                    val old = result
                    if (old != null) {
                        result = CloudSearchPage(
                            songs = (old.songs + more.songs).distinctBy { it.id },
                            artists = (old.artists + more.artists).distinctBy { it.id },
                            albums = (old.albums + more.albums).distinctBy { it.id },
                            playlists = (old.playlists + more.playlists).distinctBy { it.id },
                            total = more.total ?: old.total,
                            nextOffset = more.nextOffset,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current == generation) moreError = cloudMessage(e)
            } finally {
                if (current == generation) loadingMore = false
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), state = list,
        contentPadding = PaddingValues(top = head, bottom = tail)) {
        if (q.isEmpty()) {
            if (history.isNotEmpty()) {
                item("history") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label("搜索历史", 16, mod = Modifier.weight(1f))
                        Glyph(MeloIcons.Outlined.Delete, "清空搜索历史", 21) {
                            n.prompt = Prompt(
                                "清空搜索历史？", "将删除保存在本机的搜索记录，不影响网易云账号。", confirm = "清空",
                            ) { n.repo.updateHistory { emptyList() } }
                        }
                    }
                    Gap(4)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        history.forEach { key ->
                            Box(
                                Modifier.height(48.dp).press(
                                    long = { n.repo.updateHistory { it - key } },
                                ) { n.query = key; commit() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Label(key, 14, mod = Modifier.background(colors.tag, CircleShape)
                                    .padding(horizontal = 14.dp, vertical = 8.dp))
                            }
                        }
                    }
                    Label("长按记录可移除", 11, colors.muted, mod = Modifier.padding(top = 2.dp, bottom = 12.dp))
                }
            }
            item("welcome") {
                Gap(10)
                Card {
                    when {
                        cloud != null -> Empty(
                            "搜索网易云音乐",
                            "输入关键词查找歌曲、歌手、专辑和歌单。搜索结果与播放队列都来自网易云音乐。",
                        )
                        account.stage == LoginStage.LOADING -> Empty("正在恢复网易云账号…")
                        else -> Empty(
                            "登录网易云音乐后搜索",
                            "Melo 的搜索只使用网易云音乐内容，不读取本机曲库。",
                            "账号登录",
                        ) {
                            n.searching = false
                            n.go("账号登录")
                        }
                    }
                }
            }
        } else {
            if (cloud == null) {
                item("login") {
                    Gap(4)
                    Card {
                        if (account.stage == LoginStage.LOADING) Empty("正在恢复网易云账号…")
                        else Empty(
                            "登录网易云音乐后搜索",
                            "搜索不会回退到本机曲库，请先登录网易云账号。",
                            "账号登录",
                        ) {
                            n.searching = false
                            n.go("账号登录")
                        }
                    }
                }
            } else if (result == null && (loading || error.isEmpty())) {
                item("searching") {
                    Gap(4)
                    Card { Empty("正在搜索网易云音乐…", "“$q”") }
                }
            } else if (result==null && error.isNotBlank()) {
                item("error") {
                    Gap(4)
                    Card { Empty("搜索失败", error, "重试") { retry++ } }
                }
            } else {
                val page = result
                if (page != null) {
                    if (page.isEmpty) {
                        item("empty") {
                            Gap(4)
                            Card {
                                Empty(
                                    "没有找到相关内容",
                                    "网易云音乐没有返回“$q”的匹配结果，试试其他关键词或切换搜索分类。",
                                )
                            }
                        }
                    } else if (category == null) {
                        if (page.songs.isNotEmpty()) {
                            item("songs-title") {
                                Section("单曲", "查看全部") { n.filter = 1; commit() }
                            }
                            itemsIndexed(page.songs, key = { _, s -> "s" + s.id }) { i, s ->
                                Card { Track(s) { commit(); n.vm.play(page.songs, i) } }
                                Gap(6)
                            }
                        }
                        if (page.artists.isNotEmpty()) {
                            item("artists-title") {
                                Section("歌手", "查看全部") { n.filter = 2; commit() }
                            }
                            items(page.artists, key = { "a" + it.id }) { artist ->
                                ArtistResult(artist) {
                                    commit()
                                    n.online(CloudKind.ARTIST, artist.id, artist.name)
                                }
                                Gap(6)
                            }
                        }
                        if (page.albums.isNotEmpty()) {
                            item("albums-title") {
                                Section("专辑", "查看全部") { n.filter = 3; commit() }
                            }
                            items(page.albums, key = { "b" + it.id }) { album ->
                                AlbumResult(album) {
                                    commit()
                                    n.online(CloudKind.ALBUM, album.id, album.name)
                                }
                                Gap(6)
                            }
                        }
                        if (page.playlists.isNotEmpty()) {
                            item("playlists-title") {
                                Section("歌单", "查看全部") { n.filter = 4; commit() }
                            }
                            items(page.playlists, key = { "p" + it.id }) { playlist ->
                                Card { CloudListRow(playlist, cloud.owner) }
                                Gap(6)
                            }
                        }
                    } else {
                        when (category) {
                            Category.SONG -> {
                                item("songs-title") {
                                    Section("单曲", (page.total ?: page.songs.size).toString() + " 首")
                                }
                                itemsIndexed(page.songs, key = { _, s -> "s" + s.id }) { i, s ->
                                    Card { Track(s) { commit(); n.vm.play(page.songs, i) } }
                                    Gap(6)
                                }
                            }
                            Category.ARTIST -> {
                                item("artists-title") {
                                    Section("歌手", (page.total ?: page.artists.size).toString() + " 位")
                                }
                                items(page.artists, key = { "a" + it.id }) { artist ->
                                    ArtistResult(artist) {
                                        commit()
                                        n.online(CloudKind.ARTIST, artist.id, artist.name)
                                    }
                                    Gap(6)
                                }
                            }
                            Category.ALBUM -> {
                                item("albums-title") {
                                    Section("专辑", (page.total ?: page.albums.size).toString() + " 张")
                                }
                                items(page.albums, key = { "b" + it.id }) { album ->
                                    AlbumResult(album) {
                                        commit()
                                        n.online(CloudKind.ALBUM, album.id, album.name)
                                    }
                                    Gap(6)
                                }
                            }
                            Category.PLAYLIST -> {
                                item("playlists-title") {
                                    Section("歌单", (page.total ?: page.playlists.size).toString() + " 个")
                                }
                                items(page.playlists, key = { "p" + it.id }) { playlist ->
                                    Card { CloudListRow(playlist, cloud.owner) }
                                    Gap(6)
                                }
                            }
                        }
                        if (page.nextOffset != null) {
                            item("more") {
                                Gap(4)
                                when {
                                    loadingMore -> Card { Empty("正在加载更多…") }
                                    moreError.isNotBlank() -> Card {
                                        Empty("加载更多失败", moreError, "重试") { loadMore() }
                                    }
                                    else -> Card(click = { loadMore() }) { Empty("加载更多") }
                                }
                            }
                        }
                    }
                    if(error.isNotBlank())item("partial-retry") {
                        Card { Empty("部分分类未加载",error,"重试"){retry++} }
                    }
                }
            }
        }
    }
}

private const val SEARCH_PAGE_SIZE = 30

private fun CloudArtist.searchArtwork() = Song(
    "melo-search-artist://$id", name, alias, "歌手", 0, image = avatar,
)
private fun CloudAlbum.searchArtwork() = Song(
    "melo-search-album://$id", name, artist, name, 0, image = cover,
)

@Composable
private fun ArtistResult(artist: CloudArtist, click: () -> Unit) {
    Card {
        Row(
            Modifier.fillMaxWidth().press(click = click).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(artist.searchArtwork(), Modifier.size(52.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Label(artist.name, 15, weight = FontWeight.Bold)
                if (artist.alias.isNotBlank()) {
                    Gap(2)
                    Label(artist.alias, 12, colors.muted)
                }
                val meta = listOfNotNull(
                    artist.songs?.let { "$it 首歌曲" }, artist.albums?.let { "$it 张专辑" },
                ).joinToString("  ·  ")
                if (meta.isNotBlank()) {
                    Gap(2)
                    Label(meta, 12, colors.muted)
                }
            }
            Arrow()
        }
    }
}

@Composable
private fun AlbumResult(album: CloudAlbum, click: () -> Unit) {
    Card {
        Row(
            Modifier.fillMaxWidth().press(click = click).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(album.searchArtwork(), Modifier.size(52.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Label(album.name, 15, weight = FontWeight.Bold)
                Gap(2)
                Label(
                    listOfNotNull(album.artist.ifBlank { null }, album.count?.let { "$it 首" }, "专辑")
                        .joinToString("  ·  "),
                    12, colors.muted,
                )
            }
            Arrow()
        }
    }
}

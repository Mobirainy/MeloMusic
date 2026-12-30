package com.melo.music

import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.itos.coui.search.CouiSearchBarDefaults
import com.itos.coui.search.SearchBar
import com.itos.coui.search.rememberCouiSearchBarState
import com.itos.coui.topappbar.TopAppBarButton
import com.itos.coui.topappbar.TopAppBarButtonGroup

internal val filterHeight=56.dp
internal val filterTop=60.dp
internal val CloudRoute.supportsFilter get()=kind!=CloudKind.LIBRARY && kind!=CloudKind.LYRIC

@Composable
internal fun refreshRouteFor(p:Page,n:Nav):CloudRoute? {
    val cloud=n.app.account.state.collectAsStateWithLifecycle().value.cloud ?: return null
    if(p===n.roots[1])return CloudRoute(CloudKind.CHARTS,owner=cloud.owner)
    return p.cloud?.takeIf {
        it.owner==cloud.owner && it.kind!=CloudKind.LIBRARY && it.kind!=CloudKind.LYRIC
    }
}

@Composable
internal fun RefreshAction(route:CloudRoute) {
    val n=nav
    val cloud=n.app.account.state.collectAsStateWithLifecycle().value.cloud ?: return
    if(route.owner!=cloud.owner)return
    val page by cloud.page(route).collectAsStateWithLifecycle()
    val busy=page.loading
    val haptics=LocalHapticFeedback.current
    val feedback=prefs.on("haptic")
    val spin=remember(route) { Animatable(0f) }
    val reduced=colors.reduced
    LaunchedEffect(busy,reduced) {
        if(reduced)spin.snapTo(0f)
        else if(busy){
            while(true){
                spin.animateTo(360f,tween(((360f-spin.value)*2.2f).toInt().coerceAtLeast(1),easing=LinearEasing))
                spin.snapTo(0f)
            }
        } else if(spin.value>0f) {
            spin.animateTo(360f,tween(255,easing=LinearOutSlowInEasing))
            spin.snapTo(0f)
        }
    }
    val click:()->Unit={
        if(!cloud.page(route).value.loading) {
            if(feedback)haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            cloud.load(route,refresh=true)
        }
    }
    val glyph:@Composable ()->Unit={
        Icon(CouiAppIcons.Outlined.Refresh,if(busy)"正在刷新" else "刷新",
            Modifier.size(23.dp).graphicsLayer { rotationZ=spin.value },colors.ink)
    }
    if(Build.VERSION.SDK_INT>=34 && LocalPageSource.current!=null){
        TopAppBarButtonGroup { TopAppBarButton(onClick=click,enabled=!busy) { glyph() } }
    } else Box(Modifier.size(48.dp).press(click=click),contentAlignment=Alignment.Center) {
        Box(Modifier.size(40.dp).glass(),contentAlignment=Alignment.Center) { glyph() }
    }
}

// The COUI toolbar provides the already blurred backdrop to SearchBar.
@Composable
internal fun PlaylistFilter(page:Page,travel:Dp,collapse:Float) {
    val route=page.cloud ?: return
    val isDirectory=route.kind in listOf(CloudKind.LISTS,CloudKind.CHARTS,CloudKind.RECOMMEND,CloudKind.RADAR)
    val placeholder=if(isDirectory)"搜索歌单" else "搜索歌曲、歌手或专辑"
    val backdrop=LocalPageSource.current
    val keyboard=LocalSoftwareKeyboardController.current
    val pinAt=with(androidx.compose.ui.platform.LocalDensity.current){travel.roundToPx()}
    val expanded=page.filtering
    val change:(String)->Unit=page::changeFilter
    val open:(Boolean)->Unit={ value->
        if(value)page.openFilter(pinAt)
        else {
            keyboard?.hide()
            page.closeFilter()
        }
    }
    // Match the list spacer until the title collapses. Keeping one search
    // field mounted preserves focus across the final pixel of the scroll.
    Spacer(Modifier.height(travel*(1f-collapse)))
    Box(Modifier.fillMaxWidth().height(filterHeight)) {
        if(Build.VERSION.SDK_INT>=31 && backdrop!=null) {
            val state=rememberCouiSearchBarState(expanded,page.filterPreview)
            SearchBar(state=state,query=page.filter,onQueryChange=change,onExpandedChange=open,
                placeholder=placeholder,cancelText="取消",clearDescription="清除筛选",shadowProgress=collapse*.42f,
                colors=CouiSearchBarDefaults.colors(colors.dark).copy(foreground=colors.ink,
                    fallbackBackground=colors.tag),onSearch={keyboard?.hide()})
        } else {
            Row(Modifier.padding(horizontal=16.dp).height(52.dp),verticalAlignment=Alignment.CenterVertically) {
                Field(page.filter,placeholder,Modifier.weight(1f)
                    .onFocusChanged { if(it.isFocused)page.openFilter(pinAt) },{keyboard?.hide()},change)
                if(expanded)Label("取消",14,mod=Modifier.padding(start=8.dp).background(colors.card,CircleShape)
                    .press {open(false)}.padding(horizontal=16.dp,vertical=11.dp))
            }
        }
    }
}

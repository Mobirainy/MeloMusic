@file:Suppress("DEPRECATION")
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.melo.music

import android.content.*
import android.os.Build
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


import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.ui.graphics.drawscope.rotate

private val chartColors=listOf(0xff838cff to 0xff4840b3,0xff63d5a4 to 0xff0b9371,
    0xff61d6ee to 0xff1578cb,0xffff9190 to 0xffda3c68,0xffa8bfd3 to 0xff486889,0xffefb979 to 0xffbc6b45)
private fun tonesFor(name:String,position:Int)=when {
    "飙升" in name->0
    "新歌" in name->1
    "原创" in name->2
    "热歌" in name->3
    "古风" in name->4
    else->position % chartColors.size
}
internal fun plays(count:Long):String=when {
    count>=100_000_000->"%.1f 亿".format(java.util.Locale.CHINA,count/100_000_000.0)
    count>=10_000->"%.1f 万".format(java.util.Locale.CHINA,count/10_000.0)
    else->count.toString()
}

@Composable private fun Chart(chart:CloudPlaylist,position:Int,mod:Modifier) {
    val n=nav
    val pair=chartColors[tonesFor(chart.name,position)]
    Card(mod,{n.online(CloudKind.DETAIL,chart.id,chart.name)}) {
        Column(Modifier.padding(10.dp)){
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))) {
                Canvas(Modifier.fillMaxSize()){
                    drawRect(Brush.linearGradient(listOf(Color(pair.first),Color(pair.second))))
                    rotate(-34f){
                        val w=size.width
                        for(i in -1..5){
                            drawRoundRect(Color.White.copy(alpha=.11f),Offset(i*w*.24f,w*(.42f-.14f*(i%3))),Size(w*.18f,w*1.1f),CornerRadius(w*.1f))
                            drawRoundRect(Color.White.copy(.055f),Offset(i*w*.24f,-w*.55f),Size(w*.18f,w*.74f),CornerRadius(w*.1f))
                        }
                    }
                }
                Label(chart.name,if(chart.name.length>7)17 else 22,Color.White,FontWeight.Black,
                    Modifier.align(Alignment.Center).padding(horizontal=8.dp,vertical=16.dp),lines=2,align=TextAlign.Center)
                chart.plays?.let {
                    Row(Modifier.align(Alignment.BottomEnd).padding(7.dp).background(Color.Black.copy(.28f),CircleShape)
                        .padding(horizontal=7.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PlayArrow,null,Modifier.size(13.dp),Color.White)
                        Label(plays(it),11,Color.White)
                    }
                }
            }
            Gap(8);Label(chart.name,15,weight=FontWeight.Bold);Gap(2)
            Label(chart.description.ifBlank{chart.creator.ifBlank {"网易云音乐"}},12,colors.muted,FontWeight.Medium);Gap(3)
        }
    }
}

@Composable internal fun Unavailable(page:CloudPage,cloud:CloudLibrary,kind:CloudKind){
    val retry={cloud.load(CloudRoute(kind),refresh=true)}
    when{
        page.loading||!page.loaded->Column(Modifier.fillMaxWidth().padding(14.dp)){
            repeat(2){i->
                if(i>0)Gap(12)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.size(44.dp).background(colors.tag,RoundedCornerShape(11.dp)))
                    Column(Modifier.padding(start=12.dp)){
                        Box(Modifier.fillMaxWidth(.7f).height(12.dp).background(colors.tag,CircleShape))
                        Gap(7)
                        Box(Modifier.fillMaxWidth(.38f).height(10.dp).background(colors.tag,CircleShape))
                    }
                }
            }
        }
        page.error.isNotBlank()->Empty("暂时无法读取",page.error,"重试",retry)
        else->Empty("暂时没有"+kind.title,action="刷新",click=retry)
    }
}

@Composable private fun SignInCard(login:AccountState,section:String){
    val n=nav
    val checking=login.stage==LoginStage.LOADING
    val offline=login.stage==LoginStage.OFFLINE
    Gap(10)
    Card(click={n.go("账号登录")}){
        Row(Modifier.fillMaxWidth().padding(15.dp),verticalAlignment=Alignment.CenterVertically){
            Image(painterResource(R.drawable.brand),null,Modifier.size(66.dp).clip(RoundedCornerShape(14.dp)),contentScale=ContentScale.Crop)
            Column(Modifier.weight(1f).padding(horizontal=13.dp)){
                Label("网易云音乐",12,colors.soft)
                Gap(3)
                Label(when {checking->"正在连接账号";offline->"重新验证账号";else->"扫码登录"},18,weight=FontWeight.Bold)
                Gap(3)
                Label(section,12,colors.muted,lines=2)
            }
            Arrow()
        }
    }
    if(login.notice.isNotBlank())Label(login.notice,12,colors.muted,mod=Modifier.padding(12.dp),lines=4)
}

@Composable private fun UserCard(login:AccountState){
    val n=nav
    val user=login.profile
    Gap(10)
    Card(click={n.go("账号登录")}){
        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically){
            AccountAvatar(user?.avatar)
            Column(Modifier.weight(1f).padding(horizontal=13.dp)){
                Label(user?.nickname?:"网易云音乐",18,weight=FontWeight.Bold)
                Gap(4)
                Label(when {
                    login.stage==LoginStage.OFFLINE->"重新验证账号"
                    user!=null->"网易云 ID  "+user.id
                    login.stage==LoginStage.LOADING->"正在验证"
                    else->"扫码登录"
                },13,colors.muted,FontWeight.Medium)
                user?.membership?.let {Label(it,12,colors.soft)}
            }
            Arrow()
        }
        if(user!=null){
            val info=listOfNotNull(user.following?.let{it to "关注"},user.followers?.let{it to "粉丝"},user.level?.let{it to "等级"})
            if(info.isNotEmpty()){
                Rule()
                Row(Modifier.fillMaxWidth().padding(vertical=15.dp)){
                    info.forEach { (count,label)->
                        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                            Label(count.toString(),21,weight=FontWeight.Black);Label(label,12,colors.muted)
                        }
                    }
                }
            }
            user.listens?.let {
                Label("累计听歌 "+it+" 首",13,colors.soft,mod=Modifier.padding(start=16.dp,bottom=15.dp))
            }
        }
    }
    Gap(16)
}

private fun LazyListScope.home(p:Page,n:Nav,cloud:CloudLibrary,radar:CloudPage,recs:CloudPage,day:CloudPage,hot:CloudPage,recent:CloudPage){
    item("radar"){
        if(radar.lists.isEmpty()){
            Section("私人雷达")
            Card{Unavailable(radar,cloud,CloudKind.RADAR)}
        }else CloudRadar(radar.lists.first(),cloud)
    }
    item("recommend"){
        Section("推荐歌单","全部"){n.online(CloudKind.RECOMMEND)}
        if(recs.lists.isEmpty())Card{Unavailable(recs,cloud,CloudKind.RECOMMEND)}
        else CloudStrip(recs,cloud,p.horizontal)
    }
    item("daily"){
        Section("每日推荐")
        Card{
            val tracks=day.tracks
            if(tracks.isEmpty())Unavailable(day,cloud,CloudKind.DAILY)
            else{
                Row(Modifier.fillMaxWidth().press {n.online(CloudKind.DAILY)}.padding(14.dp),verticalAlignment=Alignment.CenterVertically){
                    Box{
                        Cover(tracks.first(),Modifier.size(78.dp),14.dp)
                        Box(Modifier.size(48.dp).align(Alignment.BottomEnd).press {n.vm.play(tracks)},contentAlignment=Alignment.BottomEnd) {
                            Icon(Icons.Rounded.PlayArrow,"播放每日推荐",Modifier.padding(4.dp).background(colors.highlight,CircleShape).padding(5.dp).size(21.dp),Color.White)
                        }
                    }
                    Column(Modifier.weight(1f).padding(horizontal=12.dp)){
                        Label(LocalDate.now().format(DateTimeFormatter.ofPattern("M 月 d 日")),19,weight=FontWeight.Bold)
                        Gap(4);Label("根据你的口味推荐 "+tracks.size+" 首",12,colors.muted,lines=2)
                    }
                    Arrow()
                }
                Rule()
                tracks.take(4).forEachIndexed {i,s->Track(s,i+1){n.playCloud(tracks,s)}}
                if(tracks.size>4)Entry("查看更多",value=tracks.size.toString()+" 首"){n.online(CloudKind.DAILY)}
                Gap(6)
            }
        }
    }
    item("hot"){
        Section("热门榜单","全部"){n.selectPage(1)}
        Card{
            if(hot.lists.isEmpty())Unavailable(hot,cloud,CloudKind.CHARTS)
            else hot.lists.take(3).forEach {CloudListRow(it,cloud.owner)}
        }
    }
    item("recent"){
        Section("最近播放","全部"){n.online(CloudKind.RECENT)}
        Card{
            if(recent.tracks.isEmpty())Unavailable(recent,cloud,CloudKind.RECENT)
            else recent.tracks.take(5).forEach {s->Track(s){n.playCloud(recent.tracks,s)}}
        }
    }
}

@Composable fun pageItems(p:Page):LazyListScope.()->Unit {
    val n=nav
    val login by n.app.account.state.collectAsStateWithLifecycle()
    val cloud=login.cloud
    p.cloud?.let {return cloudPage(p,it,cloud)}
    if(p===n.roots[2])return {
        item("user"){UserCard(login)}
        item("links"){ProfileLinks()}
    }
    if(p !in n.roots)return settingsItems(p)
    if(cloud==null)return {
        item {SignInCard(login,if(p===n.roots[1])"登录后查看网易云榜单" else "登录后按页读取歌单与每日推荐")}
        if(p===n.roots[0])item {
            Section("我的音乐")
            Card{
                Entry("我喜欢的音乐",icon=MeloIcons.Filled.Favorite,tint=red){n.online(CloudKind.LIKED)};Rule(53)
                Entry("我的歌单",icon=MeloIcons.Filled.Photo){n.online(CloudKind.LISTS)};Rule(53)
                Entry("最近播放",icon=MeloIcons.Filled.Volume){n.online(CloudKind.RECENT)}
            }
        }
    }
    val charts=cloud.observe(CloudKind.CHARTS)
    if(p===n.roots[1]){
        val rows=remember(charts.lists){charts.lists.chunked(2)}
        return {
            item { Section("网易云音乐") }
            if(rows.isEmpty())item{Card{Unavailable(charts,cloud,CloudKind.CHARTS)}}
            itemsIndexed(rows,key={_,row->row.first().id}){i,row->
                Row(Modifier.fillMaxWidth().padding(bottom=12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    row.forEachIndexed {j,chart->Chart(chart,i*2+j,Modifier.weight(1f))}
                    if(row.size==1)Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    val radar=cloud.observe(CloudKind.RADAR)
    val recs=cloud.observe(CloudKind.RECOMMEND)
    val daily=cloud.observe(CloudKind.DAILY)
    val recent=cloud.observe(CloudKind.RECENT)
    return {home(p,n,cloud,radar,recs,daily,charts,recent)}
}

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


import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.sheet.BottomSheet

@Composable fun Panels(){
    val n=nav
    val showing=remember { mutableStateOf(false) }
    var last by remember { mutableStateOf("") }
    LaunchedEffect(n.sheet) {
        if(n.sheet.isNotEmpty())last=n.sheet
        showing.value=n.sheet.isNotEmpty()
    }
    val name=n.sheet.ifEmpty {last}
    val height=with(LocalDensity.current){(LocalWindowInfo.current.containerSize.height*.66f).toDp().coerceAtLeast(160.dp)}
    val queue=name=="播放队列"
    if(Build.VERSION.SDK_INT>=31){
        BottomSheet(visible=showing,onDismissRequest={n.sheet=""},backdrop=LocalWindowSource.current,
            sheetHeight=if(queue)height else null,showDragHandle=true,nestedScrollEnabled=true,
            scrollableContent=!queue,dark=colors.dark){
            if(queue)QueuePanel()else PanelContent(name)
        }
    }else if(n.sheet.isNotBlank()){
        androidx.compose.material3.ModalBottomSheet(onDismissRequest={n.sheet=""},containerColor=colors.card){
            if(queue) Box(Modifier.height(height)){QueuePanel()}
            else Column(Modifier.verticalScroll(rememberScrollState())){PanelContent(name)}
        }
    }
    n.prompt?.let { prompt->
        var text by remember(prompt){mutableStateOf(prompt.initial?:"")}
        val dismiss={n.prompt=null}
        val confirm={n.prompt=null;prompt.submit(text)}
        val field:@Composable ()->Unit={if(prompt.initial!=null)Field(text,"请输入内容"){text=it.take(72)}}
        if(Build.VERSION.SDK_INT>=31)com.itos.coui.dialog.Dialog(onDismissRequest=dismiss,
            title=prompt.title,message=prompt.text.ifEmpty {null},dark=colors.dark,
            confirmAction=CouiDialogAction(prompt.confirm,confirm),dismissAction=CouiDialogAction("取消",dismiss)){
            field()
        } else androidx.compose.material3.AlertDialog(onDismissRequest=dismiss,title={Label(prompt.title,19)},
            text={Column{Label(prompt.text,lines=20);field()}},confirmButton={Pill(prompt.confirm,confirm)},dismissButton={Pill("取消",dismiss)})
    }
}

@Composable private fun QueuePanel(){
    val d=deck;val n=nav;val cloud=n.app.account.state.collectAsStateWithLifecycle().value.cloud
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    var moving by remember{mutableIntStateOf(-1)}
    var delta by remember { mutableFloatStateOf(0f) }
    val step=with(LocalDensity.current){56.dp.toPx()}
    LaunchedEffect(Unit){list.scrollToItem((d.index-2).coerceAtLeast(0))}
    Column(Modifier.fillMaxSize().padding(horizontal=12.dp)){
        Row(verticalAlignment=Alignment.CenterVertically) {
            Label("播放队列  "+d.ids.size,19,mod=Modifier.weight(1f).padding(start=6.dp))
            Glyph(Icons.Rounded.MyLocation,"定位当前歌曲",21){scope.launch {list.animateScrollToItem((d.index-2).coerceAtLeast(0))}}
            Glyph(MeloIcons.Outlined.Delete,"清空队列",22){
                n.prompt=Prompt("清空播放队列？","将停止当前播放",confirm="清空"){n.sheet="";n.vm.clear()}
            }
        }
        Row(Modifier.fillMaxWidth().press {n.vm.mode()}.padding(7.dp),verticalAlignment=Alignment.CenterVertically) {
            Label(modes[d.mode]+"  ›",13,colors.soft);Spacer(Modifier.weight(1f));Label("长按拖动排序",12,colors.muted)
        }
        LazyColumn(Modifier.weight(1f),state=list) {
            itemsIndexed(d.ids){i,id->
                val s=cloud?.lookup(id)
                val current=i==d.index
                Row(Modifier.fillMaxWidth().height(56.dp).graphicsLayer {translationY=if(moving==i)delta else 0f}
                    .background(if(current||moving==i)colors.highlight.copy(.22f)else Color.Transparent,RoundedCornerShape(13.dp))
                    .pointerInput(i,d.ids.size){
                        detectDragGesturesAfterLongPress(onDragStart={moving=i;delta=0f},onDragEnd={
                            val dest=(i+(delta/step).roundToInt()).coerceIn(d.ids.indices)
                            n.vm.move(i,dest);moving=-1;delta=0f
                        },onDragCancel={moving=-1;delta=0f}) { change,amt ->change.consume();delta+=amt.y }
                    }.clickable {n.vm.choose(i)}.padding(start=10.dp),verticalAlignment=Alignment.CenterVertically){
                    Icon(if(current)Icons.Rounded.GraphicEq else Icons.Rounded.DragHandle,null,Modifier.size(18.dp),colors.soft)
                    Column(Modifier.weight(1f).padding(horizontal=11.dp)){
                        Label(s?.title?:"曲目暂不可用",15);Label(s?.artist?:"请刷新当前页面",12,colors.muted)
                    }
                    Glyph(Icons.Rounded.Close,"移除",19,colors.muted){n.vm.remove(i)}
                }
            }
        }
    }
}
@Composable private fun PanelContent(name:String){
    val n=nav;val s=n.target
    Column(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=10.dp)) {
        Label(if(name=="更多")s?.title?:name else name,19,mod=Modifier.padding(horizontal=16.dp,vertical=10.dp))
        if(name=="更多"&&s!=null) {
            Entry("下一首播放",icon=Icons.Rounded.SkipNext){n.vm.add(s,true);n.sheet=""}
            Entry("添加至队列",icon=Icons.Rounded.QueueMusic){n.vm.add(s,false);n.sheet=""}
            Rule()
            Entry("歌曲详情",icon=Icons.Outlined.Info){n.sheet="歌曲详情"}
            Entry("查看歌手",s.artist,MeloIcons.Filled.UserCircle){n.online(CloudKind.ARTIST,s.artist,s.artist)}
            Entry("查看专辑",s.album,MeloIcons.Filled.Album){n.online(CloudKind.ALBUM,s.album,s.album)}
            Entry("查看网易云歌词",icon=Icons.Rounded.Lyrics){n.online(CloudKind.LYRIC,s.id)}
            Entry("定时关闭",icon=Icons.Rounded.Timer){n.sheet="定时关闭"}
            Entry("音频输出设备",icon=Icons.Rounded.Speaker){n.sheet="";n.output()}
            Entry("分享歌曲信息",icon=MeloIcons.Filled.Share){n.sheet="";n.share(s)}
            Entry("播放设置",icon=Icons.Rounded.Tune){n.go("播放与音频")}
        }else if(name=="歌曲详情"&&s!=null){
            Label(s.title,20,mod=Modifier.padding(16.dp),lines=4)
            listOf("歌手" to s.artist,"专辑" to s.album,"来源" to s.type,"时长" to clock(s.duration),
                "播放权限" to "按网易云音乐实时核验").forEach { (title,v)->
                Label(title+"    "+v,15,colors.soft,mod=Modifier.padding(16.dp),lines=6)
            }
        }else if(name=="定时关闭"){
            listOf(0,5,10,15,30,45,60,90,120).forEach {min->
                Entry(if(min==0)"关闭定时" else min.toString()+" 分钟"){n.vm.sleep(min);n.sheet=""}
            }
        }else if(name=="歌词选项"){
            NumberOption("歌词字号","font",26,18,34,1," sp")
            NumberOption("歌词模糊","fog",3,0,8)
            NumberOption("时间偏移","offset",0,-8000,8000,100," ms")
            Toggle("显示翻译","translation")
        }
    }
}

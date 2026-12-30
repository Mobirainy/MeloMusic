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

import android.graphics.Bitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.itos.coui.switch.CouiSwitchDefaults

val accents=linkedMapOf("樱花粉" to 0xfff5afc1,"天空蓝" to 0xff78b6ff,"薄荷绿" to 0xff62cba5,
    "薰衣草紫" to 0xffb69bf4,"珊瑚橙" to 0xffff866c,"经典黑" to 0xff161616)
val red=Color(0xfff04438)
val blue=Color(0xff4387f8)
class Palette(val dark:Boolean,val pref:Prefs) {
    val bg=if(dark)Color(0xff101113)else Color(0xfff0f1f3)
    val card=if(dark)Color(0xff1c1d20)else Color.White
    val ink=if(dark)Color(0xfff5f5f5)else Color(0xff080808)
    val soft=if(dark)Color(0xffc2c2c2)else Color(0xff404040)
    val muted=if(dark)Color(0xff939393)else Color(0xff737373)
    val line=if(dark)Color(0xff2b2c30)else Color(0xffececec)
    val tag=if(dark)Color(0xff292b30)else Color(0xffe3e4e6)
    val accent=Color(accents[pref.opt("accent","樱花粉")]?:pref.opt("custom").toLongOrNull()?:0xfff5afc1)
    val highlight=if(dark&&accent.luminance()<.12f)Color(0xffdfdfdf)else accent
    val reduced=pref.on("reduce",false)||!android.animation.ValueAnimator.areAnimatorsEnabled()
    fun time(ms:Int)=if(reduced)1 else ms*100/pref.num("motion",100)
}
val LocalPalette=staticCompositionLocalOf<Palette>{error("没有主题")}
val colors:Palette @Composable get()=LocalPalette.current
val prefs:Prefs @Composable get()=colors.pref
val LocalNav=staticCompositionLocalOf<Nav>{error("没有页面状态")}
val nav:Nav @Composable get()=LocalNav.current
val LocalDeck=compositionLocalOf { Deck() }
val deck:Deck @Composable get()=LocalDeck.current
val LocalPageSource=staticCompositionLocalOf<CouiBackdrop?>{null}
val LocalWindowSource=staticCompositionLocalOf<CouiBackdrop?>{null}

@Composable
fun Label(text:String,size:Int=15,color:Color=colors.ink,weight:FontWeight=FontWeight.Medium,
          mod:Modifier=Modifier,lines:Int=1,align:TextAlign=TextAlign.Start) {
    Text(text,mod,color,fontSize=size.sp,fontFamily=androidx.compose.ui.text.font.FontFamily.Default,fontWeight=weight,maxLines=lines,overflow=TextOverflow.Ellipsis,
        textAlign=align,lineHeight=(size*1.34f).sp,letterSpacing=0.sp)
}
@Composable
fun Modifier.press(long:(()->Unit)?=null,click:()->Unit):Modifier {
    val source=remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if(down&&!colors.reduced).94f else 1f,tween(colors.time(if(down)100 else 140),easing=LinearOutSlowInEasing))
    val haptic=LocalHapticFeedback.current
    val feedback=prefs.on("haptic")
    return graphicsLayer { scaleX=scale;scaleY=scale }.combinedClickable(interactionSource=source,
        indication=null,onLongClick=long,onClick={
            if(feedback) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            click()
        })
}
@Composable
fun Glyph(icon:ImageVector,desc:String,size:Int=23,tint:Color=colors.ink,mod:Modifier=Modifier,click:()->Unit) {
    Box(mod.sizeIn(minWidth=48.dp,minHeight=48.dp).press(click=click),contentAlignment=Alignment.Center) {
        Icon(icon,desc,Modifier.size(size.dp),tint=tint)
    }
}
@Composable
fun Card(mod:Modifier=Modifier,click:(()->Unit)?=null,content:@Composable ColumnScope.()->Unit){
    Column(mod.fillMaxWidth().then(if(click!=null)Modifier.press(click=click) else Modifier)
        .clip(RoundedCornerShape(20.dp)).background(colors.card),content=content)
}
@Composable
fun Section(label:String,detail:String="",click:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().padding(start=8.dp,end=8.dp,top=17.dp,bottom=8.dp)
        .then(if(click!=null)Modifier.press(click=click) else Modifier),verticalAlignment=Alignment.CenterVertically){
        Label(label,13,colors.soft,mod=Modifier.weight(1f))
        if(detail.isNotEmpty())Label(detail,12,colors.muted,FontWeight.Medium)
        if(click!=null)Icon(MeloIcons.Filled.Next,null,Modifier.size(16.dp),colors.muted)
    }
}
@Composable fun Gap(dp:Int=14)=Spacer(Modifier.height(dp.dp))
@Composable fun Rule(start:Int=16)=Box(Modifier.fillMaxWidth().padding(start=start.dp,end=14.dp).height(.6.dp).background(colors.line))
@Composable fun Arrow()=Icon(MeloIcons.Filled.Next,null,Modifier.size(20.dp),colors.soft)
@Composable
fun Entry(label:String,value:String="",icon:ImageVector?=null,tint:Color=blue,
          arrow:Boolean=true,subtitle:String="",end:(@Composable ()->Unit)?=null,click:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).press(click=click).padding(horizontal=16.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically){
        if(icon!=null){Icon(icon,null,Modifier.size(23.dp),tint);Spacer(Modifier.width(13.dp))}
        Column(Modifier.weight(1f)){
            Label(label,16)
            if(subtitle.isNotEmpty())Label(subtitle,12,colors.muted,FontWeight.Medium,lines=4)
        }
        if(value.isNotBlank())Label(value,13,colors.muted,FontWeight.Medium,Modifier.widthIn(max=132.dp))
        if(end!=null)end() else if(arrow)Arrow()
    }
}
@Composable
fun Toggle(title:String,key:String,default:Boolean=true){
    val n=nav;val checked=prefs.on(key,default)
    val change={ b:Boolean->n.set(key,b) }
    Entry(title,end={
        if(Build.VERSION.SDK_INT>=31)com.itos.coui.switch.Switch(checked=checked,onCheckedChange=change,dark=colors.dark,
            colors=CouiSwitchDefaults.colors(colors.highlight,colors.dark),hapticFeedbackEnabled=prefs.on("haptic"))
        else androidx.compose.material3.Switch(checked,change,colors=androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor=colors.highlight))
    }){change(!checked)}
}
@Composable
fun Modifier.glass(shape:Shape=CircleShape,source:CouiBackdrop?=LocalPageSource.current):Modifier {
    val c=colors
    val tint=c.card.copy(alpha=(prefs.num("opacity",if(c.dark)78 else 68)/100f).coerceIn(.28f,.99f))
    val radius=with(LocalDensity.current){prefs.num("blur",26).dp.toPx()}
    val base=shadow(4.dp,shape,ambientColor=Color.Black.copy(.16f),spotColor=Color.Black.copy(.1f))
        .border(.7.dp,Color.White.copy(if(c.dark).19f else .74f),shape)
    return if(Build.VERSION.SDK_INT>=31 && source!=null && radius>0)
        base.drawCouiBackdrop(source,{shape},{blur(radius)},onDrawSurface={drawRect(tint)})
    else base.clip(shape).background(tint.copy(.94f))
}
@Composable
fun Empty(title:String,desc:String="",action:String="",click:(()->Unit)?=null) {
    Column(Modifier.fillMaxWidth().padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally){
        Label(title,16,lines=2,align=TextAlign.Center)
        if(desc.isNotBlank()){Gap(6);Label(desc,13,colors.muted,FontWeight.Medium,lines=10,align=TextAlign.Center)}
        if(click!=null){Gap(12);Pill(action,click)}
    }
}
@Composable
fun Pill(title:String,click:()->Unit) {
    val c=colors
    Box(Modifier.heightIn(min=48.dp).press(click=click),contentAlignment=Alignment.Center){
        Label(title,14,c.card,mod=Modifier.background(c.ink,CircleShape).padding(horizontal=19.dp,vertical=10.dp))
    }
}

data class Artwork(val bitmap:ImageBitmap?,val tones:List<Color>)
private fun tones(id:String):List<Color>{
    val h=(id.hashCode() and 65535)%360f
    return listOf(Color.hsv(h,.59f,.85f),Color.hsv((h+48)%360,.7f,.59f),Color.hsv((h+328)%360,.42f,.97f),
        Color.hsv((h+25)%360,.38f,.88f),Color.hsv((h+310)%360,.72f,.49f))
}
internal fun extract(b:Bitmap):List<Color>{
    val sample=Bitmap.createScaledBitmap(b,30,30,true)
    val pixels=IntArray(900);sample.getPixels(pixels,0,30,0,0,30,30)
    val clusters=pixels.groupBy { it and 0x00e0e0e0 }.values.sortedByDescending { it.size }
    val candidates=clusters.filter { it.size>=4 }.ifEmpty { clusters.take(12) }
    val top=mutableListOf(Color(clusters.first().first()))
    fun distance(a:Color,b:Color):Float = (a.red-b.red).pow(2)+(a.green-b.green).pow(2)+(a.blue-b.blue).pow(2)
    repeat(4) {
        val next=candidates.maxBy { group->
            val pixel=Color(group.first())
            top.minOf { distance(it,pixel) } * ln(1f+group.size)
        }
        top.add(Color(next.first()))
    }
    return List(5){top[it%top.size]}
}
@Composable
fun art(s:Song?,big:Boolean=false):Artwork {
    val store=nav.app.covers
    val url=remember(s?.image,big){coverAddress(s?.image,big)}
    val placeholder=remember(s?.album,s?.id){
        Artwork(null,tones(s?.album?.takeUnless {it=="未知专辑"} ?: s?.id.orEmpty()))
    }
    if(url==null)return placeholder
    return key(url,big) {
        val display by produceState(remember {
            store.peek(url)?.artwork ?: (if(big)coverAddress(s?.image,false)?.let(store::peek)?.artwork else null) ?: placeholder
        },url) {
            store.load(url,big)?.let {value=it.artwork}
        }
        display
    }
}
fun DrawScope.pattern(p:List<Color>,seed:Int) {
    val w=size.width;val h=size.height
    drawRect(Brush.linearGradient(listOf(p[0],p[1])))
    rotate((seed%160).toFloat()) {
        drawCircle(Brush.radialGradient(listOf(p[2],p[2].copy(0f)),Offset(w*.68f,h*.34f),w*.64f),w*.66f,Offset(w*.68f,h*.34f))
        for(i in 0..11) {
            val x=w*(.16f+i*.045f)
            drawOval(Color.White.copy(.23f),Offset(x-w*.59f,-h*.13f),Size(w*1.3f,h*1.23f),
                style=androidx.compose.ui.graphics.drawscope.Stroke(w*.003f))
        }
    }
}
@Composable
fun Cover(s:Song?,mod:Modifier,radius:Dp=11.dp,big:Boolean=false,display:Artwork=art(s,big)){
    Box(mod.clip(RoundedCornerShape(radius)),contentAlignment=Alignment.Center) {
        if(display.bitmap!=null)Image(display.bitmap,s?.album,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else {
            Canvas(Modifier.fillMaxSize()){pattern(display.tones,s?.title.hashCode())}
            Icon(Icons.Rounded.GraphicEq,null,Modifier.fillMaxSize(.4f),Color.White.copy(.87f))
        }
    }
}

@Composable
fun Like(s:Song,light:Boolean=false){
    val n=nav
    val account by n.app.account.state.collectAsStateWithLifecycle()
    val library=account.cloud
    val songId=s.cloud?.songId
    val pendingState=library?.likePending?.collectAsStateWithLifecycle()
    val heartsState=library?.heartStates?.collectAsStateWithLifecycle()
    // Observe the shared maps, but only invalidate this heart when its own two values change.
    // Reading the Set/Map directly here recomposed every visible Like for every single tap.
    val pending by remember(songId,pendingState){
        derivedStateOf{songId!=null && pendingState?.value?.contains(songId)==true}
    }
    val liked by remember(songId,heartsState,s.cloud?.heart){
        derivedStateOf{heartsState?.value?.get(songId) ?: (s.cloud?.heart==true)}
    }
    val scale by animateFloatAsState(if(pending).9f else if(liked)1.12f else 1f,spring(.44f,450f))
    Glyph(if(liked)MeloIcons.Filled.Favorite else MeloIcons.Outlined.Favorite,"网易云红心状态",
        if(light)24 else 21,when{pending->colors.muted;liked->red;light->Color.White.copy(.82f);else->colors.soft},Modifier.scale(scale)){
        when{
            pending->Unit
            library!=null->library.setLiked(s,!liked)
            s.cloud!=null->n.prompt=Prompt(
                "需要登录网易云音乐","红心会直接保存在你的网易云账号中。登录后即可添加或取消喜欢。",confirm="去登录"){
                n.go("账号登录")
            }
            else->n.prompt=Prompt("仅支持网易云歌曲","这首歌没有关联网易云音乐，无法添加到云端喜欢。"){}
        }
    }
}
@Composable
fun Track(s:Song,rank:Int=0,click:()->Unit) {
    val n=nav
    Row(Modifier.fillMaxWidth().heightIn(min=62.dp).press({n.more(s)},click).padding(start=if(rank>0)8.dp else 14.dp,end=2.dp),
        verticalAlignment=Alignment.CenterVertically){
        if(rank>0)Label(rank.toString(),12,colors.muted,mod=Modifier.width(if(rank<100)23.dp else if(rank<1000)31.dp else 40.dp),align=TextAlign.Center)
        Cover(s,Modifier.size(44.dp),9.dp)
        Column(Modifier.weight(1f).padding(horizontal=10.dp,vertical=6.dp)){
            Label(s.title,15,if(deck.id==s.id)colors.highlight else colors.ink)
            Row(verticalAlignment=Alignment.CenterVertically){
                if(s.cloud?.playable==false)Label("受限  ",10,colors.muted)
                Label(s.artist,12,colors.muted,FontWeight.Medium)
            }
        }
        Label(clock(s.duration),12,colors.muted,FontWeight.Medium)
        Like(s)
    }
}

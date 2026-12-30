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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.itos.coui.backdrop.*
import kotlinx.coroutines.*
import kotlin.math.*


import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.*
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState

val backgrounds=listOf("深色流光","浅色流光","自动流光","封面模糊","静态渐变","纯色背景")
private val white=Color.White
private val low=white.copy(.82f)
@Composable
private fun Atmosphere(art:Artwork,mod:Modifier,scrubbing:Boolean){
    val c=colors
    val mode=prefs.num("light",0)
    val blurred=mode==3&&art.bitmap!=null&&Build.VERSION.SDK_INT>=31
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val flow=mode<3&&!c.reduced&&lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val speed=prefs.num("flow",20).coerceIn(12,30)
    val phase=remember { mutableFloatStateOf(0f) }
    // Only the very slow background is sampled at 30 Hz. Touch, lyrics and
    // shared artwork still render at the display's native refresh rate.
    LaunchedEffect(flow,speed,scrubbing) {
        if(!flow || scrubbing)return@LaunchedEffect
        var last=withFrameNanos{it}
        val step=(2.0*PI/(speed*1e9)).toFloat()
        while(isActive)withFrameNanos { t->
            val elapsed=t-last
            if(elapsed>=31_000_000L){
                phase.floatValue=(phase.floatValue+elapsed.coerceAtMost(100_000_000L)*step)%(2f*PI.toFloat())
                last=t
            }
        }
    }
    val tones=art.tones.map { animateColorAsState(it,tween(c.time(1050))) }
    val luminance=art.tones.map { it.luminance() }.average().toFloat()
    val shade by animateFloatAsState((when(mode){1->.15f;2->if(c.dark).38f else .2f;else->.32f}
        +luminance*.36f).coerceAtMost(.67f),tween(c.time(900)))
    Box(mod){
        if(blurred)Image(art.bitmap,null,Modifier.fillMaxSize().scale(1.28f).blur(42.dp),contentScale=ContentScale.Crop)
        // Render the soft light field to a small layer. Artwork, text and
        // transport controls are siblings and retain their original resolution.
        Box(Modifier.fillMaxSize().layout { measurable,constraints ->
            val w=constraints.maxWidth
            val h=constraints.maxHeight
            val div=if(w*h>2_500_000)5 else 4
            val p=measurable.measure(Constraints.fixed((w/div).coerceAtLeast(1),(h/div).coerceAtLeast(1)))
            layout(w,h){p.placeWithLayer(0,0) {
                transformOrigin=TransformOrigin(0f,0f)
                scaleX=w.toFloat()/p.width
                scaleY=h.toFloat()/p.height
                compositingStrategy=CompositingStrategy.Offscreen
            }}
        }.drawWithCache {
            val w=size.width
            val h=size.height
            val radius=max(w*.84f,h*.59f)
            val base=tones[1].value
            val brushes=tones.map { tone->
                val color=tone.value
                Brush.radialGradient(listOf(color,color.copy(.63f),color.copy(0f)),Offset.Zero,radius)
            }
            val vignette=Brush.verticalGradient(listOf(Color.Black.copy(.18f),Color.Transparent,Color.Black.copy(.24f)))
            onDrawBehind {
                if(!blurred){
                    drawRect(base)
                    if(mode!=5){
                        val t=phase.floatValue
                        for(i in brushes.indices){
                            val cx=(.5f+.51f*cos(t*(if(i%2==0)1 else -1)+i*2.48f))*w
                            val cy=(.12f+i*.19f+.22f*sin(t+i*1.76f))*h
                            translate(cx,cy){drawCircle(brushes[i],radius,Offset.Zero)}
                        }
                    }
                }
                drawRect(Color(0xff0b0917).copy(shade))
                drawRect(vignette)
            }
        })
    }
}
@Composable
private fun TransportRow(playing:Boolean,mod:Modifier){
    val n=nav
    val haptic=LocalHapticFeedback.current
    val feedback=prefs.on("haptic")
    fun skip(next:Boolean){
        if(feedback)haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        n.vm.skip(next)
    }
    Row(mod,verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(20.dp,Alignment.CenterHorizontally)){
        TrackSkipButton(false,white,26.dp,56.dp){skip(false)}
        PlayPauseButton(playing,white,42.dp,64.dp){
            if(feedback)haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            n.vm.toggle()
        }
        TrackSkipButton(true,white,26.dp,56.dp){skip(true)}
    }
}
// Mini-player spacing, content handoff, artwork flight and gestures adapted from
// RainMusic c221f524, HyperMiniPlayer / HyperPlayerLayer / HyperPlayerPage (AGPL-3.0).
@Composable
private fun ModeButton(){
    val n=nav
    val mode=deck.mode
    val reduced=colors.reduced
    Box(Modifier.size(48.dp).press{n.vm.mode()},contentAlignment=Alignment.Center){
        AnimatedContent(mode,transitionSpec={
            if(reduced)fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            else playerControlIconTransition()
        },label="playModeIcon"){ target->
            val vector=when(target){2->RepeatOneIcon;3->ShuffleIcon;else->RepeatAllIcon}
            Icon(vector,modes[target],Modifier.size(25.dp),if(target==0)low.copy(.62f)else low)
        }
    }
}
private fun Modifier.skipGesture(n:Nav)=pointerInput(n) {
    var total=0f
    detectHorizontalDragGestures(onDragStart={total=0f},onDragEnd={
        if(abs(total)>48.dp.toPx())n.vm.skip(total<0)
    }) { change,amount->change.consume();total+=amount }
}
@Composable private fun MiniTrackLine(title:String,size:Int,tint:Color){
    val c=colors
    AnimatedContent(targetState=title,transitionSpec={
        (slideInVertically(tween(c.time(280),easing=FastOutSlowInEasing)){it}+fadeIn(tween(c.time(170)))) togetherWith
            (slideOutVertically(tween(c.time(280),easing=FastOutSlowInEasing)){-it}+fadeOut(tween(c.time(140))))
    },label="miniTrack") {
        Text(it,color=tint,fontFamily=androidx.compose.ui.text.font.FontFamily.Default,fontWeight=FontWeight.Normal,
            fontSize=size.sp,lineHeight=(size*1.3f).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}
@Composable private fun MiniContent(song:Song,mod:Modifier){
    val n=nav;val d=deck
    val dark=colors.dark
    val primary=if(dark)Color(0xffececec) else Color(0xff1a1a1a)
    Row(mod.padding(start=14.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically){
        Spacer(Modifier.size(40.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).clipToBounds().padding(horizontal=2.dp)){
            MiniTrackLine(song.title,15,primary)
            MiniTrackLine(if(d.failure)"播放失败 · 点按重试" else if(d.buffering)"缓冲中…" else song.artist,
                12,if(dark)Color(0xff9a9a9a) else Color(0xff666666))
        }
        Spacer(Modifier.width(10.dp))
        PlayPauseButton(d.playing,primary,22.dp,44.dp){n.vm.toggle()}
        Glyph(Icons.Rounded.QueueMusic,"播放队列",24){n.sheet="播放队列"}
    }
}

@Composable
fun PlayerLayer(song:Song,w:Dp,h:Dp,bottom:Dp,top:Dp,reveal:State<Float>){
    val display=reveal.value
    val n=nav;val d=deck;val c=colors;val sheet=n.motion
    val t=sheet.progress.coerceIn(0f,1f)
    val canvas=art(song,true)
    val preview=remember(song.id){ mutableStateOf<Long?>(null) }
    val scrubbing by remember(preview){ derivedStateOf { preview.value!=null } }
    val density=LocalDensity.current
    val imeHeight=with(density){WindowInsets.ime.getBottom(this).toDp()}
    val base=maxOf(bottom,if(n.searching&&n.primary)imeHeight else 0.dp)
    val rest=if(Build.VERSION.SDK_INT>=34){
        if(WindowInsets.tappableElement.getBottom(density)>0)70.dp else 78.dp-bottom
    }else 72.dp
    val miniBottom=base+10.dp+rest*display
    val miniW=minOf(420.dp,w*.88f)
    val miniTop=h-miniBottom-52.dp
    val left=(w-miniW)/2
    val safeH=h-bottom
    val titleY=maxOf(top+6.dp,h*.072f)
    val center=(safeH*.44f).coerceAtLeast(titleY+70.dp)
    // RainMusic PortraitPlayerUi anchors PlayerTransport above navigation.
    // Use the 48dp seek hit box and measure upward from the function row,
    // keeping the thumb, labels and play button independent of cover size.
    val last=h-maxOf(bottom,16.dp)-28.dp
    val playY=last-60.dp
    val timeHeight=with(density){16.sp.toDp().coerceIn(16.dp,32.dp)}
    val progressY=playY-64.dp-timeHeight
    val coverMax=minOf(w*.93f,(minOf(center-titleY-55.dp,progressY-center-22.dp)*2).coerceAtLeast(64.dp))
    val currentWidth=if(d.playing||!prefs.on("zoom")) .833f else .711f
    val size by animateFloatAsState(currentWidth,if(c.reduced)snap() else spring(.76f,180f))
    val cover=minOf(coverMax,w*size*prefs.num("cover",100)/100f)
    SideEffect {
        with(density){
            sheet.windowWidth=w.toPx();sheet.windowHeight=h.toPx()
            sheet.coverRegion=Rect(((w-cover)/2).toPx(),(center-cover/2).toPx(),
                ((w+cover)/2).toPx(),(center+cover/2).toPx())
            sheet.timelineBounds=Rect(32.dp.toPx(),(progressY-24.dp).toPx(),
                (w-32.dp).toPx(),(progressY+48.dp).toPx())
            sheet.barBounds=Rect(left.toPx(),miniTop.toPx(),(left+miniW).toPx(),(miniTop+52.dp).toPx())
        }
    }
    val radius=if(t>.999f)0.dp else lerp(26.dp,0.dp,t)
    val x=lerp(left,0.dp,t)
    val y=lerp(miniTop,0.dp,t)
    val width=lerp(miniW,w,t)
    val height=lerp(52.dp,h,t)
    val thumb=lerp(40.dp,cover,t)
    val artX=lerp(left+34.dp,w/2,easeOutCubic(t))-thumb/2
    val artY=lerp(miniTop+26.dp,center,lerpF(easeInCubic(t),t,.4f))-thumb/2
    val alpha=easeInCubic((t-PlayerSheetSpec.ContentAppearStart)/(PlayerSheetSpec.ContentAppearEnd-PlayerSheetSpec.ContentAppearStart))
    val miniAlpha=1f-easeOutCubic(t/PlayerSheetSpec.MiniContentEnd)
    val shape=RoundedCornerShape(radius)
    val glass=if(t<PlayerSheetSpec.HandoffEnd)Modifier.glass(shape) else Modifier
    Box(Modifier.offset(x,y).size(width,height).then(glass)
        .then(if(t<.3f)Modifier.skipGesture(n).clickable(interactionSource=null,indication=null,
            onClickLabel="展开播放页"){n.expand(true)}
            else Modifier.pointerInput(Unit){awaitPointerEventScope{while(true)awaitPointerEvent()}}))

    val lyricProgress=n.lyricReveal
    var dragOrigin by remember {mutableFloatStateOf(0f)}
    var dragging by remember {mutableStateOf(false)}
    val pageWidth=with(density){w.toPx().coerceAtLeast(1f)}
    LaunchedEffect(n.lyric,n.lyricGesture,dragging,sheet.isMounted){
        if(n.lyricGesture)return@LaunchedEffect
        val target=if(n.lyric)1f else 0f
        if(!sheet.isMounted||c.reduced)n.lyricReveal=target
        else if(!dragging&&lyricProgress!=target){
            animate(lyricProgress,target,animationSpec=spring(.88f,350f,visibilityThreshold=.0005f)){
                value,_->n.lyricReveal=value.coerceIn(0f,1f)
            }
        }
    }
    val swipe=Modifier.draggable(orientation=Orientation.Horizontal,
        enabled=t>.998f&&!n.lyricGesture,state=rememberDraggableState{ delta->
            n.lyricReveal=(n.lyricReveal-delta/pageWidth).coerceIn(0f,1f)
        },onDragStarted={dragging=true;dragOrigin=lyricProgress},onDragStopped={velocity->
            dragging=false
            val moved=lyricProgress-dragOrigin
            n.lyric=when{
                velocity< -240f->true
                velocity>240f->false
                moved>0f->true
                moved<0f->false
                else->n.lyric
            }
        })

    if(t>.001f){
        Box(Modifier.fillMaxSize().drawWithCache {
            val visible=Rect(x.toPx(),y.toPx(),(x+width).toPx(),(y+height).toPx())
            val curve=Path().apply {addRoundRect(RoundRect(visible,CornerRadius(radius.toPx())))}
            onDrawWithContent { clipPath(curve){this@onDrawWithContent.drawContent()} }
        }.graphicsLayer {this.alpha=alpha}){
            Atmosphere(canvas,Modifier.fillMaxSize(),scrubbing)
            val drift=Modifier.graphicsLayer{translationY=y.toPx()}
            val headerAlpha=easeOutCubic((t-.1f)/.5f)
            Box(Modifier.fillMaxWidth().then(drift).padding(start=20.dp,end=20.dp,top=titleY).alpha(headerAlpha)
                .clickable(interactionSource=null,indication=null,onClickLabel="收起播放页"){n.expand(false)}) {
                Crossfade(song,animationSpec=tween(c.time(300))) { current->
                    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
                        Text(current.title,color=white,fontSize=22.sp,fontWeight=FontWeight.Bold,
                            lineHeight=28.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(if(d.failure)"播放失败 · 点按重试" else if(d.buffering)"缓冲中…" else current.artist,
                            color=low,fontSize=14.sp,fontWeight=FontWeight.Normal,lineHeight=20.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
            val lyricTop=titleY+58.dp
            Box(Modifier.offset(y=lyricTop).then(drift).fillMaxWidth()
                .height((progressY-lyricTop-19.dp).coerceAtLeast(60.dp)).then(swipe)){
                if(lyricProgress>0f) Lyrics(song,preview,Modifier.fillMaxSize()
                    .graphicsLayer {translationX=(1-lyricProgress)*this.size.width})
            }
            Timeline(song,preview,Modifier.offset(35.dp,progressY-24.dp).width((w-70.dp).coerceAtLeast(1.dp)).height(70.dp).then(drift))
            TransportRow(d.playing,Modifier.offset(y=playY-32.dp).fillMaxWidth().height(64.dp).then(drift))
            Row(Modifier.offset(20.dp,last-24.dp).width((w-40.dp).coerceAtLeast(1.dp)).height(48.dp).then(drift),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                ModeButton()
                Like(song,true)
                Glyph(Icons.Rounded.QueueMusic,"播放队列",26,low){n.sheet="播放队列"}
                Glyph(MeloIcons.Outlined.More,"更多操作",26,low){n.more(song)}
            }
        }
    }
    if(t<PlayerSheetSpec.MiniContentEnd){
        MiniContent(song,Modifier.offset(left,y).width(miniW).height(52.dp).alpha(miniAlpha))
    }
    val onLyrics=lyricProgress>=.999f
    val fromLyrics=onLyrics&&t<.999f
    if(!onLyrics||fromLyrics){
        val rounding=lerp(6.dp,15.dp,t)
        val coverMod=if(fromLyrics)Modifier.offset(left+14.dp,y+6.dp).size(40.dp).alpha(miniAlpha)
        else Modifier.offset(artX-w*lyricProgress,artY).size(thumb)
            .then(if(t>.998f)swipe.clickable(interactionSource=null,indication=null,onClickLabel="查看歌词"){n.lyric=true} else Modifier)
        Box(coverMod) {
            Crossfade(song,animationSpec=tween(c.time(400))) { track->
                Cover(track,Modifier.fillMaxSize().shadow(12.dp*t,RoundedCornerShape(rounding),spotColor=Color.Black.copy(.38f)),
                    rounding,true,if(track.id==song.id)canvas else art(track,true))
            }
        }
    }
}

@Composable private fun Timeline(song:Song,preview:MutableState<Long?>,mod:Modifier) {
    val n=nav
    val positionState=n.vm.position.collectAsStateWithLifecycle()
    if(Build.VERSION.SDK_INT>=33){
        val active=deck.playing
        val feedback=prefs.on("haptic")
        val haptic=LocalHapticFeedback.current
        Box(mod){
            PlayerCouiProgressBar(
                positionMs={positionState.value},durationMs=song.duration,playbackIteration=song.id to deck.index,
                enabled=n.full,playing=active,onPreview={preview.value=it},onSeek={ms->
                    if(feedback)haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if(n.vm.deck.value.id==song.id)n.vm.seek(ms)
                },
                modifier=Modifier.fillMaxWidth().semantics { contentDescription="播放进度" }
            )
            Row(Modifier.fillMaxWidth().offset(y=44.dp),horizontalArrangement=Arrangement.SpaceBetween){
                TimeLabel(positionState,preview)
                Label(clock(song.duration),12,low,FontWeight.Medium)
            }
        }
        return
    }
    var scrub by remember(song.id){mutableStateOf<Float?>(null)}
    val duration=song.duration.coerceAtLeast(1)
    val amount=scrub?: (positionState.value.toFloat()/duration).coerceIn(0f,1f)
    val thickness by animateFloatAsState(if(scrub!=null)8f else 4f,tween(140))
    val haptic=LocalHapticFeedback.current
    val enabled=prefs.on("haptic")
    Box(mod){
        Canvas(Modifier.fillMaxWidth().height(48.dp).semantics {
            contentDescription="播放进度"
            setProgress {n.vm.seek((it*duration).toLong());true}
            progressBarRangeInfo=ProgressBarRangeInfo(amount,0f..1f)
        }.pointerInput(duration,enabled){
            awaitEachGesture {
                val down=awaitFirstDown()
                if(enabled)haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                scrub=(down.position.x/size.width).coerceIn(0f,1f)
                down.consume()
                try {
                do {
                    val event=awaitPointerEvent()
                    val move=event.changes.first()
                    scrub=(move.position.x/size.width).coerceIn(0f,1f);preview.value=(duration*(scrub?:0f)).toLong();move.consume()
                }while(event.changes.any {it.pressed})
                scrub?.let { if(n.vm.deck.value.id==song.id)n.vm.seek((it*duration).toLong()) }
                }finally{scrub=null;preview.value=null}
            }
        }){
            val r=thickness.dp.toPx()
            val start=Offset(0f,center.y);val end=Offset(size.width*amount,center.y)
            drawLine(Color.Black.copy(.25f),start,Offset(size.width,center.y),r,StrokeCap.Round)
            if(amount>0)drawLine(white,start,end,r,StrokeCap.Round)
            if(amount>0)drawCircle(Brush.radialGradient(listOf(white.copy(.42f),Color.Transparent),end,r*2.5f),r*2.5f,end)
        }
        Row(Modifier.fillMaxWidth().offset(y=44.dp),horizontalArrangement=Arrangement.SpaceBetween){
            Label(clock((duration*amount).toLong()),12,low,FontWeight.Medium)
            Label(clock(duration),12,low,FontWeight.Medium)
        }
    }
}

@Composable private fun TimeLabel(position:State<Long>,preview:State<Long?>) {
    val seconds by remember(position,preview) { derivedStateOf { (preview.value ?: position.value)/1000L } }
    Label(clock(seconds*1000L),12,low,FontWeight.Medium)
}

@file:Suppress("DEPRECATION")
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.melo.music

import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.math.*

// Player lyric motion adapted from Mobirainy/RainMusic c221f524 (AGPL-3.0):
// LyricRowMotion.kt supplies the damped, interruptible per-row springs and the
// staggered settle; this view supplies RainMusic's pressure-free centering,
// timed blur, row emphasis, and secondary-line reveal around it.
@Composable
fun Lyrics(song:Song,preview:State<Long?>,mod:Modifier) {
    val n=nav
    val c=colors
    var attempt by remember(song.id){mutableIntStateOf(0)}
    val cloud=n.app.account.state.collectAsStateWithLifecycle().value.cloud
    val lyrics=key(song.id,cloud,attempt) {
        val data by produceState(cloud?.cachedLyrics(song.id) ?: CloudLyrics(message="正在读取歌词…")){
            value=cloud?.lyricsFor(song.id)?:CloudLyrics(message="请重新登录网易云音乐")
        }
        data
    }
    val lines=lyrics.lines
    // Collect the playback clock as a State object, but do not read its value in this
    // composition. Only the derived active-line index invalidates the lyric list.
    val posState = n.vm.position.collectAsStateWithLifecycle()
    val shift=prefs.num("offset",0)
    val scrubbing by remember(preview) { derivedStateOf { preview.value!=null } }
    val seek by n.vm.seekSerial.collectAsStateWithLifecycle()
    val idx by remember(lines,shift,posState){
        derivedStateOf{lines.active(posState.value+shift)}
    }
    val font=prefs.num("font",26)
    val strength=prefs.num("fog",3)
    val translate=prefs.on("translation")
    BoxWithConstraints(mod) {
        val pane=(maxHeight-48.dp).coerceAtLeast(5.dp)
        val density=LocalDensity.current
        if(lyrics.plain.isNotEmpty()){
            key(song.id){
                Label(lyrics.plain,font,Color.White,FontWeight.Bold,Modifier.fillMaxWidth().height(pane).verticalScroll(rememberScrollState())
                    .padding(horizontal=maxWidth*.1f,vertical=32.dp),lines=Int.MAX_VALUE)
            }
        }else if(lines.isEmpty()){
            Column(Modifier.fillMaxWidth().height(pane),horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.Center) {
                Icon(Icons.Rounded.GraphicEq,null,Modifier.size(34.dp),Color.White.copy(.7f))
                Gap(14)
                Label(lyrics.message,if(lyrics.retry)15 else 22,Color.White,mod=Modifier.padding(horizontal=24.dp),lines=4,align=TextAlign.Center)
                Gap(8)
                if(lyrics.retry)Label("重试",15,Color.White,mod=Modifier.press {attempt++}.padding(15.dp))
            }
        } else key(song.id) {
            val state=rememberLazyListState(initialFirstVisibleItemIndex=idx.coerceIn(lines.indices))
            val motion=remember(lines){LyricRowMotion()}
            val translationMotion=remember(lines){LyricTranslationMotion(translate)}
            LaunchedEffect(lines,translate){translationMotion.transitionTo(translate)}
            val dragging by state.interactionSource.collectIsDraggedAsState()
            var manual by remember(lines){mutableStateOf(false)}
            var positioned by remember(lines){mutableStateOf(false)}
            var focus by remember(lines){mutableIntStateOf(idx)}
            var viewportHeightPx by remember{mutableIntStateOf(0)}
            var lastSeek by remember(lines){mutableLongStateOf(seek)}
            val pad=PaddingValues(start=maxWidth*.1f,end=maxWidth*.1f,top=pane/2,bottom=pane/2)
            val blurSteps=remember(density.density,strength){
                Array(25){step->if(step==0 || strength<=0 || Build.VERSION.SDK_INT<31)null
                else {val r=step*.25f*density.density;BlurEffect(r,r,TileMode.Decal)}}
            }
            val legacy=Build.VERSION.SDK_INT<31
            // Only the current line is sharp during automatic following. Manual
            // browsing intentionally clears the effect to keep every line legible.
            LaunchedEffect(dragging){
                if(dragging){manual=true;motion.clear()}
                else if(manual){
                    snapshotFlow{state.isScrollInProgress}.first{!it}
                    delay(2300)
                    manual=false
                }
            }

            LaunchedEffect(seek,scrubbing) {
                if(scrubbing || seek!=lastSeek) manual=false
            }
            LaunchedEffect(idx,manual,seek,scrubbing,font,translate,viewportHeightPx,lines,c.reduced) {
                if (manual || scrubbing) { motion.clear();return@LaunchedEffect }
                if (viewportHeightPx<=0 || idx !in lines.indices) return@LaunchedEffect
                val info=state.layoutInfo
                val before=info.visibleItemsInfo.firstOrNull { it.index==idx }
                // A discontinuity costs one direct layout, independent of the number of lines crossed.
                // Normal timed single-line changes keep RainMusic's staggered springs.
                val animate=shouldGlide(positioned,focus,idx,before!=null,seek!=lastSeek,c.reduced)
                lastSeek=seek
                val visual=if(animate) info.visibleItemsInfo.associate { it.index to (it.offset+motion.offset(it.index)) }
                           else emptyMap()
                val velocity=if(animate) motion.velocity(idx) else 0f
                if(!animate) motion.clear()
                if (before==null) state.scrollToItem(idx)
                val measured=state.layoutInfo
                val target=measured.visibleItemsInfo.firstOrNull { it.index==idx } ?: return@LaunchedEffect
                val delta=lyricCenterScrollDelta(target.offset,target.size/2f,
                    measured.viewportStartOffset,measured.viewportEndOffset)
                if(abs(delta)>.5f) state.scrollBy(delta)
                positioned=true
                focus=idx
                if(!animate)return@LaunchedEffect
                val placed=state.layoutInfo.visibleItemsInfo.associate { it.index to it.offset }
                val offset=(visual[idx] ?: 0f)-(placed[idx] ?: 0)
                val visibleOrder=placed.keys.sortedBy { visual[it] ?: placed.getValue(it).toFloat() }
                motion.place(visual,placed,offset,velocity,true)
                val gapMs=lines.getOrNull(idx+1)?.at?.minus(lines[idx].at)
                motion.settle(lyricCenteringSpringStiffness(gapMs),visibleOrder,cascade=true)
            }

            LazyColumn(Modifier.fillMaxWidth().height(pane).onSizeChanged{viewportHeightPx=it.height}
                .graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}
                .drawWithCache {
                    val mask=Brush.verticalGradient(0f to Color.Transparent,.14f to Color.Black,.85f to Color.Black,1f to Color.Transparent)
                    onDrawWithContent { drawContent();drawRect(mask,blendMode=BlendMode.DstIn) }
                },state=state,contentPadding=pad){
                itemsIndexed(lines,key={_,line->line.at}){index,l->
                    val distance=abs(index-idx)
                    val targetAlpha=when(distance){0->1f;1->.58f;2->.44f;else->.30f}
                    val rowAlpha = animateFloatAsState(targetAlpha,
                        if(c.reduced)snap() else tween(240,easing=LinearOutSlowInEasing),label="rainLyricAlpha")
                    val radius=lyricBlurDp(distance,strength,manual)
                    val blurDp=animateFloatAsState(radius,
                        if(c.reduced || scrubbing || distance>3)snap() else tween(260,easing=LinearOutSlowInEasing),
                        label="lyricBlur")
                    val fallback=if(legacy && radius>0f) Shadow(Color.White,blurRadius=radius*density.density) else null
                    Column(Modifier.fillMaxWidth().graphicsLayer{
                        alpha=rowAlpha.value
                        translationY=motion.offset(index)
                        val step=if(legacy)0 else (blurDp.value*4f).roundToInt().coerceIn(blurSteps.indices)
                        compositingStrategy=CompositingStrategy.ModulateAlpha
                        renderEffect=blurSteps[step]
                    }.clickable(interactionSource=null,indication=null){
                        n.vm.seek(l.at-shift);manual=false
                    }.lyricTranslationPadding(translationMotion,font/24f)) {
                        if(index==idx&&l.words.isNotEmpty()){
                            LyricSungText(l,posState,shift,font)
                        }else{
                            Text(l.text,color=if(fallback==null)Color.White else Color.Transparent,
                                style=TextStyle(shadow=fallback),fontWeight=FontWeight.ExtraBold,
                                fontSize=font.sp,lineHeight=(font*1.43f).sp)
                        }
                        if(l.translation.isNotEmpty()){
                            Box(Modifier.fillMaxWidth().layout{measurable,constraints->
                                val expansion=translationMotion.expansion.value
                                val placeable=measurable.measure(constraints.copy(minHeight=0))
                                val height=(placeable.height*expansion).roundToInt()
                                layout(placeable.width,height.coerceIn(0,constraints.maxHeight)){placeable.place(0,0)}
                            }.clipToBounds().graphicsLayer{alpha=translationMotion.opacity.value}) {
                                Text(l.translation,color=if(fallback==null)Color.White.copy(alpha=.78f) else Color.Transparent,
                                    style=TextStyle(shadow=fallback),fontWeight=FontWeight.Medium,
                                    fontSize=(font*.81f).sp,lineHeight=(font*.81f*1.14f).sp)
                            }
                        }
                    }
                }
            }
        }
        // Centres align with RainMusic's 35dp inset and 30dp action boxes.
        // Retain a 48dp touch target and leave the seek hit area unobstructed.
        Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal=26.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            Glyph(Icons.Rounded.TextFields,"歌词设置",22,Color.White){n.sheet="歌词选项";n.target=song}
            if(scrubbing && lines.isNotEmpty()) PreviewLine(lines,preview,shift,Modifier.weight(1f))
            Glyph(Icons.Rounded.Translate,"翻译",21,Color.White.copy(if(translate)1f else .45f)){
                n.set("translation",!translate);n.repo.message(if(translate)"已隐藏翻译" else "显示同时间标签的翻译")
            }
        }
    }
}

/** Only the active karaoke line subscribes to the high-frequency playback clock. */
internal fun lyricLitWordCount(words:List<Word>,playTime:Long):Int=words.count{playTime>=it.at}

@Composable
private fun LyricSungText(line:Line,posState:State<Long>,shift:Int,font:Int){
    val lit by remember(line,posState,shift){
        derivedStateOf{
            val playTime=posState.value+shift
            lyricLitWordCount(line.words,playTime)
        }
    }
    val text=remember(line,lit){
        buildAnnotatedString{
            line.words.forEachIndexed { index,word->
                withStyle(SpanStyle(color=Color.White.copy(alpha=if(index<lit)1f else .48f))){append(word.text)}
            }
        }
    }
    Text(text,color=Color.White,fontWeight=FontWeight.ExtraBold,
        fontSize=font.sp,lineHeight=(font*1.43f).sp)
}

/**
 * Applies the secondary-line reveal spacing during the measurement phase. Reading the animated
 * expansion from a composable used to invalidate every visible row on every animation frame.
 */
private fun Modifier.lyricTranslationPadding(motion:LyricTranslationMotion,lyricFontScale:Float):Modifier=
    layout { measurable,constraints->
        val padding=lyricTranslationPaddingDp(motion.expansion.value,lyricFontScale).dp.roundToPx()
        val placeable=measurable.measure(constraints.copy(minHeight=0))
        val height=(placeable.height+padding*2).coerceIn(constraints.minHeight,constraints.maxHeight)
        layout(constraints.constrainWidth(placeable.width),height){
            placeable.place(0,padding)
        }
    }

internal fun lyricBlurDp(distance:Int,strength:Int,manual:Boolean):Float {
    if(manual || distance<=0 || strength<=0)return 0f
    val base=when(distance){1->1.15f;2->2.3f;3->3.3f;else->4.1f}
    return (base*strength.coerceIn(0,8)/3f).coerceAtMost(6f)
}

internal fun shouldGlide(placed:Boolean,from:Int,to:Int,visible:Boolean,seek:Boolean,reduced:Boolean) =
    placed && visible && !seek && !reduced && to==from+1

@Composable private fun PreviewLine(lines:List<Line>,preview:State<Long?>,shift:Int,mod:Modifier) {
    val target by remember(lines,preview,shift) {
        derivedStateOf { lines.active((preview.value ?: 0L)+shift) }
    }
    Text(lines[target].text,mod,color=Color.White,fontSize=14.sp,fontWeight=FontWeight.Bold,
        maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
}

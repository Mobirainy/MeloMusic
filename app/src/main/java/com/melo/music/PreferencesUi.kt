package com.melo.music

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.itos.coui.menu.*
import com.itos.coui.slider.CouiSliderDefaults
import com.itos.coui.slider.Slider
import kotlin.math.roundToInt

internal fun steppedValue(value:Float,min:Int,max:Int,step:Int):Int =
    (min+((value-min)/step).roundToInt()*step).coerceIn(min,max)

@Composable
fun NumberOption(label:String,key:String,default:Int,min:Int,max:Int,step:Int=1,unit:String=""){
    val n=nav
    val c=colors
    val saved=prefs.num(key,default).coerceIn(min,max)
    var draft by remember(key){mutableStateOf<Int?>(null)}
    val current=draft ?: saved
    val onChange:(Float)->Unit={ raw ->
        val next=steppedValue(raw,min,max,step)
        if(next!=(draft ?: saved)) {
            draft=next
            n.app.number(key,next,false)
        }
    }
    val onFinished:()->Unit={
        draft?.let{n.app.number(key,it,true)}
        draft=null
    }
    val control=Modifier.fillMaxWidth().padding(horizontal=14.dp).semantics { contentDescription=label }
    val range=min.toFloat()..max.toFloat()
    val stops=((max-min)/step-1).coerceAtLeast(0)
    Column(Modifier.fillMaxWidth().padding(top=12.dp,bottom=3.dp)) {
        Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
            Label(label,15,mod=Modifier.weight(1f))
            Label(current.toString()+unit,13,c.muted)
        }
        if(Build.VERSION.SDK_INT>=31) {
            Slider(modifier=control,value=current.toFloat(),valueRange=range,steps=stops,
                colors=CouiSliderDefaults.colors(c.highlight,c.dark),dark=c.dark,
                hapticEnabled=prefs.on("haptic"),onValueChange=onChange,onValueChangeFinished=onFinished)
        } else {
            androidx.compose.material3.Slider(value=current.toFloat(),onValueChange=onChange,
                modifier=control,valueRange=range,onValueChangeFinished=onFinished,
                colors=androidx.compose.material3.SliderDefaults.colors(thumbColor=c.highlight,
                    activeTrackColor=c.highlight,inactiveTrackColor=c.tag))
        }
    }
}

@Composable
internal fun ChoiceRow(title:String,options:List<String>,selected:Int,
                       value:String=options.getOrNull(selected).orEmpty(),
                       swatch:Color?=null,select:(Int)->Unit) {
    val c=colors
    var expanded by remember(title){mutableStateOf(false)}
    val row:@Composable (()->Unit)->Unit={open->
        Entry(title,value,arrow=false,end={
            if(swatch!=null)Box(Modifier.padding(start=8.dp).size(15.dp).background(swatch,CircleShape))
            Icon(MeloIcons.Outlined.Popup,null,Modifier.padding(start=5.dp).size(14.dp,24.dp),c.muted)
        },click=open)
    }
    if(Build.VERSION.SDK_INT>=31){
        val anchor=rememberCouiMenuAnchor()
        val items=remember(options,selected){options.mapIndexed{i,text->CouiMenuItem(i,text,selected=i==selected)}}
        Box(Modifier.fillMaxWidth().couiMenuAnchor(anchor)) {
            row { anchor.open { expanded=true } }
            ProvideCouiMenuBackdrop(LocalWindowSource.current) {
                Menu(expanded=expanded,onDismissRequest={expanded=false},items=items,
                    anchor=anchor,showSelectionCheckmark=true,
                    properties=PopupProperties(focusable=true,excludeFromSystemGesture=false),
                    onItemClick={ item -> expanded=false;select(item.value) })
            }
        }
    } else {
        Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.CenterEnd) {
            row {expanded=true}
            androidx.compose.material3.DropdownMenu(expanded=expanded,onDismissRequest={expanded=false},
                containerColor=c.card,shape=androidx.compose.foundation.shape.RoundedCornerShape(22.dp)) {
                options.forEachIndexed { i,text ->
                    androidx.compose.material3.DropdownMenuItem(text={Label(text,15,if(i==selected)c.highlight else c.ink)},
                        onClick={expanded=false;select(i)})
                }
            }
        }
    }
}

@Composable
internal fun ColorChoice(){
    val n=nav
    val p=prefs
    val options=remember { accents.keys.toList()+"自定义颜色" }
    val selected=options.indexOf(p.opt("accent","樱花粉")).coerceAtLeast(0)
    ChoiceRow("主题颜色",options,selected,swatch=colors.accent) { i ->
        val name=options[i]
        if(i!=options.lastIndex)n.set("accent",name)
        else {
            val hex=p.opt("custom").toLongOrNull() ?: 0xfff5afc1L
            n.prompt=Prompt("自定义颜色","输入六位十六进制色值","#"+hex.toString(16).takeLast(6)){ input->
                val rgb=input.trim().removePrefix("#")
                if(Regex("[a-fA-F0-9]{6}").matches(rgb)){
                    n.app.settings("custom" to (rgb.toLong(16)+0xff000000L),"accent" to name)
                }else n.repo.message("请输入有效的六位色值")
            }
        }
    }
}

@Composable
internal fun TimerChoice(deadline:Long){
    val n=nav
    val times=remember { listOf(0,5,10,15,30,45,60,90,120) }
    val options=remember {times.map { if(it==0)"关闭定时" else "$it 分钟" }}
    val selected=if(deadline==0L)0 else times.indexOf(n.app.sleepPreset)
    ChoiceRow("定时关闭",options,selected,if(deadline==0L)"未开启" else options.getOrNull(selected)?:"已开启") {
        n.vm.sleep(times[it])
    }
}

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


@Composable
private fun Theme(){
    val n=nav;val p=prefs;val c=colors
    Section("外观")
    Card {
        ChoiceRow("深浅模式",listOf("浅色","深色","跟随系统"),if(p.on("auto"))2 else if(c.dark)1 else 0) {
            if(it==2)n.set("auto",true) else n.app.settings("dark" to (it==1),"auto" to false)
        }
        Rule();Toggle("跟随系统","auto")
    }
    Section("颜色与材质")
    Card {
        ColorChoice()
        Rule()
        NumberOption("毛玻璃强度","blur",26,1,36,1," dp")
        NumberOption("玻璃不透明度","opacity",if(c.dark)78 else 68,35,95,1,"%")
    }
    Section("播放界面")
    Card {
        ChoiceRow("流光样式",backgrounds,p.num("light",0)){n.set("light",it)}
        NumberOption("流光周期","flow",20,12,30,1," 秒")
        NumberOption("专辑封面大小","cover",100,75,110,1,"%")
        Toggle("封面缩放动画","zoom")
    }
    Section("高级设置")
    Card {
        NumberOption("歌词字号","font",26,18,34,1," sp")
        NumberOption("歌词模糊强度","fog",3,0,8)
        Interaction()
    }
}
@Composable fun Interaction(){
    Toggle("触觉反馈","haptic")
    NumberOption("动画速度","motion",100,50,150,5,"%")
    Toggle("减少动态效果","reduce",false)
}
@Composable private fun MainSettings() {
    val n=nav;val p=prefs
    Gap(10)
    Card{Entry("播放与音频"){n.go("播放与音频")}}
    Gap(16)
    Card{
        ChoiceRow("默认主页",tabs,p.num("start",0)){n.set("start",it)};Rule()
        Entry("主题风格",p.opt("accent","樱花粉")){n.go("主题风格")};Rule()
        Entry("界面交互"){n.go("界面交互")};Rule()
        Entry("歌词设置"){n.go("歌词设置")}
    }
    Gap(16)
    Card{
        Entry("网易云音乐账号"){n.go("账号登录")};Rule()
        Entry("数据管理"){n.go("数据管理")}
    }
    Gap(16)
    Card {Entry("关于应用",BuildConfig.VERSION_NAME){n.go("关于")}}
}
@Composable private fun Notes(body:String){
    Gap(10)
    Card {Label(body,15,colors.soft,FontWeight.Medium,Modifier.padding(17.dp),lines=Int.MAX_VALUE)}
}
@Composable
fun settingsItems(page:Page):LazyListScope.()->Unit {
    val name=page.name;val n=nav;val p=prefs
    if(name=="COUI 图标来源"){
        val body by produceState("") { value=withContext(Dispatchers.IO) {
            runCatching { n.context.assets.open("ICON_SOURCES.txt").bufferedReader().use { it.readText() } }
                .getOrDefault("无法读取图标来源")
        }}
        return {items(body.chunked(1200)){Label(it,13,colors.soft,FontWeight.Medium,Modifier.padding(10.dp),lines=Int.MAX_VALUE)}}
    }
    return {
        item("settings") {
            when(name) {
                "设置"-> MainSettings()
                "主题风格"->Theme()
                "关于"->LegacyAbout()
                "播放与音频"->{
                    val timer by n.app.sleepUntil.collectAsStateWithLifecycle()
                    Gap()
                    Card{
                        NumberOption("播放速度","speed",100,50,200,5,"%")
                        ChoiceRow("播放模式",modes,deck.mode){n.vm.mode(it)};Rule()
                        TimerChoice(timer);Rule()
                        Entry("音频输出设备"){n.output()}
                    }
                    Notes("播放遵循系统音频焦点。拔下有线耳机或断开蓝牙音频设备时，系统发出断开事件后会暂停播放。")
                }
                "界面交互"->{
                    Gap()
                    Card {Interaction()}
                    Notes("系统支持预测返回且未开启「减少动态效果」时，从屏幕左侧或右侧边缘向内滑动可预览上一页，回拉可取消。播放页、歌词、搜索和筛选不跟随手势预览，松手后执行返回。系统手势条保持原有显示状态。")
                }
                "歌词设置"->{
                    Gap()
                    Card{
                        Toggle("显示翻译","translation")
                        NumberOption("歌词字号","font",26,18,34,1," sp")
                        NumberOption("模糊强度","fog",3,0,8)
                        NumberOption("时间偏移","offset",0,-8000,8000,100," ms")
                    }
                    Notes("显示网易云音乐提供的歌词和翻译。正偏移会让歌词提前显示，负偏移会让歌词延后显示。")
                }
                "数据管理"->{
                    val history by n.repo.history.collectAsStateWithLifecycle()
                    Gap()
                    Card{
                        Entry("清除封面缓存"){n.scope.launch { n.app.covers.clear().join();n.repo.message("封面缓存已清除") }};Rule()
                        Entry("清空搜索历史",history.size.toString()+" 条"){
                            n.prompt=Prompt("清空搜索历史？",confirm="清空"){n.repo.updateHistory {emptyList()}}
                        }
                        if(deck.ids.isNotEmpty()){
                            Rule()
                            Entry("清空播放队列",deck.ids.size.toString()+" 首"){
                                n.prompt=Prompt("清空播放队列？","将停止当前播放，网易云歌单不受影响。",confirm="清空"){n.vm.clear()}
                            }
                        }
                    }
                }
                "账号登录"->AccountScreen()
            }
        }
    }
}

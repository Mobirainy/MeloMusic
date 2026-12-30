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


import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Item
import com.itos.coui.layout.Divider
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import android.graphics.BitmapFactory

private data class Shortcut(val destination:String,val icon:ImageVector,val tint:Color,val title:String=destination,val detail:String="")
@Composable fun ProfileLinks(){
    val n=nav
    val dark=colors.dark
    val likes=if(dark)Color(0xffeb493d)else Color(0xffeb3b2f)
    val entries=listOf(
        Shortcut("我喜欢的音乐",MeloIcons.Filled.Favorite,likes,detail="网易云红心歌单"),
        Shortcut("我的歌单",MeloIcons.Filled.Photo,Color.Unspecified,detail="打开后读取"),
        Shortcut("最近播放",MeloIcons.Filled.Volume,Color.Unspecified,detail="网易云收听记录"),
        Shortcut("设置",MeloIcons.Filled.GridSliders,Color.Unspecified)
    )
    fun visit(dest:String){
        when(dest){
            "我喜欢的音乐"->n.online(CloudKind.LIKED)
            "我的歌单"->n.online(CloudKind.LISTS)
            "最近播放"->n.online(CloudKind.RECENT)
            else->n.go(dest)
        }
    }
    Card {
        entries.forEachIndexed { i,e->
            if(Build.VERSION.SDK_INT>=31){
                val scheme=CouiPageDefaults.themeColors(dark)
                if(i>0)Divider(startIndent=CouiPageDefaults.rowPadding+CouiPageDefaults.iconSize+CouiPageDefaults.iconSpacing)
                val subtitle:(@Composable ()->Unit)?=if(e.detail.isEmpty())null else {{
                    CouiText(text=e.detail,kind=CouiTextKind.ItemSummary,color=scheme.summary,maxLines=1)
                }}
                Item(icon={Icon(e.icon,null,Modifier.size(CouiPageDefaults.iconSize),e.tint)},
                    title={CouiText(text=e.title,kind=CouiTextKind.ItemTitle,color=scheme.title,maxLines=1,overflow=TextOverflow.Ellipsis)},
                    summary=subtitle,
                    trailing={Icon(MeloIcons.Filled.Next,null,Modifier.size(16.dp),scheme.title)},
                    onClick={visit(e.destination)})
            }else{
                if(i>0)Rule(56)
                Entry(e.title,icon=e.icon,tint=e.tint,subtitle=e.detail){visit(e.destination)}
            }
        }
    }
}
internal fun downloadCover(address:String):ByteArray? {
    val url=URL(mediaAddress(address)?:return null)
    if(url.protocol!="https"||!url.host.endsWith(".music.126.net",true))return null
    val conn=url.openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects=false
        conn.readTimeout=5000;conn.connectTimeout=5000
        conn.useCaches=false
        if(conn.responseCode!=200)return null
        return conn.inputStream.use { input->
            val stream=java.io.ByteArrayOutputStream()
            val buffer=ByteArray(8192)
            while(true) {
                val read=input.read(buffer)
                if(read<0)break
                if(stream.size()+read>2097152)return null
                stream.write(buffer,0,read)
            }
            stream.toByteArray()
        }
    }finally{conn.disconnect()}
}
private fun loadAvatar(address:String):ImageBitmap? {
        val bytes=downloadCover(address)?:return null
        val opt=BitmapFactory.Options().apply {inJustDecodeBounds=true}
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,opt)
        while(max(opt.outHeight,opt.outWidth)/opt.inSampleSize.coerceAtLeast(1)>384)
            opt.inSampleSize=opt.inSampleSize.coerceAtLeast(1)*2
        opt.inJustDecodeBounds=false
        return BitmapFactory.decodeByteArray(bytes,0,bytes.size,opt)?.asImageBitmap()
}
@Composable fun AccountAvatar(address:String?){
    val avatar by produceState<ImageBitmap?>(null,address) {
        value=null
        if(address!=null)value=withContext(Dispatchers.IO){runCatching { loadAvatar(address) }.getOrNull()}
    }
    Box(Modifier.size(60.dp).clip(CircleShape).background(colors.tag),contentAlignment=Alignment.Center) {
        if(avatar!=null)Image(avatar!!,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else Icon(MeloIcons.Filled.UserCircle,null,Modifier.size(36.dp),colors.muted)
    }
}

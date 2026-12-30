@file:Suppress("DEPRECATION")
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.melo.music
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.effect.LocalCouiContourGlowEnabled
import com.itos.coui.layout.*
import com.itos.coui.scroll.couiVerticalScroll
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.topappbar.*

private const val AUTHOR_URL = "https://github.com/Mobirainy"
private const val PROJECT_URL = "$AUTHOR_URL/MeloMusic"

private data class Credit(
    val title: String,
    val detail: String,
    val destination: String,
)
private val projectLinks = listOf(
    Credit("作者主页", AUTHOR_URL.removePrefix("https://"), AUTHOR_URL),
    Credit("项目地址", PROJECT_URL.removePrefix("https://"), PROJECT_URL)
)
private val credits=listOf(
    Credit("COUI-Kit","界面组件与动效 · MPL-2.0","https://github.com/ItosEO/COUI-Kit"),
    Credit("Miuix Navigation","页面转场与预测性返回 · Apache-2.0","https://github.com/compose-miuix-ui/miuix"),
    Credit("Jetpack Compose / AndroidX","界面、生命周期与文档访问 · Apache-2.0","https://developer.android.com/jetpack/androidx"),
    Credit("AndroidX Media3","ExoPlayer 与系统媒体会话 · Apache-2.0","https://github.com/androidx/media"),
    Credit("AndroidX DataStore","偏好设置 · Apache-2.0","https://developer.android.com/topic/libraries/architecture/datastore"),
    Credit("ZXing","网易云音乐登录二维码 · Apache-2.0","https://github.com/zxing/zxing"),
    Credit("Kotlin","应用开发语言 · Apache-2.0","https://github.com/JetBrains/kotlin"),
    Credit("Kotlin Coroutines","异步任务与状态流 · Apache-2.0","https://github.com/Kotlin/kotlinx.coroutines"),
    Credit("Material Icons","AndroidX 矢量图标 · Apache-2.0","https://github.com/google/material-design-icons")
)
private fun Nav.follow(row: Credit) {
    when {
        row.destination.startsWith("https://") -> external(Intent(Intent.ACTION_VIEW, Uri.parse(row.destination)))
        else -> go(row.destination)
    }
}

/** A video-only surface. Does not join the audio session or request audio focus. */
private class ArtSurface(context:Context,val show:(Int?)->Unit):TextureView(context),TextureView.SurfaceTextureListener {
    private var decoder:MediaPlayer?=null
    private var output:Surface?=null
    private var done=false
    init {
        if(Build.VERSION.SDK_INT>=29)isForceDarkAllowed=false
        surfaceTextureListener=this
    }
    override fun onSurfaceTextureAvailable(texture:SurfaceTexture,w:Int,h:Int){
        if(done||decoder!=null)return
        runCatching {
            val surface=Surface(texture)
            output=surface
            val mp=MediaPlayer()
            decoder=mp
            resources.openRawResourceFd(R.raw.about_hero).use { fd->
                mp.setDataSource(fd.fileDescriptor,fd.startOffset,fd.length)
            }
            mp.setSurface(surface)
            mp.setVolume(0f,0f)
            mp.setOnPreparedListener { if(it===decoder)it.start() }
            mp.setOnInfoListener { player,what,_->
                if(what==MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && player===decoder)show(null)
                false
            }
            mp.setOnCompletionListener { if(it===decoder)finish() }
            mp.setOnErrorListener { _,_,_->finish();true }
            mp.prepareAsync()
        }.onFailure { finish() }
    }
    override fun onSurfaceTextureSizeChanged(s:SurfaceTexture,w:Int,h:Int)=Unit
    override fun onSurfaceTextureUpdated(s:SurfaceTexture)=Unit
    override fun onSurfaceTextureDestroyed(s:SurfaceTexture):Boolean { finish();return true }
    private fun finish() {
        if(done)return
        done=true
        show(R.drawable.about_hero_last_frame)
        releasePlayer()
    }
    fun releasePlayer(){
        val player=decoder
        decoder=null
        player?.release()
        output?.release()
        output=null
    }
}
@Composable private fun AboutAnimation(outer:Modifier) {
    val running by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val reduced=colors.reduced
    var frame by remember { mutableStateOf<Int?>(R.drawable.about_hero_first_frame) }
    val shape=if(Build.VERSION.SDK_INT>=31)CouiShape(28.dp,3f) else RoundedCornerShape(28.dp)
    val visible=running.isAtLeast(Lifecycle.State.RESUMED)&&!reduced
    Box(outer.fillMaxWidth().height(328.dp).clip(shape).background(Color(0xff6f7bce))){
        if(visible&&frame!=R.drawable.about_hero_last_frame)AndroidView(
            factory={ ctx->ArtSurface(ctx){frame=it} },modifier=Modifier.matchParentSize(),
            onRelease={it.releasePlayer()}
        )
        val still=if(visible)frame else R.drawable.about_hero_last_frame
        if(still!=null)Image(painterResource(still),null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
        val density=LocalDensity.current
        val scale=density.fontScale.coerceAtLeast(.5f)
        Box(Modifier.align(Alignment.TopCenter).offset(2.dp,104.dp).height(60.dp).widthIn(max=234.dp),contentAlignment=Alignment.Center){
            Text(stringResource(R.string.app_name),color=Color.White,fontWeight=FontWeight.Black,fontSize=(37/scale).sp,
                style=androidx.compose.ui.text.TextStyle(shadow=Shadow(Color(0xb04a619a),Offset(0f,2f),with(density){5.dp.toPx()})),
                maxLines=1,letterSpacing=(-1).sp)
        }
        Text(BuildConfig.VERSION_NAME,Modifier.align(Alignment.TopCenter).offset(y=154.dp),
            color=Color(0xd9ffffff),fontWeight=FontWeight.Medium,fontSize=(16/scale).sp)
    }
}

@androidx.annotation.RequiresApi(31)
@Composable private fun Links(rows:List<Credit>) {
    val n=nav
    val scheme=CouiPageDefaults.themeColors()
    Group(colors=scheme) {
        rows.forEachIndexed { i,row->
            if(i!=0)Divider()
            Item(onClick={n.follow(row)},contentPadding=PaddingValues(horizontal=CouiPageDefaults.rowPadding,vertical=10.dp),
                title={CouiText(text=row.title,kind=CouiTextKind.ItemTitle,color=scheme.title)},
                summary={CouiText(text=row.detail,kind=CouiTextKind.ItemSummary,color=scheme.summary)},
                trailing={
                    Icon(MeloIcons.Filled.Next,null,Modifier.size(16.dp),scheme.title)
                })
        }
    }
}
@androidx.annotation.RequiresApi(31)
@Composable fun AboutScreen(page:Page) {
    val n=nav
    val scheme=CouiPageDefaults.themeColors()
    val scroll=page.aboutScroll
    val behavior=CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll={scroll.maxValue>0})
    val density=LocalDensity.current
    val dark=colors.dark
    val glow=LocalCouiContourGlowEnabled.current
    Scaffold(modifier=Modifier.fillMaxSize().nestedScroll(behavior.nestedScrollConnection),containerColor=scheme.background,topBar={
        LargeTopAppBar(
            title={CouiText(text="关于",kind=CouiTextKind.HomeTitle)},
            navigationIcon={
                val renderer=if(Build.VERSION.SDK_INT>=34)remember { runCatching { CouiFloatingRenderer.standalone() }.getOrNull() } else null
                if(Build.VERSION.SDK_INT>=34&&renderer!=null) {
                    val style=CouiTopAppBarButtonDefaults.style(dark).copy(contentColor=scheme.title,
                        material={CouiTopAppBarButtonDefaults.systemMaterial(dark,it)},
                        shadow={CouiTopAppBarButtonDefaults.shadow(dark,it,density.density,glow,alphaScale=1f)})
                    TopAppBarButton(onClick={n.back()},style=style,renderer=renderer) {
                        Icon(MeloIcons.Filled.Back,"返回",Modifier.size(24.dp),scheme.title)
                    }
                }else Glyph(MeloIcons.Filled.Back,"返回",24,scheme.title){n.back()}
            },scrollBehavior=behavior,dark=dark,colors=CouiTopAppBarDefaults.colors(titleColor=scheme.title,dark=dark))
    }){insets->
        val padding=remember(behavior,insets,density){behavior.state.contentPadding(insets,density)}
        Column(Modifier.fillMaxSize().couiVerticalScroll(scroll).padding(padding).consumeWindowInsets(insets).padding(bottom=96.dp)){
            AboutAnimation(Modifier.padding(start=16.dp,end=16.dp,top=12.dp))
            Links(projectLinks)
            Links(credits)
        }
    }
}
@Composable fun LegacyAbout(){
    val n=nav
    AboutAnimation(Modifier.padding(top=12.dp))
    listOf(projectLinks,credits).forEach { rows->
        Gap(16)
        Card { rows.forEachIndexed { i,r->
            if(i!=0)Rule()
            Entry(r.title,subtitle=r.detail,value="",arrow=true){n.follow(r)}
        } }
    }
}

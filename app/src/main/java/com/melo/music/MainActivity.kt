@file:Suppress("DEPRECATION")
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.melo.music

import android.content.*
import android.os.Build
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
import androidx.compose.ui.text.font.FontFamily
import com.itos.coui.theme.CouiTypography
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.itos.coui.backdrop.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.math.*

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import top.yukonga.miuix.kmp.nav.core.*
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import android.os.Bundle
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import android.provider.Settings
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.core.view.WindowCompat
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.navigation.*
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.*
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import androidx.compose.material3.pulltorefresh.PullToRefreshBox

class MainActivity:ComponentActivity(){
    private val vm by viewModels<MusicVM>()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Root(vm) }
    }
}
val tabs=listOf("首页","榜单","我的")
class Page(val name:String,val list:LazyListState=LazyListState(),val cloud:CloudRoute?=null):NavKey {
    val navigationId=java.util.UUID.randomUUID().toString()
    val horizontal=LazyListState()
    val aboutScroll=ScrollState(0)
    var depth=0
    var liveName by mutableStateOf(name)
    internal var transition: top.yukonga.miuix.kmp.nav.transition.NavTransitionScope? = null
    val isAbout get()=name=="关于"&&cloud==null
    var filter by mutableStateOf("")
    var filtering by mutableStateOf(false)
    var filterPreview by mutableStateOf<Float?>(null)
    private var filterAnchor:Pair<Int,Int>?=null
    private var wasPinned by mutableStateOf(false)
    val holdHeader get()=filtering && wasPinned && filter.isNotBlank()
    fun openFilter(pinAt:Int) {
        if(filtering)return
        val index=list.firstVisibleItemIndex
        val offset=list.firstVisibleItemScrollOffset
        filterAnchor=index to offset
        wasPinned=index>0 || offset>=pinAt
        filtering=true
    }
    fun changeFilter(text:String) {
        if(text==filter)return
        filter=text
        if(text.isBlank())restoreList() else list.requestScrollToItem(0)
    }
    private fun restoreList(){
        filterAnchor?.let { (index,offset)->list.requestScrollToItem(index,offset) }
    }
    fun closeFilter() {
        if(filter.isNotBlank())restoreList()
        filtering=false
        filter=""
        filterPreview=null
        filterAnchor=null
        wasPinned=false
    }
}
class Prompt(val title:String,val text:String="",val initial:String?=null,val confirm:String="确定",val submit:(String)->Unit)
class Nav(val vm:MusicVM,val scope:CoroutineScope,val context:Context,val pager:PagerState) {
    val app=vm.app
    val repo=vm.repo
    val roots=tabs.map { Page(it) }
    val tab get()=pager.currentPage
    fun selectPage(index:Int) {
        scope.launch {
            val p=app.prefsState.value
            if(p.on("reduce",false)||!android.animation.ValueAnimator.areAnimatorsEnabled())pager.scrollToPage(index)
            else pager.animateScrollToPage(index,animationSpec=spring(.87f,330f*p.num("motion",100)/100f))
        }
    }
    val stack=navBackStackOf(roots.first())
    val primary get()=stack.size==1
    val current get()=if(primary)roots[tab] else stack.last() as Page
    val resultsList=LazyListState()
    internal var lastSearch:SearchSnapshot?=null
    var searching by mutableStateOf(false)
    var submitted by mutableStateOf("")
    private var input by mutableStateOf("")
    var query:String
        get()=input
        set(value){ if(value!=input)submitted=""; input=value }
    var filter by mutableIntStateOf(0)
    var sheet by mutableStateOf("")
    var target by mutableStateOf<Song?>(null)
    var prompt by mutableStateOf<Prompt?>(null)
    var lyric by mutableStateOf(false)
    internal val motion=PlayerSheetState(scope)
    val full get()=motion.targetOpen
    var rootTransition by mutableStateOf<top.yukonga.miuix.kmp.nav.transition.NavTransitionScope?>(null)
    var searchReveal by mutableFloatStateOf(0f)
    var searchGesture by mutableStateOf(false)
    var searchSlide by mutableStateOf(false)
    var lyricReveal by mutableFloatStateOf(0f)
    var lyricGesture by mutableStateOf(false)
    fun set(k:String,v:Any)=app.setting(k,v)
    fun expand(open:Boolean){
        if(open)motion.open() else motion.close()
    }
    fun go(name:String,route:CloudRoute?=null){
        sheet=""
        if(full)expand(false)
        stack.add(Page(name,cloud=route).apply { depth=stack.size })
    }
    fun online(kind:CloudKind,id:String="",name:String=kind.title){
        val owner=app.account.state.value.cloud?.owner?:return go("账号登录")
        go(name,route=CloudRoute(kind,id,owner))
    }
    fun more(song:Song){ target=song;sheet="更多" }
    fun back(){
        when {
            prompt!=null -> prompt=null
            sheet!="" -> sheet=""
            full && lyric -> lyric=false
            full -> expand(false)
            !primary && current.filtering -> current.closeFilter()
            !primary -> stack.removeAt(stack.lastIndex)
            searching -> {searching=false;saveQuery()}
        }
    }
    fun saveQuery(){ submitted=query.trim();if(query.isNotBlank())repo.updateHistory { addQuery(it,query) } }
    fun share(song:Song) {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT,"《"+song.title+"》 • "+song.artist+"  /  "+song.album),"分享歌曲信息"))
    }
    fun external(intent:Intent) {runCatching {context.startActivity(intent)}.onFailure { repo.message("系统不支持此操作") }}
    fun output() {
        if(Build.VERSION.SDK_INT>=34 && runCatching { android.media.MediaRouter2.getInstance(context).showSystemOutputSwitcher() }.getOrDefault(false))return
        val panel=if(Build.VERSION.SDK_INT>=29)Intent(Settings.Panel.ACTION_VOLUME)else Intent(Settings.ACTION_SOUND_SETTINGS)
        external(panel)
    }
}

@Composable
internal fun Root(vm:MusicVM, observeNav: ((Nav)->Unit)?=null) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val pager=rememberPagerState {tabs.size}
    val n=remember(pager) { Nav(vm,scope,ctx,pager) }
    if(observeNav!=null) DisposableEffect(n,observeNav) { observeNav(n);onDispose{} }
    var initialTabApplied by rememberSaveable {mutableStateOf(false)}
    val prefs by vm.app.prefsState.collectAsStateWithLifecycle()
    val dark=if(prefs.on("auto"))isSystemInDarkTheme()else prefs.on("dark",false)
    val palette=remember(prefs,dark){ Palette(dark,prefs) }
    val account by vm.app.account.state.collectAsStateWithLifecycle()
    val cloud=account.cloud
    LaunchedEffect(cloud){
        n.target=null;n.sheet="";n.lastSearch=null
        if(cloud==null)n.expand(false)
    }
    val status by vm.deck.collectAsStateWithLifecycle()
    val view=LocalView.current
    // Match the surface currently behind the status icons, including a
    // paused predictive gesture. targetOpen stays true until finger-up.
    val large=remember(n) { derivedStateOf { n.motion.progress>.947f } }.value
    SideEffect {
        n.motion.reduceMotion=palette.reduced
        n.motion.motionPercent=prefs.num("motion",100)
    }
    val mounted by remember(n){derivedStateOf { n.motion.isMounted }}
    LaunchedEffect(mounted){
        if(!mounted)n.lyric=false
    }
    SideEffect {
        WindowCompat.getInsetsController((ctx as MainActivity).window,view).apply {
            isAppearanceLightStatusBars=!dark&&!large
            isAppearanceLightNavigationBars=!dark&&!large
        }
    }
    LaunchedEffect(Unit) {

        if(!initialTabApplied){
            initialTabApplied=true
            pager.scrollToPage(vm.app.startPage())
        }
        vm.repo.messages.collect { Toast.makeText(ctx,it,Toast.LENGTH_SHORT).show() }
    }
    LaunchedEffect(status.id,cloud){ if(cloud?.lookup(status.id)==null)n.expand(false) }
    val page=if(Build.VERSION.SDK_INT>=31)rememberCouiBackdrop() else null
    val main:@Composable (CouiBackdrop?,Modifier)->Unit={window,windowLayer->
        CompositionLocalProvider(com.itos.coui.dialog.LocalWindowBackMotion provides !palette.reduced,
            LocalNav provides n,LocalPalette provides palette,LocalDeck provides status,
            LocalPageSource provides page,LocalWindowSource provides window) {
            val frames=if(!palette.reduced)Modifier.preferredFrameRate(FrameRateCategory.High) else Modifier
            Box(Modifier.fillMaxSize().background(palette.bg)) {
                BoxWithConstraints(Modifier.fillMaxSize().then(frames).then(if(status.id!=null)Modifier.playerSheetDrag(n.motion) else Modifier).then(windowLayer)){
                    val width=maxWidth;val height=maxHeight
                    val active=n.primary&&!n.searching
                    LaunchedEffect(n.searching,n.searchGesture,palette.reduced) {
                        if(n.searchGesture) return@LaunchedEffect
                        val target=if(n.searching)1f else 0f
                        if(palette.reduced)n.searchReveal=target
                        else animate(n.searchReveal,target,animationSpec=spring(.91f,320f)) { value,_ ->
                            n.searchReveal=value.coerceIn(0f,1f)
                        }
                        n.searchSlide=false
                    }
                    // Only dock/mini geometry depends on every frame of navigation.
                    val reveal=remember(n,palette.reduced) { derivedStateOf {
                        val visible=n.primary&&!n.searching
                        if(palette.reduced) { if(visible)1f else 0f }
                        else (1f-(n.rootTransition?.relativeDepth ?: if(n.primary)0f else 1f)).coerceIn(0f,1f)*(1-n.searchReveal)
                    } }
                    val hidden=remember(n) { derivedStateOf { n.motion.progress>=.9995f && n.motion.targetOpen } }
                    val bottom=WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
                    val padding=bottom+22.dp+if(active)64.dp else 0.dp
                    val tail=padding+if(status.id!=null)66.dp else 0.dp
                    val radius=rememberNavSystemCornerRadius()
                    // Predictive route preview follows the system back gesture by default.
                    // Reduced motion is the only app-level opt-out; older stored "edgeBack"
                    // values are intentionally ignored now that the setting was removed.
                    val interactiveBack=!palette.reduced
                    // Match RainMusic's NavDisplay ownership. A player/lyrics or a filter
                    // preview must never move the route behind it or pop it on release.
                    val suspendedOwner=remember {
                        object:NavigationEventDispatcherOwner {
                            override val navigationEventDispatcher=NavigationEventDispatcher().also { it.isEnabled=false }
                        }
                    }
                    val overlay=n.full || (!n.primary && n.current.filtering) ||
                        (n.primary && n.searching) || n.sheet.isNotEmpty() || n.prompt!=null
                    val systemOwner=LocalNavigationEventDispatcherOwner.current ?: (ctx as MainActivity)
                    val routeOwner=if(interactiveBack && !overlay)systemOwner else suspendedOwner
                    Box(Modifier.fillMaxSize().drawWithContent { if(!hidden.value)drawContent() }
                        .then(if(Build.VERSION.SDK_INT>=31&&page!=null)Modifier.couiBackdrop(page)else Modifier).background(palette.bg)){
                        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides routeOwner) {
                            NavDisplay(backStack=n.stack,modifier=Modifier.fillMaxSize(),
                                onBack={ if(!n.primary && !n.full && !n.current.filtering)n.back() },
                                transition=if(palette.reduced)NavTransitions.None else NavTransitions.MiuixDefault,
                                effects=NavDisplayEffects(enableCornerClip=true,
                                    cornerClipRadius=if(width>=600.dp)0.dp else radius,
                                    dimAmount=.5f,backdropColor=palette.bg)){
                                entry<Page>(contentKey={it.navigationId}){p->
                                    Destination(n,p,pager,height,tail,mounted)
                                }
                            }
                        }
                    }
                    OverlayBack(n)
                    // The stack still uses its normal one-step transition on release.
                    BackHandler(enabled=!interactiveBack && !n.full && !n.primary &&
                        !n.current.filtering && n.sheet.isEmpty() && n.prompt==null) { n.back() }
                    Dock(n,active,reveal,bottom,pager,hidden)
                    cloud?.lookup(status.id)?.let { song->
                        PlayerLayer(song,width,height,bottom,WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),reveal)
                    }
                }
                Panels()
            }
        }
    }
    MaterialTheme(colorScheme=if(dark)androidx.compose.material3.darkColorScheme() else androidx.compose.material3.lightColorScheme()) {
        val family=FontFamily.Default
        val baseText=androidx.compose.material3.LocalTextStyle.current.copy(fontFamily=family)
        androidx.compose.material3.ProvideTextStyle(baseText) {
            if(Build.VERSION.SDK_INT>=31){
                val system=remember {
                    val base=CouiTypography()
                    base.copy(body=base.body.copy(fontFamily=family),label=base.label.copy(fontFamily=family),
                        menuItem=base.menuItem.copy(fontFamily=family),chipLabelFontFamily=family,
                        dialogTitleFontFamily=family,dialogMessageFontFamily=family,dialogButtonFontFamily=family,
                        dialogInputFontFamily=family,dialogCounterFontFamily=family)
                }
                CouiTheme(darkTheme=dark,typography=system) {
                    com.itos.coui.menu.ProvideCouiMenuBackdrop(isolateContent=false) { layer->
                        main(com.itos.coui.menu.rememberCouiWindowBackdrop(),layer)
                    }
                }
            }else main(null,Modifier)
        }
    }
}

@Composable private fun Destination(n:Nav,p:Page,pager:PagerState,height:Dp,tail:Dp,mounted:Boolean){
    val roots=p.depth==0
    val transition=LocalNavTransitionScope.current
    DisposableEffect(p,transition) {
        p.transition=transition
        if(roots)n.rootTransition=transition
        onDispose {
            if(p.transition===transition)p.transition=null
            if(roots && n.rootTransition===transition)n.rootTransition=null
        }
    }
    if(Build.VERSION.SDK_INT>=31&&p.isAbout){ AboutScreen(p);return }
    val c=colors
    val screen=if(roots)n.roots[n.tab] else p
    val search=roots&&n.searching
    val focus=if(roots)n.searchReveal else 0f
    val categories=roots && (search || focus>0f) && n.query.isNotBlank()
    val top=WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val start=maxOf(top+if(roots)26.dp else 56.dp,height*.112f)
    val head=start+50.dp
    val hasFilter=!roots && screen.cloud?.supportsFilter==true
    val stickyTop=top+filterTop
    val pixels=with(LocalDensity.current){
        (if(hasFilter)head-stickyTop else start-top+24.dp).toPx().coerceAtLeast(1f)
    }
    val collapsed by remember(screen,pixels){derivedStateOf{
        if(screen.holdHeader || screen.list.firstVisibleItemIndex>0)1f
        else (screen.list.firstVisibleItemScrollOffset/pixels).coerceIn(0f,1f)
    }}
    val listHead=if(screen.holdHeader)stickyTop else head
    val searchDistance=with(LocalDensity.current){32.dp.toPx()}
    val resultCollapse by remember(n,searchDistance) { derivedStateOf {
        val list=n.resultsList
        if(list.firstVisibleItemIndex>0)1f else (list.firstVisibleItemScrollOffset/searchDistance).coerceIn(0f,1f)
    } }
    val behind=if(Build.VERSION.SDK_INT>=31)rememberCouiBackdrop() else null
    CompositionLocalProvider(LocalPageSource provides behind) {
        Box(Modifier.fillMaxSize().background(c.bg)){
            Box(Modifier.fillMaxSize().then(if(Build.VERSION.SDK_INT>=31&&behind!=null)Modifier.couiBackdrop(behind)else Modifier).background(c.bg)){
                if(roots)HorizontalPager(state=pager,modifier=Modifier.fillMaxSize().graphicsLayer {alpha=1-focus},
                    beyondViewportPageCount=0,userScrollEnabled=!n.searching&&!mounted&&n.primary
                ){ i->PageBody(n.roots[i],start+50.dp,tail) }
                else PageBody(p,listHead,tail)
                if(focus>0f||search)Box(Modifier.fillMaxSize().background(c.bg.copy(focus))
                    .graphicsLayer {
                        alpha=focus
                        translationX=if(n.searchSlide)(1-focus)*size.width else 0f
                        translationY=if(n.searchSlide)0f else (1-focus)*26.dp.toPx()
                    }.imePadding()){
                    SearchResults(top+if(categories)120.dp else 90.dp,tail)
                }
            }
            val blur=collapsed*(1-focus)+resultCollapse*focus
            Header(screen,top,start,collapsed,focus,roots&&n.tab==0,search,categories,blur)
        }
    }
}

@Composable private fun PageBody(p:Page,head:Dp,tail:Dp){
    val n=nav;val c=colors
    val cloud=n.app.account.state.collectAsStateWithLifecycle().value.cloud
    val home=p===n.roots[0]
    val chart=p===n.roots[1]
    val profile=p===n.roots[2]
    val remote = p.cloud?.takeIf { it.owner == cloud?.owner && it.kind in
        setOf(CloudKind.LISTS,CloudKind.DETAIL,CloudKind.LIKED) }
    val refreshable=(home||chart||remote!=null)&&cloud!=null
    var busy by remember(p){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val pageContent=pageItems(p)
    val effect=if(Build.VERSION.SDK_INT>=31&&!c.reduced)rememberCouiOverscrollEffect(prefs.on("haptic"))else null
    PullToRefreshBox(isRefreshing=busy,onRefresh={
        if(cloud!=null&&!busy){
            val kinds=if(chart)listOf(CloudKind.CHARTS) else listOf(CloudKind.RECOMMEND,CloudKind.DAILY,CloudKind.RECENT,CloudKind.CHARTS)
            val routes=remote?.let{listOf(it)} ?: kinds.map { CloudRoute(it) }
            routes.forEach { cloud.load(it, refresh=true) }
            scope.launch {
                busy=true
                try { routes.forEach { cloud.page(it).first { state -> !state.loading } } }
                finally { busy=false }
            }
        }
    },modifier=Modifier.fillMaxSize(),enabled=refreshable){
        LazyColumn(Modifier.fillMaxSize(),state=p.list,overscrollEffect=effect,
            contentPadding=PaddingValues(start=15.dp,end=15.dp,bottom=tail)){
            item("head"){Spacer(Modifier.height(head))}
            pageContent()
        }
    }
}
@Composable
private fun Header(p:Page,top:Dp,start:Dp,collapse:Float,focus:Float,canSearch:Boolean,
                   search:Boolean,categories:Boolean,blur:Float){
    val n=nav;val c=colors;val source=LocalPageSource.current
    val back=p !in n.roots
    val renderer=if(Build.VERSION.SDK_INT>=34)remember { runCatching { CouiFloatingRenderer.standalone() }.getOrNull() }else null
    val refreshRoute=refreshRouteFor(p,n)
    val hasFilter=p.cloud?.supportsFilter==true && refreshRoute!=null
    val bar:@Composable ()->Unit={
        Column {
        Box(Modifier.fillMaxWidth().padding(top=top).height(60.dp).padding(horizontal=14.dp)){
            if(back)Box(Modifier.align(Alignment.CenterStart),contentAlignment=Alignment.Center){
                val icon:@Composable ()->Unit={ Icon(MeloIcons.Filled.Back,"返回",Modifier.size(22.dp),c.ink) }
                if(refreshRoute!=null && Build.VERSION.SDK_INT>=34 && source!=null) {
                    TopAppBarButtonGroup { TopAppBarButton(onClick=n::back){ icon() } }
                } else Box(Modifier.size(48.dp).press { n.back() },contentAlignment=Alignment.Center){
                    Box(Modifier.size(40.dp).glass(),contentAlignment=Alignment.Center){ icon() }
                }
            }
            if(refreshRoute!=null) Box(Modifier.align(Alignment.CenterEnd)){
                RefreshAction(refreshRoute)
            }
            if(canSearch){
                if(Build.VERSION.SDK_INT>=34&&renderer!=null&&source!=null) {
                    val state=rememberCouiTopAppBarSearchState(search,renderer,if(n.searchGesture)focus else null)
                    var pending by remember { mutableStateOf(false) }
                    val keyboard=LocalSoftwareKeyboardController.current
                    val style=CouiTopAppBarButtonDefaults.style(search=true).copy(cursorColor=c.highlight)
                    Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically){
                        TopAppBarSearch(modifier=Modifier.weight(1f),state=state,style=style,query=n.query,onQueryChange={n.query=it},
                            onSearch={n.saveQuery();keyboard?.hide()},placeholder=hint,focusPending=pending,onFocused={pending=false},
                            endPadding=0.dp,trailingIcon={if(n.query.isNotEmpty())Glyph(Icons.Rounded.Cancel,"清除",18,c.muted){n.query=""}},
                            action={Label("取消",15,if(c.dark)Color.White else Color.Black)},onActionClick={keyboard?.hide();n.back()}){}
                        TopAppBarButtonGroup {
                            TopAppBarSearchButton(state=state,style=style,onClick={n.query="";n.filter=0;n.searching=true;pending=true},contentDescription="搜索")
                        }
                    }
                } else CompactSearch(focus,search)
            }
        }
        if(categories)Box(Modifier.graphicsLayer{alpha=focus;translationY=12.dp.toPx()*(1-focus)}){ SearchCategories() }
        // Keep the search capsule inside the toolbar scope so it samples the
        // progressively blurred surface, never raw scrolling text or itself.
        if(hasFilter)PlaylistFilter(p,(start+50.dp-top-filterTop).coerceAtLeast(0.dp),collapse)
        }
    }
    val fadeHeight=top+when { hasFilter->filterTop+filterHeight+5.dp; categories->142.dp; else->90.dp }
    if(Build.VERSION.SDK_INT>=31&&source!=null) TopAppBarSurface(backdrop=source,fadeHeight=fadeHeight,bottomExtension=if(hasFilter)5.dp else 30.dp,
        referenceBlurRadius=prefs.num("blur",26).dp.coerceAtLeast(1.dp),backgroundAlpha=blur,skipIdleBlur=true,
        gradientSpeed=when { hasFilter->5f; categories->2.35f; else->null },
        gradientColor=c.bg,useCouiBlur=true,content=bar)
    else {
        Box(Modifier.fillMaxWidth().height(fadeHeight).alpha(blur).background(Brush.verticalGradient(listOf(c.bg,c.bg.copy(.93f),Color.Transparent))))
        bar()
    }
    val inset=if(back)66 else 16
    val x=24.dp+(inset-24).dp*collapse
    val y=start+(top+15.dp-start)*collapse
    val weight=if(collapse<.65f)FontWeight.Bold else FontWeight.SemiBold
    if(!back){
        Box(Modifier.fillMaxWidth().clipToBounds().alpha(1-focus)){
            n.roots.forEachIndexed { i,rootPage->
                if(abs(i-n.tab)<=1){
                    val distance=with(LocalDensity.current){ (start-top+24.dp).toPx() }
                    val percent by remember(rootPage,distance){derivedStateOf{
                        if(rootPage.list.firstVisibleItemIndex>0)1f else (rootPage.list.firstVisibleItemScrollOffset/distance).coerceIn(0f,1f)
                    }}
                    Text(rootPage.name,Modifier.fillMaxWidth().graphicsLayer {
                        translationX=(i-n.pager.currentPage-n.pager.currentPageOffsetFraction)*size.width
                    }.padding(start=24.dp-8.dp*percent,top=start+(top+15.dp-start)*percent,end=74.dp),
                        color=c.ink,fontSize=(36f-15f*percent).sp,
                        fontWeight=if(percent<.65f)FontWeight.Bold else FontWeight.SemiBold,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }else Text(p.liveName,Modifier.padding(start=x,top=y,end=14.dp+if(refreshRoute!=null)52.dp*collapse else 0.dp).alpha(1-focus),
        color=c.ink,fontSize=(36f-15f*collapse).sp,fontWeight=weight,maxLines=1,overflow=TextOverflow.Ellipsis)
}

@Composable private fun BoxScope.Dock(n:Nav,active:Boolean,reveal:State<Float>,bottom:Dp,pager:PagerState,hidden:State<Boolean>) {
    val amount=reveal.value
    val c=colors;val source=LocalPageSource.current
    val items=remember {listOf(CouiNavigationItem("首页",CouiAppIcons.Outlined.NavHome,CouiAppIcons.Filled.NavHome),
        CouiNavigationItem("榜单",CouiAppIcons.Outlined.NavFollow,CouiAppIcons.Filled.NavFollow),
        CouiNavigationItem("我的",CouiAppIcons.Outlined.NavMe,CouiAppIcons.Filled.NavMe)) }
    val dock=Modifier.align(Alignment.BottomCenter).drawWithContent { if(!hidden.value)drawContent() }.graphicsLayer {
        val bounds=n.motion.barBounds
        if(bounds.height>0f)translationY=n.motion.containerRect(n.motion.progress).bottom-bounds.bottom
    }
    val renderer=if(Build.VERSION.SDK_INT>=34)remember { runCatching { CouiFloatingRenderer() }.getOrNull() }else null
    if(Build.VERSION.SDK_INT>=34&&renderer!=null&&source!=null){
        val base=CouiNavigationBarDefaults.material(c.dark)
        val mat=base.copy(blurRadius=with(LocalDensity.current){prefs.num("blur",26).dp.toPx()},
            secondColor=base.secondColor.copy(alpha=prefs.num("opacity",if(c.dark)78 else 68)/100f))
        val sides=CouiNavigationBarDefaults.transparentActionStyle(c.dark,mat)
        NavigationBar(modifier=dock,backdrop=source,renderer=renderer,items=items,selectedIndex=n.tab,visible=active,visibilityProgress=amount,material=mat,pagerState=pager,
            leftAction=CouiNavigationBarAction(MeloIcons.Filled.Favorite,"我喜欢的音乐",{n.online(CloudKind.LIKED)},style=sides),
            rightAction=CouiNavigationBarAction(MeloIcons.Filled.Setting,"设置",{n.go("设置")},style=sides),
            dark=c.dark,hapticFeedbackEnabled=prefs.on("haptic"),onSelection=n::selectPage)
    }else if(amount>.01f)Row(dock.fillMaxWidth().padding(start=16.dp,end=16.dp,bottom=bottom+10.dp).alpha(amount),
        horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Glyph(MeloIcons.Filled.Favorite,"喜欢",24,mod=Modifier.size(54.dp).glass()){n.online(CloudKind.LIKED)}
        Row(Modifier.weight(1f).height(54.dp).glass()){
            items.forEachIndexed { i,item->
                Column(Modifier.weight(1f).fillMaxHeight().press {n.selectPage(i)},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                    Icon(if(i==n.tab)item.selectedIcon else item.icon,null,Modifier.size(23.dp),if(i==n.tab)c.ink else c.soft)
                    Label(tabs[i],11)
                }
            }
        }
        Glyph(MeloIcons.Filled.Setting,"设置",24,mod=Modifier.size(54.dp).glass()){n.go("设置")}
    }
}

// Match RainMusic: predictive back is owned by the system navigation gesture and
// Miuix page transitions. Player/lyrics, search and filter are in-page back steps;
// they keep their state while the finger is down and animate back after release.
@Composable private fun OverlayBack(n:Nav) {
    val current=n.current
    val filterActive=!n.primary && current.filtering
    val keyboard=LocalSoftwareKeyboardController.current
    BackHandler(enabled=(n.full || filterActive || (n.primary && n.searching)) &&
        n.sheet.isEmpty() && n.prompt==null) {
        when {
            n.full -> if(n.lyric) n.lyric=false else n.motion.close()
            filterActive -> {
                keyboard?.hide()
                current.closeFilter()
            }
            n.primary && n.searching -> n.back()
        }
    }
}

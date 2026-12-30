@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.melo.music

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import java.io.IOException
import androidx.media3.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

val modes=listOf("顺序播放","列表循环","单曲循环","随机播放")
fun Song.item()=MediaItem.Builder().setMediaId(id).setUri(id)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
        .setArtworkUri(coverAddress(image,true)?.let(android.net.Uri::parse))
        .setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()
private fun Player.mode()=when {
    shuffleModeEnabled -> 3
    repeatMode==Player.REPEAT_MODE_ONE -> 2
    repeatMode==Player.REPEAT_MODE_ALL -> 1
    else -> 0
}
private fun Player.selectMode(m:Int) {
    repeatMode=when(m) { 0->Player.REPEAT_MODE_OFF;2->Player.REPEAT_MODE_ONE;else->Player.REPEAT_MODE_ALL }
    shuffleModeEnabled=m==3
}

private class CloudPlaybackError(val userMessage:String):IOException(userMessage)
internal fun String.remoteId()=startsWith("melo-cloud://")

class PlaybackService:MediaSessionService() {
    private lateinit var session:MediaSession
    private val app get()=application as Melo
    private val repo get()=app.repository
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var initialized=false
    private var ownerUid:Long?=null
    private var ids=emptyList<String>()
    private val player get()=session.player
    override fun onCreate() {
        super.onCreate()
        val sources=ResolvingDataSource.Factory(DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(false)) { spec->
            if(spec.uri.scheme!="melo-cloud")throw CloudPlaybackError("只支持网易云音乐库中的歌曲") else {
                val url=try {
                    app.account.state.value.cloud?.stream(spec.uri.toString(), allowCached = true)
                        ?:throw CloudFailure(1406,"请重新登录网易云音乐")
                }catch(e:Exception){
                    throw CloudPlaybackError(cloudMessage(e))
                }
                spec.withUri(android.net.Uri.parse(url))
            }
        }
        val engine=ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(sources)).setAudioAttributes(AudioAttributes.DEFAULT,true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build()
        val launch=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session=MediaSession.Builder(this,engine).setSessionActivity(launch)
            .setBitmapLoader(SessionCovers(scope,app.covers)).build()
        engine.addListener(object:Player.Listener {
            override fun onPlayerError(error:PlaybackException) {
                val cause=generateSequence<Throwable>(error){it.cause}.filterIsInstance<CloudPlaybackError>().firstOrNull()
                repo.message(cause?.userMessage?:if(player.currentMediaItem?.mediaId?.remoteId()==true)
                    "网易云播放失败，请检查网络或重新获取播放权限" else "当前曲目无法播放")
            }
            override fun onEvents(player:Player,events:Player.Events) {
                if(events.contains(Player.EVENT_TIMELINE_CHANGED)) ids=List(player.mediaItemCount){ player.getMediaItemAt(it).mediaId }

                if(events.containsAny(Player.EVENT_TIMELINE_CHANGED,Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,Player.EVENT_POSITION_DISCONTINUITY)) persist()
            }
        })
        scope.launch {
            app.account.state.map { it.cloud }.distinctUntilChanged().collectLatest { cloud->
                if(cloud==null){
                    initialized=false
                    ownerUid=null
                    if(engine.mediaItemCount>0){
                        engine.pause()
                        engine.clearMediaItems()
                    }
                    return@collectLatest
                }
                // Only a real sign-out or account switch stops and discards what is playing.
                if(ownerUid!=cloud.uid){
                    initialized=false
                    ownerUid=cloud.uid
                    if(engine.mediaItemCount>0){
                        engine.pause()
                        engine.clearMediaItems()
                    }
                }
                val resume=repo.loadQueue(cloud.uid)
                if(resume!=null && engine.mediaItemCount==0) {
                    try {
                        // Restore only the saved queue IDs directly; there is no library scan to wait for.
                        val tracks=cloud.restoreTracks(resume.songIds)
                        if(tracks.isNotEmpty()&&engine.mediaItemCount==0&&cloud.isOpen){
                            val original=resume.songIds.getOrNull(resume.index)
                            val index=tracks.indexOfFirst {it.cloud?.songId==original}
                            engine.selectMode(resume.mode.coerceIn(0,3))
                            engine.setMediaItems(tracks.map {it.item()},index.coerceAtLeast(0),if(index<0)0L else resume.position)
                        }
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){repo.message("暂时无法恢复上次的播放队列")}
                }
                initialized=true
                while(isActive){delay(7500);if(engine.isPlaying)persist()}
            }
        }
        // Warm the current track as soon as the real media item changes.
        // The notification and the full player share the same artwork job.
        val now=MutableStateFlow<String?>(null)
        engine.addListener(object:Player.Listener{
            override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int) {
                now.value=mediaItem?.mediaId
            }
        })
        scope.launch {
            now.collectLatest { id ->
                val cloud=app.account.state.value.cloud ?: return@collectLatest
                val song=cloud.lookup(id) ?: return@collectLatest
                cloud.warmLyrics(song.id)
                app.covers.load(song.image,true)
                delay(650)
                if(!engine.hasNextMediaItem() || engine.currentMediaItem?.mediaId!=id)return@collectLatest
                val next=cloud.lookup(engine.getMediaItemAt(engine.nextMediaItemIndex).mediaId) ?: return@collectLatest
                if(next.id!=id && engine.playWhenReady){
                    cloud.warmLyrics(next.id)
                    app.covers.load(next.image,false)
                }
            }
        }
        scope.launch {
            app.prefsState.map { it.num("speed",100) }.distinctUntilChanged().collect { engine.setPlaybackSpeed(it/100f) }
        }
        scope.launch {
            app.sleepUntil.collectLatest { target->
                if(target!=0L) {
                    delay((target-SystemClock.elapsedRealtime()).coerceAtLeast(0))
                    engine.pause()
                    app.sleepUntil.value=0
                }
            }
        }
    }
    private fun persist(){
        if(!initialized)return
        val cloud=app.account.state.value.cloud?:return
        repo.saveQueue(cloud,ids,player.currentMediaItemIndex,player.currentPosition,player.mode())
    }
    override fun onGetSession(controllerInfo:MediaSession.ControllerInfo)=session
    override fun onTaskRemoved(rootIntent:Intent?) {
        persist()
        if(!player.playWhenReady || player.mediaItemCount==0 || player.playbackState==Player.STATE_ENDED)stopSelf()
    }
    override fun onDestroy() {
        persist()
        scope.cancel()
        player.release()
        session.release()
        super.onDestroy()
    }
}

internal fun hasPlaybackIntent(playWhenReady:Boolean,playbackState:Int,failed:Boolean):Boolean =
    playWhenReady && playbackState!=Player.STATE_ENDED && !failed

data class Deck(val ids:List<String> = emptyList(),val index:Int=0,val playing:Boolean=false,
                val buffering:Boolean=false,val mode:Int=0,val failure:Boolean=false) {
    val id get()=ids.getOrNull(index)
}

class MusicVM(application:android.app.Application):AndroidViewModel(application),Player.Listener {
    val app=application as Melo
    val repo=app.repository
    val deck=MutableStateFlow(Deck())
    val position=MutableStateFlow(0L)
    val seekSerial=MutableStateFlow(0L)
    private val future=MediaController.Builder(app, SessionToken(app,ComponentName(app,PlaybackService::class.java))).buildAsync()
    private var controller:MediaController?=null
    init {
        future.addListener({
            runCatching {
                val p=future.get()
                controller=p;p.addListener(this);refresh(p,true)
            }.onFailure { repo.message("播放服务连接失败，请重新打开应用") }
        },app.mainExecutor)
        viewModelScope.launch {
            position.subscriptionCount.collectLatest { subscribers->
                if(subscribers>0)while(isActive) {
                    controller?.let { if(it.currentMediaItem!=null)position.value=it.currentPosition.coerceAtLeast(0) }
                    delay(if(deck.value.playing)150 else 500)
                }
            }
        }
    }
    private fun refresh(p:Player,reload:Boolean){
        val queue=if(reload)List(p.mediaItemCount){p.getMediaItemAt(it).mediaId} else deck.value.ids
        // `playing` describes the user's play intent, not whether PCM is flowing right now.
        // ExoPlayer reports isPlaying=false while a new track buffers; using that here flipped
        // the play button and shrank the cover, and the next tap paused the pending start.
        val active=hasPlaybackIntent(p.playWhenReady,p.playbackState,p.playerError!=null)
        deck.value=Deck(queue,p.currentMediaItemIndex,active,p.playbackState==Player.STATE_BUFFERING,p.mode(),p.playerError!=null)
        position.value=p.currentPosition.coerceAtLeast(0)
    }
    override fun onEvents(player:Player,events:Player.Events){
        refresh(player,events.contains(Player.EVENT_TIMELINE_CHANGED))
        if(events.containsAny(Player.EVENT_TIMELINE_CHANGED,Player.EVENT_IS_PLAYING_CHANGED))prefetchNearby()
    }
    private fun prefetchNearby(){
        val cloud=app.account.state.value.cloud?:return
        val queue=deck.value.ids
        val index=deck.value.index
        if(index !in queue.indices)return
        cloud.prefetch(listOfNotNull(queue.getOrNull(index+1),queue.getOrNull(index-1)))
    }
    private fun use(block:Player.()->Unit) { controller?.let { it.block() }?:repo.message("播放服务正在连接") }
    private fun Player.start(){
        if(playbackState==Player.STATE_ENDED)seekToDefaultPosition()
        if(playbackState==Player.STATE_IDLE)prepare()
        play()
    }
    fun play(songs:List<Song>,at:Int=0,shuffle:Boolean=false) {
        if(songs.isEmpty()) {repo.message("列表中还没有歌曲");return}
        val playable=songs.filter {it.cloud?.playable!=false}
        if(playable.isEmpty()){repo.message("当前没有获准完整播放的歌曲");return}
        if(!shuffle&&songs.getOrNull(at)?.cloud?.playable==false){
            repo.message("该曲未获完整播放权限，仍可查看曲目信息");return
        }
        use {
            val index=if(shuffle)playable.indices.random() else playable.indexOf(songs.getOrNull(at)).coerceAtLeast(0)
            if(shuffle) selectMode(3) else if(shuffleModeEnabled) shuffleModeEnabled=false
            setMediaItems(playable.map { it.item() },index,0L)
            start()
        }
    }
    fun toggle()=use {
        if(hasPlaybackIntent(playWhenReady,playbackState,playerError!=null))pause() else start()
    }
    fun skip(next:Boolean)=use {
        if(mediaItemCount>0){
            if(next&&hasNextMediaItem())seekToNextMediaItem()
            else if(!next&&hasPreviousMediaItem())seekToPreviousMediaItem()
            else seekTo(if(next)0 else mediaItemCount-1,0)
            start()
        }
    }
    fun choose(index:Int)=use { if(index in 0 until mediaItemCount){seekTo(index,0);start()} }
    fun seek(ms:Long)=use {
        val target=ms.coerceAtLeast(0)
        position.value=target
        seekSerial.value++
        seekTo(target)
    }
    fun add(s:Song,next:Boolean)=use {
        if(s.cloud?.playable==false){repo.message("该曲未获完整播放权限");return@use}
        val pos=if(next && mediaItemCount>0)currentMediaItemIndex+1 else mediaItemCount
        addMediaItem(pos,s.item())
        repo.message(if(next)"已设为下一首" else "已加入播放队列")
    }
    fun remove(i:Int)=use { if(i in 0 until mediaItemCount)removeMediaItem(i) }
    fun clear()=use { pause(); clearMediaItems() }
    fun move(i:Int,j:Int)=use { if(i in 0 until mediaItemCount && j in 0 until mediaItemCount)moveMediaItem(i,j) }
    fun mode(m:Int=(deck.value.mode+1)%4)=use { selectMode(m);repo.message(modes[m]) }
    fun sleep(minutes:Int) {
        app.sleepPreset=minutes
        app.sleepUntil.value=if(minutes==0)0L else SystemClock.elapsedRealtime()+minutes*60000L
        repo.message(if(minutes==0)"定时已取消" else minutes.toString()+" 分钟后暂停")
    }
    override fun onCleared(){ controller?.removeListener(this);MediaController.releaseFuture(future) }
}

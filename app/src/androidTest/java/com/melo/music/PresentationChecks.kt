@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.melo.music

import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import kotlinx.coroutines.*
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger

/** Test only. No audio source, remote cover, login, or playback request. */
internal suspend fun checkPresentation(app:Melo,results:Bundle)=coroutineScope {
    val path=File(app.cacheDir,"art-check-"+System.nanoTime())
    val png=ByteArrayOutputStream().apply{
        Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888).also {
            it.eraseColor(0xff389781.toInt())
            it.compress(Bitmap.CompressFormat.PNG,100,this)
            it.recycle()
        }
    }.toByteArray()
    val addr="https://p1.music.126.net/fixture.png"
    val downloads=AtomicInteger()
    val store=CoverStore(this,{path}) {
        downloads.incrementAndGet()
        Thread.sleep(120)
        png
    }
    try {
        val requests=List(8){async {store.load(addr,true)}}
        val image=requireNotNull(requests.awaitAll().first())
        check(downloads.get()==1 && image.bitmap.width==96)
        check(store.load(addr,true)===image)
        val fresh=CoverStore(this,{path}) {error("second network request")}
        check(fresh.load(addr,true)?.bitmap?.width==96)
        results.putString("imageSingleFlightMemoryAndDisk","PASS")
        val item=Song("melo-cloud://fixture/44","Art check","A","B",1000,image=addr).item()
        check(item.mediaMetadata.artworkUri!=null)
        val provider=SessionCovers(this,fresh)
        withContext(Dispatchers.Main) {
            val player=ExoPlayer.Builder(app).build()
            val session=MediaSession.Builder(app,player).setId("melo-art-check")
                .setBitmapLoader(provider).build()
            try {
                val controller=MediaController(app,session.platformToken)
                player.setMediaItem(item)
                val started=SystemClock.elapsedRealtime()
                var cover:Bitmap?=null
                while(cover==null && SystemClock.elapsedRealtime()-started<5500){
                    delay(55)
                    val metadata=controller.metadata ?: continue
                    cover=metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                        ?:metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
                        ?:metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                }
                check(cover!=null && cover.width>0){"No bitmap in framework metadata: "+controller.metadata?.keySet()}
                results.putString("frameworkSessionCover","PASS")
            } finally {session.release();player.release()}
        }
    } finally {
        store.clear().join()
        path.delete()
    }
}

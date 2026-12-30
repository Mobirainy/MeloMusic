@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.melo.music

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.util.BitmapLoader
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import kotlin.math.max

private const val SMALL=224
private const val LARGE=864
private const val MAX_BYTES=2*1024*1024
private const val MAX_DISK=64L*1024*1024
private const val MAX_AGE=7*24*60*60*1000L
private val sizeQuery=Regex("([?&])param=\\d+y\\d+(?=&|$)")

internal fun coverAddress(raw:String?,big:Boolean):String? {
    val url=mediaAddress(raw ?: return null) ?: return null
    val parsed=URI(url)
    if(parsed.host?.endsWith(".music.126.net",true)!=true)return null
    val n=if(big)LARGE else SMALL
    val parameter="param=${n}y$n"
    return when {
        parsed.rawQuery==null -> "$url?$parameter"
        sizeQuery.containsMatchIn(url) -> sizeQuery.replaceFirst(url,"$1$parameter")
        else -> url // Preserve opaque query parameters exactly.
    }
}

internal fun decodePicture(bytes:ByteArray,target:Int):Bitmap? {
    if(bytes.isEmpty() || bytes.size>MAX_BYTES)return null
    val opts=BitmapFactory.Options().apply {inJustDecodeBounds=true}
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
    if(opts.outWidth !in 1..16384 || opts.outHeight !in 1..16384)return null
    opts.inJustDecodeBounds=false
    opts.inSampleSize=1
    while(max(opts.outWidth,opts.outHeight)/opts.inSampleSize>target*1.4f)opts.inSampleSize*=2
    return BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
}

internal class CoverStore(
    private val scope:CoroutineScope,
    private val directory:()->File,
    private val fetch:(String)->ByteArray?=::downloadCover
) {
    internal class Image(val bitmap:Bitmap, val artwork:Artwork)
    private val memory=object:LruCache<String,Image>(
        (Runtime.getRuntime().maxMemory()/7L).coerceIn(12L shl 20,40L shl 20).toInt()
    ) {
        override fun sizeOf(key:String,value:Image)=value.bitmap.allocationByteCount
    }
    private class Flight(val job:Deferred<Image?>,var clients:Int=0)
    private val pending=mutableMapOf<String,Flight>()
    private val thumbSlots=Semaphore(5)
    private val largeSlots=Semaphore(2)
    private val diskLock=Any()
    @Volatile private var revision=0
    private var writeCount=0
    private fun file(url:String):File {
        val bytes=MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return File(directory(),java.math.BigInteger(1,bytes).toString(16)+".img")
    }

    fun peek(url:String):Image?=memory.get(url)
    suspend fun load(address:String?,big:Boolean):Image? {
        val url=coverAddress(address,big) ?: return null
        memory.get(url)?.let{return it}
        val flight=synchronized(pending) {
            memory.get(url)?.let{return it}
            val version=revision
            val f=pending[url] ?: Flight(scope.async(Dispatchers.IO,start=CoroutineStart.LAZY) {
                (if(big)largeSlots else thumbSlots).withPermit {
                    val loaded=resolve(url,if(big)LARGE else SMALL,version)
                    synchronized(pending) {
                        if(version==revision && loaded!=null)memory.put(url,loaded)
                    }
                    loaded
                }
            }).also{pending[url]=it}
            f.clients++
            f
        }
        try { return flight.job.await() }
        finally {
            synchronized(pending) {
                if(--flight.clients==0) {
                    pending.remove(url,flight)
                    // Offscreen cells should not leave a queue of stale downloads.
                    if(!flight.job.isCompleted)flight.job.cancel()
                }
            }
        }
    }

    private suspend fun resolve(url:String,target:Int,version:Int):Image? {
        try {
            val path=file(url)
            val cached=runCatching {
                if(path.length() in 1..MAX_BYTES.toLong() &&
                    System.currentTimeMillis()-path.lastModified() in 0..MAX_AGE)
                    decodePicture(path.readBytes(),target) else null
            }.getOrNull()
            val bitmap=cached ?: run {
                currentCoroutineContext().ensureActive()
                val bytes=fetch(url) ?: return null
                val value=decodePicture(bytes,target) ?: return null
                currentCoroutineContext().ensureActive()
                try { write(path,bytes,version) } catch(_:IOException){}
                value
            }
            // Rows only need the pixels. Reserve palette clustering for the
            // full-resolution artwork, with a five-point preview during handoff.
            val palette=if(target==LARGE)extract(bitmap) else List(5) { point->
                val x=(point*2+1)*bitmap.width/10
                val y=((point*4+1)%10)*bitmap.height/10
                androidx.compose.ui.graphics.Color(bitmap.getPixel(x,y))
            }
            val art=Artwork(bitmap.asImageBitmap(),palette)
            bitmap.prepareToDraw()
            return Image(bitmap,art)
        } catch(e:CancellationException){throw e}
        catch(e:Exception){android.util.Log.w("MeloArt","Decode failed: "+e.javaClass.simpleName);return null}
    }

    private fun write(path:File,bytes:ByteArray,version:Int) {
        synchronized(diskLock){
            if(version!=revision)return
            path.parentFile?.mkdirs()
            val tmp=File(path.path+".tmp")
            try {
                tmp.writeBytes(bytes)
                if(!tmp.renameTo(path))return
            } finally {tmp.delete()}
            if(writeCount++%16==0) {
                var size=0L
                directory().listFiles()?.sortedByDescending { it.lastModified() }?.forEach {
                    size+=it.length()
                    if(size>MAX_DISK || System.currentTimeMillis()-it.lastModified()>MAX_AGE)it.delete()
                }
            }
        }
    }

    fun clear():Job {
        synchronized(pending) {
            revision++
            pending.clear()
            memory.evictAll()
        }
        return scope.launch(Dispatchers.IO) {
            synchronized(diskLock){directory().listFiles()?.forEach{it.delete()}}
        }
    }
}

// Android's notification, framework MediaSession and Compose share the same
// fetch/decode/cache. The queue carries lightweight artwork URIs only.
internal class SessionCovers(private val scope:CoroutineScope,private val covers:CoverStore):BitmapLoader {
    override fun supportsMimeType(mimeType:String)=mimeType in setOf("image/jpeg","image/png","image/webp","image/avif")
    override fun loadBitmap(uri:Uri)=request { covers.load(uri.toString(),true)?.bitmap }
    override fun decodeBitmap(data:ByteArray)=request { decodePicture(data,LARGE) }
    private fun request(block:suspend ()->Bitmap?):ListenableFuture<Bitmap> {
        val future=SettableFuture.create<Bitmap>()
        val job=scope.launch(Dispatchers.IO) {
            try {
                val image=block() ?: throw IOException("Cover unavailable")
                val dimension=max(image.width,image.height)
                val factor=384f/dimension
                val scaled=if(dimension<=384)image else Bitmap.createScaledBitmap(image,
                    (image.width*factor).toInt().coerceAtLeast(1),(image.height*factor).toInt().coerceAtLeast(1),true)
                future.set(scaled)
            } catch(e:CancellationException){future.cancel(false);throw e}
            catch(e:Exception){future.setException(e)}
        }
        job.invokeOnCompletion { if(it!=null)future.cancel(false) }
        future.addListener({ if(future.isCancelled)job.cancel() },{ it.run() })
        return future
    }
}

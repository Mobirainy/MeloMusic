package com.melo.music
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RealtimePlaylistTest {
    private fun song(id:String)=NeteaseTrackData(id,"track $id","artist","album",60_000,null)
    @Test fun serverIdsControlOrderAcrossBatches() = runBlocking {
        val ids=(400 downTo 1).map { (it.toLong()+5_000_000_000L).toString() }
        val directory=TrackDirectory(ids.associateWith { it.toLong() },listOf(song("999"),song(ids.last())),400)
        var calls=0
        val result=resolveTracks(directory){ batch ->
            assertTrue(batch.size<=100)
            calls++
            batch.reversed().map(::song)+song("45")
        }
        assertEquals(4,calls)
        assertEquals(ids,result.entries.map{it.id})
        assertEquals(ids.map{it.toLong()},result.entries.map{it.addedAtMs})
    }
    @Test fun clearPlaylistIgnoresStaleTracks()=runBlocking {
        val result=resolveTracks(TrackDirectory(emptyMap(),listOf(song("1")),0)){ error("unexpected lookup") }
        assertTrue(result.entries.isEmpty())
        assertEquals(0,result.expected)
    }
    @Test fun unavailableSongDoesNotPullInAnUnlistedReplacement()=runBlocking {
        val result=resolveTracks(TrackDirectory(linkedMapOf("3" to 0L,"6" to 0L),emptyList(),2)){
            listOf(song("3"),song("9"))
        }
        assertEquals(listOf("3"),result.entries.map{it.id})
        assertEquals(1,result.missing)
    }
    @Test fun animateOnlyContinuousPlayback() {
        assertTrue(shouldGlide(true,7,8,true,false,false))
        assertFalse(shouldGlide(true,7,8,true,true,false))
        assertFalse(shouldGlide(true,7,8,true,false,true))
        assertFalse(shouldGlide(true,7,6,true,false,false))
        assertFalse(shouldGlide(true,7,16000,false,false,false))
        assertFalse(shouldGlide(true,7,8,false,false,false))
    }
}

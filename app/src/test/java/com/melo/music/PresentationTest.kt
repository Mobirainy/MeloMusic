package com.melo.music

import org.junit.Assert.*
import org.junit.Test

class PresentationTest {
    @Test fun outerLyricsStaySoft() {
        assertEquals(0f,lyricBlurDp(0,3,false),0f)
        val levels=(0..7).map{lyricBlurDp(it,3,false)}
        assertTrue(levels.zipWithNext().all{it.first<=it.second})
        assertTrue(levels[4]>levels[2])
        assertTrue(lyricBlurDp(100,8,false)<=6f)
        assertEquals(0f,lyricBlurDp(4,0,false),0f)
        assertEquals(0f,lyricBlurDp(3,5,true),0f)
    }
    @Test fun thumbnailAndMediaUrisAreBounded() {
        val name="https://p1.music.126.net/cover.jpg"
        assertEquals("$name?param=224y224",coverAddress(name,false))
        val full=coverAddress(name,true)
        assertEquals("$name?param=864y864",full)
        assertEquals(full,coverAddress(full,true))
        assertEquals(full,coverAddress(coverAddress(name,false),true))
        assertEquals("$name?key=x",coverAddress("$name?key=x",true))
        assertNull(coverAddress("file:///tmp/test",true))
        assertNull(coverAddress("https://p1.music.126.net.example.com/a",false))
    }
}

package com.melo.music

import org.junit.Test
import org.junit.Assert.assertEquals

class SettingsTest {
    @Test fun settingsRoundRelativeToMinimum(){
        assertEquals(-200,steppedValue(-199f,-500,500,50))
        assertEquals(15,steppedValue(13.2f,5,40,5))
        assertEquals(21,steppedValue(20.7f,12,36,1))
    }
    @Test fun sliderLimits(){
        assertEquals(0,steppedValue(-30f,0,100,5))
        assertEquals(100,steppedValue(111f,0,100,5))
    }
}

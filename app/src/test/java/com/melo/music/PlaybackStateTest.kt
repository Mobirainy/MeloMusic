package com.melo.music

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStateTest {
    @Test fun pendingStartStillCountsAsPlayingIntent() {
        // ExoPlayer reports isPlaying=false while preparing/buffering, but the user asked to play.
        assertTrue(hasPlaybackIntent(true, Player.STATE_BUFFERING, failed = false))
        assertTrue(hasPlaybackIntent(true, Player.STATE_READY, failed = false))
        assertTrue(hasPlaybackIntent(true, Player.STATE_IDLE, failed = false))
    }

    @Test fun pausedEndedAndFailedSessionsDoNotCountAsPlayingIntent() {
        assertFalse(hasPlaybackIntent(false, Player.STATE_READY, failed = false))
        assertFalse(hasPlaybackIntent(false, Player.STATE_BUFFERING, failed = false))
        assertFalse(hasPlaybackIntent(true, Player.STATE_ENDED, failed = false))
        assertFalse(hasPlaybackIntent(true, Player.STATE_READY, failed = true))
    }

    @Test fun karaokeLightingAdvancesOneWordAtATime() {
        val words = listOf(Word(0L, "一"), Word(120L, "二"), Word(300L, "三"))
        assertTrue(lyricLitWordCount(words, -1L) == 0)
        assertTrue(lyricLitWordCount(words, 0L) == 1)
        assertTrue(lyricLitWordCount(words, 119L) == 1)
        assertTrue(lyricLitWordCount(words, 120L) == 2)
        assertTrue(lyricLitWordCount(words, 300L) == 3)
    }
}

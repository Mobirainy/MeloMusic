package com.melo.music

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class ModelTest {
    @Test fun recentQueriesAreDeduplicatedAndBounded() {
        assertEquals(listOf("Melo", "雨"), addQuery(listOf("melo", "雨"), " Melo "))
        assertEquals(listOf("keep"), addQuery(listOf("keep"), "   "))
        val full = (1..30).map { "q$it" }
        val next = addQuery(full, "fresh")
        assertEquals(25, next.size)
        assertEquals("fresh", next.first())
        assertEquals("q24", next.last())
    }

    @Test fun timestampTranslationAndWords() {
        val rows = parseLyrics("[offset:-50]\n[00:01.5][00:04]甲\n[00:01.50]a\n[00:03.010]<00:03.01>乙<00:03.56>丙")
        assertEquals(listOf(1450L, 2960L, 3950L), rows.map { it.at })
        assertEquals("a", rows.first().translation)
        assertEquals("乙丙", rows[1].text)
        assertEquals(3510L, rows[1].words.last().at)
        assertEquals(1, rows.active(2960L))
        assertEquals(0, rows.active(2959L))
        assertEquals(2, rows.active(3990L))
    }

    @Test fun ignoreNonLyricsAndClampClock() {
        assertTrue(parseLyrics("[ti:Title]\n[ar:Name]\n[00:00.00]").isEmpty())
        assertEquals("0:00", clock(-1))
        assertEquals("61:01", clock(3661000))
    }

    @Test fun weapiEncryptsWithPresetKeyAndRsaEnvelope() {
        val known = "{\"id\":123,\"limit\":30}"
        val first = NeteaseCrypto.aesEncrypt(known, "0CoJUm6Qyw8W8jud")
        val outer = NeteaseCrypto.encryptParams(known, "abcdefghijklmnop")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec("abcdefghijklmnop".toByteArray(), "AES"),
            IvParameterSpec("0102030405060708".toByteArray()),
        )
        assertEquals(first, String(cipher.doFinal(Base64.getDecoder().decode(outer.first)), Charsets.UTF_8))
        assertEquals(first, NeteaseCrypto.aesEncrypt(known, "0CoJUm6Qyw8W8jud"))
        assertEquals(256, outer.second.length)
        assertTrue(outer.second.all { it in "0123456789abcdef" })
    }

    @Test fun cloudOnlyUsesApprovedMediaHosts() {
        assertEquals("https://p1.music.126.net/f", mediaAddress("http://p1.music.126.net/f"))
        assertNull(mediaAddress("https://p1.music.126.net.example.org/f"))
        assertNull(mediaAddress("https://blog.example@p1.music.126.net/f"))
        assertNull(mediaAddress("file:///music.126.net/f"))
        assertNull(mediaAddress("https://p1.music.126.net:400/f"))
        assertNull(mediaAddress("http://localhost/audio"))
    }

    @Test fun cloudPagingHasNoPhantomPages() {
        assertEquals(30, nextOffset(0, 30, 85, 30))
        assertEquals(60, nextOffset(30, 30, null, 30))
        assertNull(nextOffset(30, 0, 85, 30))
        assertNull(nextOffset(60, 25, 85, 30))
        assertNull(nextOffset(30, 15, null, 30))
    }

    @Test fun searchPagingTrustsServerButNeverStallsOnShortPages() {
        assertEquals(30, nextSearchOffset(0, 30, 30, 85, null))
        assertNull(nextSearchOffset(0, 0, 30, 85, true))
        assertNull(nextSearchOffset(30, 20, 30, 50, null)) // reached reported total
        assertNull(nextSearchOffset(30, 30, 30, null, false))
        assertEquals(12, nextSearchOffset(0, 12, 30, null, true))
        assertNull(nextSearchOffset(0, 12, 30, null, null))
        assertEquals(45, nextSearchOffset(30, 15, 30, null, true))
        assertNull(nextSearchOffset(0, 12, 30, 12, null))
    }

    @Test fun cloudTranslationsMatchByTimestamp() {
        val rows = timedLyrics("[00:01.25]A\n[00:02:000]B", "[00:01.250]甲\n[00:03.0]丙")
        assertEquals(2, rows.size)
        assertEquals("甲", rows.first().translation)
        assertEquals("", rows.last().translation)
    }

    @Test fun lyricTimingSettlesWithinAvailableGap() {
        val normal = lyricTiming(null)
        assertEquals(590, normal.totalMs)
        assertEquals(490, normal.moveMs)
        assertEquals(25, normal.stepMs)
        assertEquals(0f, normal.progress(0f, 2), 0f)
        assertEquals(0f, normal.progress(49f, 2), 0f)
        assertEquals(1f, normal.progress(540f, 2), 0f)
        assertTrue(normal.progress(100f, 1) < normal.progress(100f, 0))

        val fast = lyricTiming(100)
        assertTrue(fast.totalMs <= 88)
        assertTrue(fast.moveMs < normal.moveMs)
        assertEquals(fast.totalMs, fast.moveMs + 4 * fast.stepMs)
        assertEquals(fast.startMs(4), fast.startMs(8))
        assertTrue(fast.startMs(0) < fast.startMs(1))

        val slower = lyricTiming(null, motionPercent = 50)
        val faster = lyricTiming(null, motionPercent = 150)
        assertTrue(slower.totalMs > normal.totalMs)
        assertTrue(faster.totalMs < normal.totalMs)
        assertEquals(slower, lyricTiming(null, motionPercent = 10))
        assertEquals(faster, lyricTiming(null, motionPercent = 1000))
    }

    @Test fun lyricFlightStaggersNeighboursAndCarriesInterruptedOffsets() {
        val timing = lyricTiming(null)
        val flight = LyricFlight(2, 240f, timing, mapOf(1 to 18f))
        assertEquals(0f, flight.offset(2), 0.001f)
        assertEquals(18f, flight.offset(1), 0.001f)
        flight.elapsed = 10f
        assertTrue(flight.scrollTarget() > 0f)
        flight.elapsed = (timing.startMs(1) + timing.moveMs).toFloat()
        val arrivedNeighbour = flight.offset(1)
        val activeAtSameTime = flight.offset(0)
        assertTrue(arrivedNeighbour < activeAtSameTime)
        assertEquals(-240f, flight.offset(2), 0.01f)
        flight.scrolled = flight.scrollTarget()
        val target = flight.scrollTarget()
        flight.elapsed = timing.totalMs.toFloat()
        assertEquals(target, flight.scrolled, 0.01f)
        assertEquals(0f, flight.offset(2), 0.001f)
        assertEquals(0f, flight.offset(1), 0.001f)
    }

    @Test fun revealEasingIsClampedAndMonotonic() {
        assertEquals(0f, easeInCubic(-.5f), .0001f)
        assertEquals(1f, easeOutCubic(1.2f), .0001f)
        assertEquals(.875f, easeOutCubic(.5f), .0001f)
        assertEquals(.125f, easeInCubic(.5f), .0001f)
        assertTrue((0..99).all { easeInCubic(it / 100f) < easeInCubic((it + 1) / 100f) })
    }

    @Test fun playlistDirectoryPagesPastBadRowsAndDeduplicates() = runBlocking {
        fun entry(id: String) = NeteasePlaylistData(id, "列表 $id", null, 2, "1", "owner", "", null, 0, false)
        val offsets = mutableListOf<Int>()
        val batches = listOf(
            PlaylistBatch(listOf(entry("1"), entry("2")), consumed = 3, more = true),
            PlaylistBatch(listOf(entry("2"), entry("3")), consumed = 3, more = false),
        )
        val result = readDirectory(3) { offset, _ ->
            offsets += offset
            batches[offsets.size - 1]
        }
        assertEquals(listOf(0, 3), offsets)
        assertEquals(listOf("1", "2", "3"), result.lists.map { it.id })
        assertTrue(result.warning.isNotBlank())
    }

    @Test fun directoryStopsWhenServerRepeatsAPage() = runBlocking {
        val same = NeteasePlaylistData("1", "重复", null, 1, "1", "owner", "", null, 0, false)
        var requests = 0
        val result = readDirectory(2) { _, _ ->
            requests++
            PlaylistBatch(listOf(same), consumed = 1, more = true)
        }
        assertEquals(2, requests)
        assertEquals(listOf("1"), result.lists.map { it.id })
        assertTrue(result.warning.isNotBlank())
    }

    @Test fun missingTrackDetailsAreResolvedInOrderWithoutOverwritingAddTime() = runBlocking {
        fun track(id: String) = NeteaseTrackData(id, "曲 $id", "歌手", "专辑", 1000, null)
        val included = track("11")
        val source = TrackDirectory(linkedMapOf("10" to 1000L, "11" to 2000L, "12" to 0L), listOf(included), total = 3)
        val known = hashMapOf<String, NeteaseTrackData>()
        val requested = mutableListOf<List<String>>()
        val result = resolveTracks(source, expected = 3, known = known) { ids ->
            requested += ids
            ids.map(::track)
        }
        assertEquals(listOf(listOf("10", "12")), requested)
        assertEquals(listOf("10", "11", "12"), result.entries.map { it.id })
        assertEquals(1000L, result.entries[0].addedAtMs)
        assertEquals(2000L, result.entries[1].addedAtMs)
        assertEquals("曲 11", result.entries[1].name)
        assertEquals(3, result.expected)
        assertEquals(0, result.missing)
        assertEquals(setOf("10", "11", "12"), known.keys)
    }

    @Test fun missingUnreturnedTrackIsReportedNotDroppedSilently() = runBlocking {
        val source = TrackDirectory(linkedMapOf("10" to 0L, "11" to 0L), emptyList(), total = 2)
        val result = resolveTracks(source) { ids -> ids.drop(1).map { NeteaseTrackData(it, "x", "y", "z", 1, null) } }
        assertEquals(listOf("11"), result.entries.map { it.id })
        assertEquals(1, result.missing)
    }

    @Test fun inFlightPlaylistSnapshotKeepsOptimisticFavoriteWrites() {
        fun song(id: String, liked: Boolean) = Song(
            id = "melo-cloud://test/$id", title = id, artist = "a", album = "b", duration = 1000,
            cloud = CloudTrack(id, playable = true, heart = liked),
        )
        // Deliberately stale GET: it still includes the track just unliked and lacks the new one.
        val server = listOf(song("1", true), song("2", true))
        val optimistic = listOf(song("3", true), song("1", false), song("2", true))
        val merged = reconcileLikedSnapshot(server, optimistic, mapOf("3" to true, "1" to false))
        assertEquals(listOf("3", "2"), merged.mapNotNull { it.cloud?.songId })
        assertTrue(merged.all { it.cloud?.heart == true })
        assertEquals(server, reconcileLikedSnapshot(server, optimistic, emptyMap()))
    }
}

@file:Suppress("DEPRECATION","RestrictedApi")
package com.melo.music

import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.BackEventCompat
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Regression checks for the RainMusic-style back model:
 * - page routes are driven by the system predictive-back events through Miuix;
 * - player, lyrics, search and filter are in-page steps that wait for release and
 *   then use their ordinary navigation / sheet animation (as RainMusic does).
 *
 * No real account or network is touched. The synthetic BackEvents enter through
 * the same ComponentActivity dispatcher that Android uses for a system gesture.
 */
internal class PredictiveChecks(
    private val runner: Instrumentation,
    private val activity: MainActivity,
    private val capture: Boolean,
) {
    @Volatile private var navState: Nav? = null
    private val n get() = checkNotNull(navState)
    private val dispatcher get() = activity.onBackPressedDispatcher

    private fun main(block: () -> Unit) = runner.runOnMainSync(block)

    private fun waitFor(label: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 9000
        do {
            var reached = false
            main { reached = condition() }
            if (reached) return
            SystemClock.sleep(45)
        } while (SystemClock.uptimeMillis() < end)
        error("UI timeout: $label")
    }

    private fun startBack() = main {
        dispatcher.dispatchOnBackStarted(BackEventCompat(1f, 300f, 0f, BackEventCompat.EDGE_LEFT))
    }

    private fun progress(fraction: Float) = main {
        dispatcher.dispatchOnBackProgressed(
            BackEventCompat(60f + 260f * fraction, 300f, fraction, BackEventCompat.EDGE_LEFT),
        )
    }

    private fun snapshot(name: String) {
        if (!capture) return
        SystemClock.sleep(400)
        val image = checkNotNull(runner.uiAutomation.takeScreenshot())
        try {
            activity.cacheDir.resolve("predictive-$name.png").outputStream().use {
                check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            image.recycle()
        }
    }

    private fun assertHolds(label: String, condition: () -> Boolean) {
        main { check(condition()) { label } }
    }

    fun verify(result: Bundle) {
        val app = activity.application as Melo
        main {
            val vm = ViewModelProvider(activity)[MusicVM::class.java]
            activity.setContent { Root(vm) { navState = it } }
        }
        waitFor("navigation") { navState?.rootTransition != null }

        // 1. Route preview: events go through the real system dispatcher, Miuix drives
        //    its own spring from relativeDepth; no app-owned raw touch code exists now.
        main { n.go("设置") }
        waitFor("settings route") { !n.primary && n.rootTransition!!.relativeDepth > .995f }
        SystemClock.sleep(500)
        startBack()
        progress(.12f)
        progress(.28f)
        waitFor("Miuix follows predictive progress") {
            !n.primary && n.rootTransition!!.relativeDepth in .05f.. .94f
        }
        snapshot("route-hold")
        assertHolds("route changed while finger was held") {
            !n.primary && n.rootTransition!!.relativeDepth in .05f.. .94f
        }
        main { dispatcher.dispatchOnBackCancelled() }
        waitFor("route restored after cancel") { !n.primary && n.rootTransition!!.relativeDepth > .995f }
        result.putString("miuixRoutePredictiveCancel", "PASS")

        SystemClock.sleep(450)
        startBack()
        progress(.20f)
        progress(.52f)
        waitFor("Miuix reaches commit preview") {
            !n.primary && n.rootTransition!!.relativeDepth in .05f.. .8f
        }
        main { dispatcher.onBackPressed() }
        waitFor("route finished after release") { n.primary && n.rootTransition!!.relativeDepth < .01f }
        result.putString("miuixRoutePredictiveCommit", "PASS")

        // 2. Reduced motion falls back to a plain handler. Predictive route preview is
        //    otherwise always on; stale stored "edgeBack" preferences are ignored.
        val oldReduced = app.prefsState.value.on("reduce", false)
        try {
            main { app.setting("reduce", true) }
            waitFor("reduced motion enabled") {
                app.prefsState.value.on("reduce", false) && n.motion.reduceMotion
            }
            main { n.go("设置") }
            waitFor("plain route") { !n.primary && n.rootTransition!!.relativeDepth > .995f }
            startBack()
            progress(.6f)
            SystemClock.sleep(180)
            assertHolds("reduced motion still moved the page during preview") {
                !n.primary && n.rootTransition!!.relativeDepth > .995f
            }
            main { dispatcher.onBackPressed() }
            waitFor("ordinary back works") { n.primary && n.rootTransition!!.relativeDepth < .01f }
            result.putString("reducedMotionUsesOrdinaryBack", "PASS")
        } finally {
            main { app.setting("reduce", oldReduced) }
            waitFor("reduced motion setting restored") {
                app.prefsState.value.on("reduce", false) == oldReduced &&
                    n.motion.reduceMotion == oldReduced
            }
        }

        // 3. In-page steps. Use the numbered-clock fixture only in this isolated test,
        //    restoring the previous (normally idle) account afterwards.
        val previous = app.account.state.value
        val fake = NeteaseClient(NeteaseTransport { path, _, _, _ ->
            val data = JSONObject().put("code", 200)
            when {
                path.endsWith("/playlist/detail") -> data.put("playlist", JSONObject().put("id", 921)
                    .put("name", "测试歌单").put("trackIds", JSONArray((1234..1273).toList())).put("trackCount", 40)
                    .put("tracks", JSONArray((1234..1273).map { id ->
                        JSONObject().put("id", id).put("name", "UI 曲目 " + (id - 1233)).put("dt", 1_200_000)
                    })))
                path.endsWith("/song/detail") -> data.put("songs", JSONArray().put(
                    JSONObject().put("id", 1234).put("name", "UI 测试曲目").put("dt", 1_200_000)))
                path.endsWith("/song/lyric") -> data.put("lrc", JSONObject().put("lyric", "[00:00.00]预测式返回\n[00:10.00]松手后执行页面内返回"))
                else -> data.put("ids", JSONArray())
            }
            NeteaseRaw(200, data.toString())
        })
        val cloud = CloudLibrary(fake, NeteaseAuth("fixture-only"), 23456)
        try {
            val song = runBlocking {
                withContext(Dispatchers.Main) { cloud.restoreTracks(listOf("1234")).single() }
            }
            main { app.account.state.value = AccountState(LoginStage.SIGNED_IN, cloud = cloud) }
            // Let the signed-in composition settle once with an empty deck, as a
            // real launch does, before opening the player for the fixture song.
            SystemClock.sleep(450)

            // Player: stays full while the finger is down. On release the existing close
            // spring runs; it is not scrubbed by the back gesture.
            main {
                n.vm.deck.value = Deck(listOf(song.id), playing = true)
                n.expand(true)
            }
            waitFor("player open") { n.full && n.motion.progress > .998f }
            SystemClock.sleep(500)
            snapshot("player-before")
            startBack()
            progress(.18f)
            progress(.44f)
            progress(.62f)
            SystemClock.sleep(260)
            assertHolds("player preview changed during hold") {
                n.full && n.motion.progress > .995f
            }
            snapshot("player-hold")
            main { dispatcher.dispatchOnBackCancelled() }
            SystemClock.sleep(280)
            assertHolds("player changed after cancel") { n.full && n.motion.progress > .995f }
            result.putString("rainPlayerWaitsForRelease", "PASS")

            SystemClock.sleep(350)
            startBack()
            progress(.55f)
            SystemClock.sleep(200)
            main { dispatcher.onBackPressed() }
            waitFor("player dismissed after release") { !n.motion.isMounted }
            result.putString("rainPlayerReleaseCollapses", "PASS")

            // Lyrics: same contract. Back on lyrics first returns to cover; next Back
            // collapses the player. Neither is scrubbed during prediction.
            SystemClock.sleep(400)
            main { n.expand(true) }
            waitFor("player reopened") { n.full && n.motion.progress > .998f }
            main { n.lyric = true }
            waitFor("lyrics open") { n.full && n.lyric && n.lyricReveal > .998f }
            SystemClock.sleep(450)
            startBack()
            progress(.48f)
            SystemClock.sleep(240)
            assertHolds("lyrics preview changed during hold") {
                n.full && n.lyric && n.lyricReveal > .995f
            }
            snapshot("lyrics-hold")
            main { dispatcher.onBackPressed() }
            waitFor("lyrics back reaches cover") { n.full && !n.lyric && n.lyricReveal < .01f }
            SystemClock.sleep(350)
            main { dispatcher.onBackPressed() }
            waitFor("second back closes player") { !n.motion.isMounted }
            result.putString("rainLyricsBackAfterRelease", "PASS")

            // Search: Miuix route is suspended; search waits for release and uses
            // the ordinary search-close animation (NavigationBackHandler in RainMusic).
            SystemClock.sleep(450)
            main { n.searching = true }
            waitFor("search open") { n.searching && n.searchReveal > .995f }
            SystemClock.sleep(300)
            startBack()
            progress(.52f)
            SystemClock.sleep(240)
            assertHolds("search preview changed during hold") { n.searching && n.searchReveal > .995f }
            snapshot("search-hold")
            main { dispatcher.dispatchOnBackCancelled() }
            SystemClock.sleep(250)
            assertHolds("search changed after cancel") { n.searching && n.searchReveal > .995f }
            main { dispatcher.onBackPressed() }
            waitFor("search closes after release") { !n.searching && n.searchReveal < .01f }
            result.putString("rainSearchBackAfterRelease", "PASS")

            // Playlist detail under player; also check route preview with a non-root page.
            main { n.online(CloudKind.DETAIL, "921", "测试歌单") }
            waitFor("detail loaded") { n.current.cloud?.id == "921" }
            waitFor("detail settled") { n.rootTransition!!.relativeDepth > .995f }
            SystemClock.sleep(450)
            main { n.current.filtering = true; n.current.filter = "UI" }
            SystemClock.sleep(200)
            main { dispatcher.onBackPressed() }
            waitFor("filter closes after release") { !n.current.filtering && n.current.filter.isEmpty() }
            result.putString("rainFilterBackAfterRelease", "PASS")

            SystemClock.sleep(350)
            startBack()
            progress(.55f)
            waitFor("detail route follows predictive progress") {
                n.current.cloud?.id == "921" && n.rootTransition!!.relativeDepth in .05f.. .8f
            }
            snapshot("detail-hold")
            main { dispatcher.onBackPressed() }
            waitFor("detail popped after release") { n.primary && n.rootTransition!!.relativeDepth < .01f }
            result.putString("miuixNestedRoutePredictive", "PASS")
        } finally {
            main {
                n.searching = false
                n.lyric = false
                n.motion.close()
                n.vm.deck.value = Deck()
                app.account.state.value = previous
            }
            cloud.close()
        }
    }
}

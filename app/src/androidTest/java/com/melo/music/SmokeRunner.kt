package com.melo.music

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Instrumentation smoke test using an Android Keystore vault and isolated NetEase-shaped offline responses.
 * It never calls the real login service and never changes the app's normal saved account.
 */
class SmokeRunner : Instrumentation() {
    private var capture=false
    override fun onCreate(arguments: Bundle?) {
        capture=arguments?.getString("capture")=="true"
        super.onCreate(arguments)
        start()
    }

    private suspend fun checkAccount(app: Melo) = withTimeout(90_000) {
        val vault = DeviceVault(app, "instrumentation.melo.netease.v1")
        vault.clear()
        val fixture = CloudChecks()
        val client = NeteaseClient(fixture.transport)
        val account = withContext(Dispatchers.Main) { NeteaseAccount(app, vault, client, pollDelay = 120) }
        suspend fun waitFor(stage: LoginStage): AccountState = account.state.first {
            check(it.stage != LoginStage.FAILED && it.stage != LoginStage.OFFLINE) {
                "Unexpected ${it.stage}: ${it.notice}; last request: ${fixture.calls.lastOrNull()}"
            }
            it.stage == stage
        }
        try {
            waitFor(LoginStage.IDLE)
            withContext(Dispatchers.Main) { account.scan() }
            val start = waitFor(LoginStage.SCAN)
            check(start.qr?.startsWith("https://music.163.com/login?codekey=") == true)
            check(encodeLoginQr(start.qr!!).width >= 640)
            waitFor(LoginStage.EXPIRED)
            withContext(Dispatchers.Main) { account.scan() }
            waitFor(LoginStage.CONFIRM)
            val signed = waitFor(LoginStage.SIGNED_IN)
            check(signed.profile?.id == "123" && signed.profile?.nickname == "instrumentation")
            check(signed.profile?.membership == "黑胶 VIP")
            val old = requireNotNull(signed.cloud)
            // Signing in publishes a live library but does not scan anything until a page is opened.
            check(old.size == 0)
            fixture.verify(old)
            check(vault.read().optString("musicU") == "user-test")
            check(vault.read().optString("csrf") == "token-test")
            // A fresh read of the vault entry must require the Keystore key: the on-disk bytes contain no cookie text.
            val vaultFile = java.io.File(app.noBackupFilesDir, "instrumentation.melo.netease.v1.bin")
            check(vaultFile.isFile && vaultFile.length() in 28..65_536)
            val encrypted = vaultFile.readBytes()
            check(!String(encrypted, Charsets.ISO_8859_1).contains("user-test"))
            old.close()

            fixture.resetForSession()
            val restored = withContext(Dispatchers.Main) { NeteaseAccount(app, vault, client, pollDelay = 120) }
            val again = restored.state.first { it.stage != LoginStage.LOADING }
            check(again.stage == LoginStage.SIGNED_IN && again.profile?.id == "123") { "Restore failed: $again" }
            val restoredCloud = requireNotNull(again.cloud)
            check(restoredCloud !== old)
            check(restoredCloud.size == 0 && !restoredCloud.page(CloudRoute(CloudKind.LIKED)).value.loaded)
            fixture.checkNoLibraryScan("恢复登录后")
            val restoredBaseline = fixture.libraryRequestCount()
            fixture.verify(restoredCloud)
            check(fixture.libraryRequestCount() > restoredBaseline) { "Opening pages did not reach NetEase after restore" }
            check(restored.state.value.cloud === restoredCloud) { "Verification replaced the active library" }

            // A transient failure while revalidating must not become a logout. The UI can show
            // OFFLINE, but the signed-in profile and the active library stay in place with their
            // already-loaded pages. A later verification reuses the same library without scanning.
            val requestsBeforeOffline = fixture.libraryRequestCount()
            val callsBeforeOffline = fixture.calls.size
            fixture.unreachable = true
            withContext(Dispatchers.Main) { restored.verify() }
            val offline = withTimeout(10_000) { restored.state.first { it.stage == LoginStage.OFFLINE } }
            check(offline.cloud === restoredCloud && offline.profile?.id == "123") {
                "Transient verification failure dropped the active account/library: $offline"
            }
            check(fixture.libraryRequestCount() == requestsBeforeOffline) { "Failed verification made library requests" }
            check(fixture.calls.size > callsBeforeOffline) { "Verification did not contact NetEase" }
            fixture.unreachable = false
            val callsBeforeRecovery = fixture.calls.size
            withContext(Dispatchers.Main) { restored.verify() }
            val reverified = withTimeout(10_000) {
                restored.state.first {
                    it.stage == LoginStage.SIGNED_IN && it.cloud === restoredCloud && fixture.calls.size > callsBeforeRecovery
                }
            }
            check(reverified.profile?.id == "123")
            check(fixture.libraryRequestCount() == requestsBeforeOffline) { "Re-verification triggered an automatic scan" }
            check(restoredCloud.isOpen && restoredCloud.page(CloudRoute(CloudKind.RECENT)).value.tracks.size == 2)
            check(restoredCloud.page(CloudRoute(CloudKind.DETAIL, "901")).value.tracks.size == 32)
            withContext(Dispatchers.Main) { restored.signOut() }
            restored.state.first { it.stage == LoginStage.IDLE }
            check(vault.read().length() == 0)
            check(restoredCloud.size == 0 && restoredCloud.page(CloudRoute(CloudKind.LIKED)).value.tracks.isEmpty())

            fixture.revoked = true
            withContext(Dispatchers.Main) { restored.scan() }
            val failed = restored.state.first { it.stage == LoginStage.FAILED }
            check(failed.notice.contains("失效")) { "Unexpected scan error: ${failed.notice}" }
            fixture.revoked = false
        } finally {
            fixture.revoked = false
            vault.clear()
        }
    }

    override fun onStart() {
        val result = Bundle()
        try {
            val ctx = targetContext
            val app = ctx.applicationContext as Melo
            runBlocking { checkPresentation(app,result);checkAccount(app) }
            result.putString("neteaseQrVaultOnDemandCloudSearchOffline", "PASS")
            val activity = startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            check(!activity.isFinishing)
            result.putString("launch", "PASS")
            try {
                PredictiveChecks(this,activity as MainActivity,capture).verify(result)
            } finally { runOnMainSync { activity.finish() } }
            finish(Activity.RESULT_OK, result)
        } catch (t: Throwable) {
            result.putString("failure", t.stackTraceToString())
            finish(Activity.RESULT_CANCELED, result)
        }
    }
}

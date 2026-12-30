package com.melo.music

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class LoginStage { LOADING, IDLE, REQUESTING, SCAN, CONFIRM, EXPIRED, SIGNED_IN, FAILED, OFFLINE }
data class AccountState(
    val stage: LoginStage = LoginStage.LOADING,
    val profile: Profile? = null,
    val qr: String? = null,
    val notice: String = "",
    val until: Long = 0,
    val cloud: CloudLibrary? = null,
)
class CloudFailure(val status: Int, val detail: String) : Exception(detail)

/** Encrypted-at-rest on-device credential store. The AES key never leaves Android Keystore. */
internal class DeviceVault(context: Context, prefix: String = "melo.netease.v1") {
    private val file = AtomicFile(File(context.noBackupFilesDir, "$prefix.bin"))
    private val alias = "$prefix.aes"
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun localKey() = (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        generateKey()
    }
    @Synchronized
    fun read(): JSONObject {
        if (!file.baseFile.exists()) return JSONObject()
        val blob = file.readFully()
        require(blob.size >= 28 && blob.size <= 65_536)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, localKey(), GCMParameterSpec(128, blob, 0, 12))
        return JSONObject(String(cipher.doFinal(blob, 12, blob.size - 12), Charsets.UTF_8))
    }
    @Synchronized
    fun write(data: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, localKey())
        check(cipher.iv.size == 12)
        val record = cipher.iv + cipher.doFinal(data.toString().toByteArray(Charsets.UTF_8))
        val out = file.startWrite()
        try {
            out.write(record)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
    @Synchronized
    fun clear() {
        file.delete()
    }
}

/** QR confirmation is the only source of new sign-ins. */
class NeteaseAccount internal constructor(
    private val app: Melo,
    private val vault: DeviceVault = DeviceVault(app),
    private val client: NeteaseClient = NeteaseClient(),
    private val pollDelay: Long = 2600L,
) {
    val state = MutableStateFlow(AccountState())
    private val mutex = Mutex()
    private var operation: Job? = null
    private var serial = 0
    @Volatile
    private var auth: NeteaseAuth? = null

    init {
        runOperation { restore() }
    }

    private fun runOperation(task: suspend () -> Unit) {
        val id = ++serial
        operation?.cancel()
        operation = app.scope.launch {
            mutex.withLock {
                currentCoroutineContext().ensureActive()
                try {
                    task()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (id != serial) return@withLock
                    val expired = e is NeteaseException && (e.kind == NeteaseErrorKind.NOT_LOGGED_IN || e.kind == NeteaseErrorKind.FORBIDDEN) && auth != null
                    if (expired) {
                        auth = null
                        runCatching { withContext(Dispatchers.IO) { vault.clear() }; app.repository.clearQueue() }
                        setState(AccountState(LoginStage.IDLE, notice = e.invalidMessage()))
                    } else if (auth != null) {
                        // A failed refresh is not a logout. Keep the signed-in profile and its
                        // catalogue usable during the temporary outage, and keep the audio queue alive.
                        setState(state.value.copy(stage = LoginStage.OFFLINE, notice = accountMessage(e)))
                    } else {
                        setState(AccountState(LoginStage.FAILED, notice = accountMessage(e)))
                    }
                }
            }
        }
    }

    private fun Throwable.invalidMessage(): String = when (this) {
        is NeteaseException -> message ?: "登录状态已失效，请重新登录"
        else -> accountMessage(this)
    }
    private fun accountMessage(e: Throwable): String = when (e) {
        is NeteaseException -> e.message ?: "网易云音乐请求失败，请重试"
        is IOException -> "网络连接失败，请检查网络后重试"
        is GeneralSecurityException -> "本机登录凭据无法解密，请重新登录"
        else -> "网易云音乐暂时无法完成请求，请重试"
    }

    private fun setState(next: AccountState) {
        val old = state.value.cloud
        if (old != null && old !== next.cloud) {
            old.close()
            app.covers.clear()
        }
        state.value = next
    }

    private suspend fun loadProfile(value: NeteaseAuth): Profile {
        val user = client.account(value)
            ?: throw NeteaseException(NeteaseErrorKind.NOT_LOGGED_IN, "登录凭据无效或已过期，请重新扫码")
        val detail = try { client.userDetail(user.uid, value) }
        catch (e: NeteaseException) {
            if (e.kind != NeteaseErrorKind.API_CHANGED || e.requiresStop()) throw e
            null
        }
        if (detail != null && detail.uid != user.uid) throw NeteaseException(NeteaseErrorKind.NOT_LOGGED_IN, "账号信息不一致，请重新扫码")
        return (detail?.copy(
            membership = detail.membership ?: user.membership,
            avatar = detail.avatar ?: user.avatar,
            level = detail.level ?: user.level,
            following = detail.following ?: user.following,
            followers = detail.followers ?: user.followers,
            listens = detail.listens ?: user.listens,
        ) ?: user).toProfile()
    }

    private suspend fun persist(value: NeteaseAuth) {
        withContext(Dispatchers.IO) {
            vault.write(JSONObject().put("musicU", value.musicU).put("csrf", value.csrf))
        }
    }

    private fun publish(profile: Profile) {
        val current = auth ?: throw IllegalStateException("Missing session")
        val uid = profile.id.toLongOrNull()
            ?: throw NeteaseException(NeteaseErrorKind.API_CHANGED, "无法识别账号信息，请稍后重试")
        val existing = state.value.cloud
        val library = existing?.takeIf { it.isOpen && it.uid == uid } ?: CloudLibrary(client, current, uid, onExpired = { expired ->
            if (state.value.cloud === expired) runOperation {
                if (state.value.cloud !== expired) return@runOperation
                setState(AccountState(LoginStage.LOADING))
                auth = null
                withContext(Dispatchers.IO) { vault.clear() }; app.repository.clearQueue()
                setState(AccountState(LoginStage.IDLE, notice = "登录已失效，请重新扫码"))
            }
        }, onMessage = app.repository::message)
        setState(AccountState(LoginStage.SIGNED_IN, profile = profile, cloud = library))
    }

    private suspend fun restore() {
        val info = withContext(Dispatchers.IO) { vault.read() }
        val savedMusic = info.optString("musicU", "")
        if (savedMusic.isBlank()) {
            state.value = AccountState(LoginStage.IDLE)
            return
        }
        val restored = NeteaseAuth(savedMusic, info.optString("csrf", ""))
        auth = restored
        val profile = withContext(Dispatchers.IO) { loadProfile(restored) }
        publish(profile)
    }

    fun verify() = runOperation {
        val current = auth ?: run {
            state.value = AccountState(LoginStage.IDLE)
            return@runOperation
        }
        val previous = state.value.profile
        // Revalidate in place. Dropping cloud here used to close the active library and stop
        // playback merely because the user tapped "重新验证账号".
        setState(AccountState(LoginStage.LOADING, profile = previous, cloud = state.value.cloud))
        val profile = withContext(Dispatchers.IO) { loadProfile(current) }
        publish(profile)
    }

    fun scan() {
        if (auth != null) return
        if (state.value.stage in setOf(LoginStage.REQUESTING, LoginStage.SCAN, LoginStage.CONFIRM)) return
        runOperation {
            setState(AccountState(LoginStage.REQUESTING))
            val key = withContext(Dispatchers.IO) { client.qrKey() }
            val limit = SystemClock.elapsedRealtime() + 300_000L
            setState(AccountState(LoginStage.SCAN, qr = "https://music.163.com/login?codekey=$key", until = limit))
            while (SystemClock.elapsedRealtime() < limit) {
                delay(pollDelay)
                currentCoroutineContext().ensureActive()
                if (SystemClock.elapsedRealtime() >= limit) break
                val result = withContext(Dispatchers.IO) { client.pollQr(key) }
                when (result.state) {
                    QrState.WAITING -> Unit
                    QrState.CONFIRM -> state.value = state.value.copy(stage = LoginStage.CONFIRM, notice = result.notice)
                    QrState.EXPIRED -> {
                        state.value = AccountState(LoginStage.EXPIRED, notice = "二维码已过期，请重新获取")
                        return@runOperation
                    }
                    QrState.RISK, QrState.ERROR -> throw NeteaseException(NeteaseErrorKind.API_CHANGED, result.notice.ifBlank { "扫码登录未完成，请重新扫码" })
                    QrState.AUTHORIZED -> {
                        val authorized = result.auth ?: throw NeteaseException(NeteaseErrorKind.API_CHANGED, "登录成功但未取得有效凭据，请重新扫码")
                        state.value = AccountState(LoginStage.LOADING)
                        val profile = withContext(Dispatchers.IO) { loadProfile(authorized) }
                        currentCoroutineContext().ensureActive()
                        persist(authorized)
                        auth = authorized
                        publish(profile)
                        return@runOperation
                    }
                }
            }
            state.value = AccountState(LoginStage.EXPIRED, notice = "二维码已过期，请重新获取")
        }
    }

    fun cancelScan() {
        if (state.value.stage !in setOf(LoginStage.REQUESTING, LoginStage.SCAN, LoginStage.CONFIRM)) return
        serial++
        operation?.cancel()
        operation = null
        state.value = AccountState(LoginStage.IDLE)
    }

    fun signOut() = runOperation {
        setState(AccountState(LoginStage.LOADING))
        auth = null
        withContext(Dispatchers.IO) { vault.clear() }; app.repository.clearQueue()
        setState(AccountState(LoginStage.IDLE))
    }
}

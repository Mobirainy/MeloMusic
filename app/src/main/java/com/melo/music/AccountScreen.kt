@file:Suppress("DEPRECATION")
package com.melo.music

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

internal fun encodeLoginQr(value: String): android.graphics.Bitmap {
    val bits = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 640, 640, mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 4))
    val pixels = IntArray(bits.width * bits.height) { if (bits[it % bits.width, it / bits.width]) 0xff000000.toInt() else -1 }
    return android.graphics.Bitmap.createBitmap(pixels, bits.width, bits.height, android.graphics.Bitmap.Config.ARGB_8888)
}

@Composable
private fun LoginCode(value: String, expires: Long, confirmed: Boolean, onRefresh: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, value) {
        this.value = null
        this.value = withContext(Dispatchers.Default) { runCatching { encodeLoginQr(value).asImageBitmap() }.getOrNull() }
    }
    var remaining by remember(expires) {
        mutableIntStateOf(((expires - SystemClock.elapsedRealtime()).coerceAtLeast(0L) / 1000).toInt())
    }
    LaunchedEffect(expires) {
        while (isActive) {
            remaining = ((expires - SystemClock.elapsedRealtime()).coerceAtLeast(0L) / 1000).toInt()
            if (remaining <= 0) break
            delay(1000)
        }
    }
    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Label(if (confirmed) "请在手机上确认登录" else "使用网易云音乐扫码", 18, lines = 2)
        Gap(6)
        Label(if (confirmed) "已扫码，等待你在手机上确认授权" else "打开网易云音乐 App，使用扫一扫扫描二维码",
            13, colors.muted, FontWeight.Medium, lines = 3, align = TextAlign.Center)
        Gap(15)
        Box(Modifier.widthIn(max = 224.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(Color.White),
            contentAlignment = Alignment.Center) {
            when {
                remaining <= 0 -> Label("二维码已过期", 16, Color.Black)
                image == null -> Label("正在生成二维码", 15, Color.Black)
                else -> Image(image!!, "网易云音乐登录二维码", Modifier.fillMaxSize(), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
            }
            if (confirmed) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = .9f)), contentAlignment = Alignment.Center) {
                Label("已扫码", 20, Color.Black)
            }
        }
        Gap(8)
        Label(if (remaining > 0) clock(remaining * 1000L) + " 后失效" else "请刷新后重新扫码", 12, colors.muted)
        Pill(if (remaining > 0) "刷新二维码" else "重新获取") { onRefresh() }
    }
}

@Composable
fun AccountScreen() {
    val n = nav
    val account = n.app.account
    val status by account.state.collectAsStateWithLifecycle()
    val lifecycle by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = lifecycle.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && n.current.name == "账号登录" && !n.full
    var firstRequest by remember { mutableStateOf(false) }
    var awaitingConfirmation by remember { mutableStateOf(false) }

    LaunchedEffect(active, status.stage) {
        if (!active) return@LaunchedEffect
        when (status.stage) {
            LoginStage.IDLE -> {
                awaitingConfirmation = false
                if (!firstRequest && status.notice.isEmpty()) {
                    firstRequest = true
                    account.scan()
                } else if (status.notice.isNotEmpty()) firstRequest = true
            }
            LoginStage.SCAN, LoginStage.CONFIRM -> awaitingConfirmation = true
            LoginStage.EXPIRED, LoginStage.FAILED -> awaitingConfirmation = false
            LoginStage.SIGNED_IN -> if (awaitingConfirmation) {
                awaitingConfirmation = false

                n.repo.message("已登录，正在打开网易云音乐")
                n.back()
                n.online(CloudKind.LIBRARY)
            }
            else -> Unit
        }
    }
    DisposableEffect(account) { onDispose { account.cancelScan() } }

    Gap(10)
    Card {
        when (status.stage) {
            LoginStage.LOADING -> Empty("正在验证账号信息", "正在连接网易云音乐并核对登录状态…")
            LoginStage.IDLE -> Empty("登录网易云音乐",
                status.notice.ifEmpty { "使用网易云音乐 App 扫码并在手机上确认。登录只验证并读取账号资料；音乐内容在打开页面时实时读取。" },
                "获取登录二维码") { firstRequest = true; awaitingConfirmation = false; account.scan() }
            LoginStage.REQUESTING -> Empty("获取登录二维码", "正在连接网易云音乐…", "取消") { account.cancelScan() }
            LoginStage.SCAN, LoginStage.CONFIRM -> status.qr?.let {
                LoginCode(it, status.until, status.stage == LoginStage.CONFIRM) {
                    awaitingConfirmation = false
                    account.cancelScan()
                    account.scan()
                }
            } ?: Empty("登录二维码不可用", status.notice.ifBlank { "请重新获取登录二维码" }, "重新获取") { account.scan() }
            LoginStage.EXPIRED -> Empty("二维码已过期", "每个二维码有效期为 5 分钟，请重新获取后再扫码。", "重新获取") {
                awaitingConfirmation = false
                account.scan()
            }
            LoginStage.FAILED -> Empty("登录未完成", status.notice.ifBlank { "请检查网络后重试。" }, "重新获取二维码") {
                awaitingConfirmation = false
                account.scan()
            }
            LoginStage.OFFLINE -> Empty("暂时无法验证账号", status.notice.ifBlank { "网络恢复后可以重新验证，不必重新登录。" }, "重新验证") { account.verify() }
            LoginStage.SIGNED_IN -> status.profile?.let { user ->
                Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    AccountAvatar(user.avatar)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Label(user.nickname, 20, lines = 2)
                        Gap(4)
                        Label("网易云 ID  " + user.id, 13, colors.muted, FontWeight.Medium, lines = 2)
                        val membership = listOfNotNull(
                            user.membership?.takeIf { it.isNotBlank() },
                            user.level?.let { "Lv.$it" },
                        ).joinToString("  ·  ")
                        if (membership.isNotEmpty()) Label(membership, 13, colors.soft, lines = 2)
                    }
                }
                Rule()
                Entry("打开网易云音乐库", subtitle = "红心、歌单、推荐、最近播放与歌词") { n.online(CloudKind.LIBRARY) }
                Rule()
                Entry("重新验证账号") { account.verify() }
            } ?: Empty("正在核对账号资料")
        }
    }
    if (status.stage == LoginStage.SCAN || status.stage == LoginStage.CONFIRM) {
        Label("确认登录后只验证并读取账号资料，不会自动同步或全量扫描歌单。打开页面时，直接向网易云音乐请求该页的最新内容。", 12, colors.muted,
            mod = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), lines = 4)
    }
    Section("账号与数据")
    Card {
        if (status.stage == LoginStage.SIGNED_IN || status.stage == LoginStage.OFFLINE) {
            Entry("退出登录") {
                n.prompt = Prompt("退出网易云音乐？", "此设备将清除登录凭据、音乐库缓存和播放队列。网易云账号中的数据会保留。", confirm = "退出") { account.signOut() }
            }
            Rule()
        }
        Entry("网易云音乐官网") { n.external(Intent(Intent.ACTION_VIEW, Uri.parse("https://music.163.com/"))) }
    }
    Label("Melo 仅按需读取当前账号的资料、歌单、推荐、收听记录、封面、歌词和播放地址。音乐内容不在登录时预先同步，只在你打开页面或主动刷新时实时获取。登录凭据经 Android Keystore 加密后保存在本机，退出或凭据失效时删除。",
        12, colors.muted, FontWeight.Medium, Modifier.padding(15.dp), lines = 8)
}

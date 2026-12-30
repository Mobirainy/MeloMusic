package com.melo.music

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class NeteaseAuth(val musicU: String, val csrf: String = "")

internal enum class NeteaseErrorKind { NETWORK, NOT_LOGGED_IN, FORBIDDEN, API_CHANGED }

internal class NeteaseException(
    val kind: NeteaseErrorKind,
    message: String,
    val apiCode: Int? = null,
) : Exception(message)

internal fun NeteaseException.requiresStop(): Boolean =
    kind == NeteaseErrorKind.NETWORK || kind == NeteaseErrorKind.NOT_LOGGED_IN ||
        kind == NeteaseErrorKind.FORBIDDEN || apiCode == 429 || apiCode == -460 || apiCode == 8821

internal object NeteaseCookie {
    private val cookie = Regex("""(?:^|[;,\s])(MUSIC_U|__csrf)=([^;,\r\n]+)""")

    private fun parse(text: String): NeteaseAuth? {
        if (text.length > 24_000) return null
        val values = HashMap<String, String>()
        cookie.findAll(text).forEach { match ->
            val name = match.groupValues[1]
            val value = match.groupValues[2].trim().trim('"')
            if (value.isNotEmpty() && value.length <= 8192 && value.all { it.code in 0x21..0x7e && it != ',' && it != ';' }) {
                values[name] = value
            }
        }
        val musicU = values["MUSIC_U"] ?: return null
        val csrf = values["__csrf"].orEmpty()
        if (csrf.length > 8192 || csrf.any { it.code !in 0x21..0x7e || it == ',' || it == ';' }) return null
        return NeteaseAuth(musicU, csrf)
    }

    /** Accepts the Cookie header copied from DevTools, or raw `MUSIC_U=…; __csrf=…` pairs. */


    fun fromSetCookies(headers: List<String>): NeteaseAuth? = parse(headers.joinToString("\n"))

    fun header(auth: NeteaseAuth): String = buildString {
        append("os=pc; appver=2.10.13; MUSIC_U=").append(auth.musicU)
        if (auth.csrf.isNotBlank()) append("; __csrf=").append(auth.csrf)
    }
}

internal data class NeteaseRaw(val status: Int, val text: String, val setCookies: List<String> = emptyList())

internal fun interface NeteaseTransport {
    fun post(path: String, encoded: String, cookie: String?, timeoutMs: Int): NeteaseRaw
}

internal object NeteaseHttpTransport : NeteaseTransport {
    override fun post(path: String, encoded: String, cookie: String?, timeoutMs: Int): NeteaseRaw {
        val connection = URL("https://music.163.com" + path).openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = timeoutMs.coerceAtMost(10_000)
            connection.readTimeout = timeoutMs
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            connection.setRequestProperty("Accept", "application/json, text/plain, */*")
            connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            connection.setRequestProperty("Origin", "https://music.163.com")
            connection.setRequestProperty("Referer", "https://music.163.com/")
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
            connection.setRequestProperty("Cookie", cookie ?: "os=pc; appver=2.10.13")
            val bytes = encoded.toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream.readLimited()
            val cookies = ArrayList<String>()
            connection.headerFields.forEach { (name, values) ->
                if (name != null && name.equals("Set-Cookie", ignoreCase = true)) {
                    values?.forEach { if (it.length <= 16_384) cookies += it }
                }
            }
            return NeteaseRaw(status, text, cookies)
        } catch (e: NeteaseException) {
            throw e
        } catch (e: IOException) {
            throw NeteaseException(NeteaseErrorKind.NETWORK, "网络连接失败，请检查网络后重试")
        } catch (e: RuntimeException) {
            throw NeteaseException(NeteaseErrorKind.NETWORK, "网络连接失败，请检查网络后重试")
        } finally {
            connection.disconnect()
        }
    }

    private fun InputStream?.readLimited(): String {
        if (this == null) return ""
        use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > 8 * 1024 * 1024) throw NeteaseException(NeteaseErrorKind.API_CHANGED, "网易云音乐返回的内容过大")
                out.write(buffer, 0, count)
            }
            return out.toString("UTF-8")
        }
    }
}

internal data class NeteaseUser(
    val uid: Long,
    val nickname: String,
    val avatar: String? = null,
    val membership: String? = null,
    val level: Int? = null,
    val following: Int? = null,
    val followers: Int? = null,
    val listens: Long? = null,
) {
    fun toProfile() = Profile(uid.toString(), nickname, avatar, membership, level, following, followers, listens)
}

internal data class NeteasePlaylistData(
    val id: String,
    val name: String,
    val cover: String?,
    val count: Int?,
    val creatorId: String,
    val creator: String,
    val description: String,
    val plays: Long?,
    val specialType: Int,
    val isRadar: Boolean,
)

internal data class NeteaseTrackData(
    val id: String,
    val name: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val cover: String?,
    val addedAtMs: Long = 0L,
)

internal data class NeteaseArtistData(
    val id: String,
    val name: String,
    val avatar: String?,
    val alias: String = "",
    val description: String = "",
    val songs: Int? = null,
    val albums: Int? = null,
)

internal data class NeteaseAlbumData(
    val id: String,
    val name: String,
    val artist: String,
    val cover: String?,
    val count: Int? = null,
    val description: String = "",
    val publishedAt: Long = 0L,
)

internal data class NeteaseAlbumPage(
    val albums: List<NeteaseAlbumData>,
    val total: Int?,
    val nextOffset: Int?,
)

internal data class NeteaseSearchResult(
    val songs: List<NeteaseTrackData> = emptyList(),
    val artists: List<NeteaseArtistData> = emptyList(),
    val albums: List<NeteaseAlbumData> = emptyList(),
    val playlists: List<NeteasePlaylistData> = emptyList(),
    val total: Int? = null,
    val nextOffset: Int? = null,
)

internal data class NeteaseArtistDetail(
    val artist: NeteaseArtistData,
    val songs: List<NeteaseTrackData>,
    val albums: List<NeteaseAlbumData> = emptyList(),
)

internal data class NeteaseAlbumDetail(val album: NeteaseAlbumData, val songs: List<NeteaseTrackData>)

/** Offset advances by raw platform rows, so malformed or duplicate rows cannot stall paging. */
internal fun nextSearchOffset(offset: Int, rows: Int, limit: Int, total: Int?, serverMore: Boolean?): Int? {
    if (rows <= 0) return null
    val end = Math.addExact(offset.coerceAtLeast(0), rows)
    if (total != null && end >= total) return null
    if (serverMore == false) return null
    if (serverMore == true || total != null || rows >= limit) return end
    return null
}

internal data class NeteaseStreamData(val url: String?, val isTrial: Boolean, val fee: Int)
internal data class NeteaseLyricsData(val original: String, val translation: String, val pureMusic: Boolean)
internal enum class QrState { WAITING, CONFIRM, AUTHORIZED, EXPIRED, RISK, ERROR }
internal data class QrPoll(val state: QrState, val auth: NeteaseAuth? = null, val notice: String = "")

private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key, "").trim()
private fun JSONObject.identifier(key: String = "id"): String? =
    opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()?.trim()?.takeIf { it.matches(Regex("\\d{1,20}")) && it.toLongOrNull()?.let { n -> n > 0 } == true }
private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
private fun secureImage(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() }?.let { mediaAddress(it) }

private object NeteaseParsing {
    fun user(root: JSONObject, base: NeteaseUser? = null): NeteaseUser? {
        val profile = root.optJSONObject("profile") ?: return null
        val uid = profile.optLong("userId", 0L).takeIf { it > 0 } ?: base?.uid ?: return null
        val account = root.optJSONObject("account")
        val levelObj = root.optJSONObject("level")
        val vipType = when {
            account?.has("vipType") == true -> account.optInt("vipType", 0)
            profile.has("vipType") -> profile.optInt("vipType", 0)
            else -> 0
        }
        return NeteaseUser(
            uid = uid,
            nickname = profile.text("nickname").ifBlank { profile.text("userName") }.ifBlank { base?.nickname ?: "网易云用户" },
            avatar = secureImage(profile.text("avatarUrl")) ?: base?.avatar,
            membership = when {
                vipType >= 10 || vipType == 11 -> "黑胶 VIP"
                vipType > 0 -> "音乐包"
                else -> null
            },
            level = profile.optInt("level", root.optInt("level", levelObj?.optInt("level", base?.level ?: 0) ?: 0)).takeIf { it > 0 },
            following = profile.optInt("follows", -1).takeIf { it >= 0 },
            followers = profile.optInt("followeds", -1).takeIf { it >= 0 },
            listens = root.optLong("listenSongs", profile.optLong("listenSongs", 0L)).takeIf { it > 0 },
        )
    }

    fun playlist(source: JSONObject): NeteasePlaylistData? {
        val id = source.identifier() ?: return null
        val creator = source.optJSONObject("creator")
        val creatorId = creator?.identifier("userId") ?: creator?.identifier("id") ?: source.identifier("userId").orEmpty()
        val name = source.text("name").ifBlank { "未命名歌单" }
        val alg = source.text("alg").lowercase()
        return NeteasePlaylistData(
            id = id,
            name = name,
            cover = secureImage(source.text("coverImgUrl").ifBlank { source.text("picUrl") }),
            count = source.optInt("trackCount", -1).takeIf { it >= 0 },
            creatorId = creatorId,
            creator = creator?.text("nickname").orEmpty().ifBlank { source.text("creatorNickName") },
            description = source.text("description"),
            plays = source.optLong("playCount", -1L).takeIf { it >= 0 },
            specialType = source.optInt("specialType", 0),
            isRadar = source.optBoolean("radar", false) || alg.contains("radar") || name.contains("私人雷达"),
        )
    }

    fun playlists(array: JSONArray?): List<NeteasePlaylistData> = array?.objects()?.mapNotNull(::playlist).orEmpty()

    fun track(source: JSONObject, addedAt: Long = 0L): NeteaseTrackData? {
        val id = source.identifier() ?: return null
        val album = source.optJSONObject("al") ?: source.optJSONObject("album")
        val artists = source.optJSONArray("ar") ?: source.optJSONArray("artists")
        val names = artists?.objects()?.map { it.text("name") }?.filter { it.isNotBlank() }.orEmpty()
        return NeteaseTrackData(
            id = id,
            name = source.text("name").ifBlank { source.text("title") }.ifBlank { "未命名歌曲" },
            artist = names.joinToString(" / ").ifBlank { source.text("artistName").ifBlank { "未知歌手" } },
            album = album?.text("name").orEmpty().ifBlank { source.text("albumName").ifBlank { "未知专辑" } },
            durationMs = source.optLong("dt", source.optLong("duration", 0L)).coerceAtLeast(0L),
            cover = secureImage(album?.text("picUrl").orEmpty().ifBlank { album?.text("blurPicUrl").orEmpty() }.ifBlank { source.text("coverImgUrl") }),
            addedAtMs = addedAt.takeIf { it > 0 } ?: source.optLong("at", source.optLong("addTime", 0L)),
        )
    }

    fun tracks(array: JSONArray?): List<NeteaseTrackData> = array?.objects()?.mapNotNull { track(it) }.orEmpty()

    fun artist(source: JSONObject?): NeteaseArtistData? {
        if (source == null) return null
        val id = source.identifier() ?: return null
        val aliases = source.optJSONArray("alias")?.let { array ->
            (0 until array.length()).mapNotNull { array.optString(it).trim().takeIf(String::isNotEmpty) }
        }.orEmpty()
        return NeteaseArtistData(
            id = id,
            name = source.text("name").ifBlank { "未知歌手" },
            avatar = secureImage(source.text("picUrl").ifBlank { source.text("img1v1Url") }),
            alias = aliases.joinToString(" / "),
            description = source.text("briefDesc").ifBlank { source.text("description") },
            songs = source.optInt("musicSize", -1).takeIf { it >= 0 },
            albums = source.optInt("albumSize", -1).takeIf { it >= 0 },
        )
    }

    fun artists(array: JSONArray?): List<NeteaseArtistData> = array?.objects()?.mapNotNull(::artist).orEmpty()

    fun album(source: JSONObject?): NeteaseAlbumData? {
        if (source == null) return null
        val id = source.identifier() ?: return null
        val artistArray = source.optJSONArray("artists") ?: source.optJSONArray("ar")
        val artist = artistArray?.objects()?.map { it.text("name") }?.filter { it.isNotBlank() }.orEmpty()
            .joinToString(" / ").ifBlank { source.text("artistName") }.ifBlank { "未知歌手" }
        val cover = source.text("picUrl").ifBlank { source.text("blurPicUrl") }.ifBlank { source.text("coverImgUrl") }
        return NeteaseAlbumData(
            id = id,
            name = source.text("name").ifBlank { "未命名专辑" },
            artist = artist,
            cover = secureImage(cover),
            count = source.optInt("size", source.optInt("trackCount", -1)).takeIf { it >= 0 },
            description = source.text("description").ifBlank { source.text("briefDesc") },
            publishedAt = source.optLong("publishTime", 0L).coerceAtLeast(0L),
        )
    }

    fun albums(array: JSONArray?): List<NeteaseAlbumData> = array?.objects()?.mapNotNull(::album).orEmpty()

    fun recent(root: JSONObject): List<NeteaseTrackData> {
        val data = root.optJSONObject("data")
        val rows = root.optJSONArray("allData") ?: data?.optJSONArray("allData")
            ?: root.optJSONArray("data") ?: data?.optJSONArray("weekData") ?: root.optJSONArray("weekData") ?: return emptyList()
        val seen = HashSet<String>()
        return rows.objects().mapNotNull { record ->
            val time = record.optLong("playTime", record.optLong("lastPlayTime", 0L))
            val song = record.optJSONObject("song") ?: record
            track(song, time)?.takeIf { seen.add(it.id) }
        }
    }
}

internal class NeteaseClient(private val transport: NeteaseTransport = NeteaseHttpTransport) {
    private fun call(path: String, params: JSONObject = JSONObject(), auth: NeteaseAuth? = null, timeoutMs: Int = 12_000): JSONObject {
        val cookie = auth?.let(NeteaseCookie::header)
        val body = params
        val raw = transport.post(path, NeteaseCrypto.weapi(body), cookie, timeoutMs)
        if (raw.status == 301 || raw.status == 302) throw NeteaseException(NeteaseErrorKind.NOT_LOGGED_IN, "登录状态已失效，请重新扫码")
        if (raw.status == 429) throw NeteaseException(NeteaseErrorKind.FORBIDDEN, "平台请求受限，请稍后再试", 429)
        if (raw.status == 401 || raw.status == 403) throw NeteaseException(NeteaseErrorKind.FORBIDDEN, "当前登录凭据无权访问，请重新登录")
        if (raw.status !in 200..299) throw NeteaseException(NeteaseErrorKind.API_CHANGED, "网易云音乐请求失败（HTTP ${raw.status}）")
        val json = try {
            JSONObject(raw.text)
        } catch (e: Exception) {
            throw NeteaseException(NeteaseErrorKind.API_CHANGED, "网易云音乐返回了无法解析的数据")
        }
        val code = json.optInt("code", -1)
        if (code == 200) return json
        if (code == -460 || code == 8821 || code == 429) {
            throw NeteaseException(NeteaseErrorKind.FORBIDDEN, "平台要求安全验证或暂时限制请求，请在网易云音乐中确认后再试", code)
        }
        val serverMessage = json.text("msg").ifBlank { json.text("message") }
        when (code) {
            301, 302 -> throw NeteaseException(NeteaseErrorKind.NOT_LOGGED_IN, "登录状态已失效，请重新扫码", code)
            400, 401, 403 -> throw NeteaseException(NeteaseErrorKind.FORBIDDEN, "当前账号未获访问权限，请在网易云音乐确认账号状态", code)
            404, 405 -> throw NeteaseException(NeteaseErrorKind.API_CHANGED, "网易云音乐接口已变更，请稍后重试", code)
            else -> throw NeteaseException(NeteaseErrorKind.API_CHANGED, serverMessage.ifBlank { "网易云音乐暂时无法完成请求（$code）" }, code)
        }
    }

    fun qrKey(): String {
        val json = call("/weapi/login/qrcode/unikey", JSONObject().put("type", 1))
        return json.optString("unikey", "").trim().takeIf { it.length in 8..512 }
            ?: throw NeteaseException(NeteaseErrorKind.API_CHANGED, "获取登录二维码失败，请稍后重试")
    }

    fun pollQr(key: String): QrPoll {
        val raw = transport.post("/weapi/login/qrcode/client/login", NeteaseCrypto.weapi(JSONObject().put("key", key).put("type", 1)), "os=pc; appver=2.10.13", 12_000)
        if (raw.status !in 200..299) return QrPoll(QrState.ERROR, notice = "网易云登录服务暂时不可用（HTTP ${raw.status}），请重新获取二维码")
        val json = try { JSONObject(raw.text) } catch (e: Exception) { return QrPoll(QrState.ERROR, notice = "网易云音乐返回了无法解析的数据") }
        return when (json.optInt("code", -1)) {
            801 -> QrPoll(QrState.WAITING)
            802 -> QrPoll(QrState.CONFIRM, notice = "已扫码，请在手机上确认登录")
            803 -> {
                val auth = NeteaseCookie.fromSetCookies(raw.setCookies)
                if (auth == null) QrPoll(QrState.ERROR, notice = "登录成功但未取得有效凭据，请重新扫码")
                else QrPoll(QrState.AUTHORIZED, auth)
            }
            800 -> QrPoll(QrState.EXPIRED)
            8821 -> QrPoll(QrState.RISK, notice = "当前账号需要完成安全验证，请在网易云网页端验证后重试")
            else -> QrPoll(QrState.ERROR, notice = "扫码登录返回未知状态（${json.optInt("code", -1)}）")
        }
    }

    fun account(auth: NeteaseAuth): NeteaseUser? =
        NeteaseParsing.user(call("/weapi/w/nuser/account/get", JSONObject(), auth))

    fun userDetail(uid: Long, auth: NeteaseAuth): NeteaseUser? =
        NeteaseParsing.user(call("/weapi/v1/user/detail/$uid", JSONObject(), auth), null)

    fun userPlaylists(uid: Long, auth: NeteaseAuth, offset: Int, limit: Int): PlaylistBatch {
        val root = call("/weapi/user/playlist", JSONObject().put("uid", uid).put("limit", limit).put("offset", offset).put("includeVideo", true), auth)
        val raw = root.optJSONArray("playlist")
            ?: throw NeteaseException(NeteaseErrorKind.API_CHANGED, "未收到歌单目录")
        val more = when {
            !root.isNull("more") -> root.optBoolean("more")
            !root.isNull("hasMore") -> root.optBoolean("hasMore")
            else -> null
        }
        return PlaylistBatch(NeteaseParsing.playlists(raw), raw.length(), more)
    }

    fun playlistDetail(id: Long, auth: NeteaseAuth): TrackDirectory {
        val root = call("/weapi/v6/playlist/detail", JSONObject().put("id", id).put("n", 100000).put("s", 8), auth)
        val playlist = root.optJSONObject("playlist") ?: throw NeteaseException(NeteaseErrorKind.API_CHANGED, "无法读取歌单详情，请稍后重试")
        if (playlist.identifier() != id.toString()) {
            throw NeteaseException(NeteaseErrorKind.API_CHANGED, "返回的歌单编号与所选歌单不一致，已停止更新")
        }
        val ids = playlist.optJSONArray("trackIds")
        val tracks = playlist.optJSONArray("tracks")
        val count = playlist.optInt("trackCount", -1).takeIf { it >= 0 }
        if (ids == null && tracks == null && count != 0)
            throw NeteaseException(NeteaseErrorKind.API_CHANGED, "歌单未返回曲目列表")
        val ordered = linkedMapOf<String, Long>()
        if (ids != null) for (i in 0 until ids.length()) {
            val row = ids.optJSONObject(i)
            val key = row?.identifier() ?: ids.optString(i).toLongOrNull()?.takeIf { it > 0 }?.toString()
            if (key != null) ordered[key] = row?.optLong("at", 0L) ?: 0L
        }
        val available = NeteaseParsing.tracks(tracks)
        // tracks can contain obsolete rows or just the first page. Only trackIds defines
        // membership and order when present, even if the user just emptied the list.
        if (ids == null) {
            available.forEach { ordered.putIfAbsent(it.id, it.addedAtMs) }
        } else if (ordered.isEmpty() && (ids.length() > 0 || (count ?: 0) > 0)) {
            throw NeteaseException(NeteaseErrorKind.API_CHANGED, "歌单曲目编号不完整，请刷新重试")
        }
        return TrackDirectory(ordered, available.filter { it.id in ordered }, count,
            ids?.length() ?: tracks?.length() ?: 0, playlist.text("name"))
    }

    fun likedIds(uid: Long, auth: NeteaseAuth): Set<String> {
        val ids = call("/weapi/song/like/get", JSONObject().put("uid", uid), auth).optJSONArray("ids")
            ?: throw NeteaseException(NeteaseErrorKind.API_CHANGED, "未收到红心歌曲列表")
        return (0 until ids.length()).mapNotNullTo(linkedSetOf()) {
            ids.opt(it)?.toString()?.toLongOrNull()?.takeIf { n -> n > 0 }?.toString()
        }
    }

    /** Writes the account's real liked playlist. The cookie (including __csrf) is supplied to weapi. */
    fun like(trackId: Long, liked: Boolean, auth: NeteaseAuth) {
        call("/weapi/radio/like", JSONObject()
            .put("alg", "itembased").put("trackId", trackId)
            .put("like", liked).put("time", 3), auth)
    }

    fun recent(auth: NeteaseAuth, uid: Long): List<NeteaseTrackData> {
        val root = call("/weapi/v1/play/record", JSONObject().put("uid", uid).put("type", 1).put("limit", 100).put("offset", 0).put("total", true).put("allData", true), auth)
        return NeteaseParsing.recent(root)
    }

    fun songDetails(ids: List<String>, auth: NeteaseAuth): List<NeteaseTrackData> {
        if (ids.isEmpty()) return emptyList()
        val c = JSONArray()
        val numericIds = JSONArray()
        ids.forEach { id -> id.toLongOrNull()?.let { c.put(JSONObject().put("id", it)); numericIds.put(it) } }
        if (c.length() == 0) return emptyList()
        val root = call("/weapi/v3/song/detail", JSONObject().put("c", c.toString()).put("ids", numericIds.toString()), auth)
        return NeteaseParsing.tracks(root.optJSONArray("songs"))
    }

    fun streamUrl(id: String, auth: NeteaseAuth): NeteaseStreamData {
        val numeric = id.toLongOrNull() ?: throw NeteaseException(NeteaseErrorKind.API_CHANGED, "歌曲标识无效")
        val root = call("/weapi/song/enhance/player/url/v1", JSONObject().put("ids", "[$numeric]").put("level", "exhigh").put("encodeType", "mp3"), auth, 15_000)
        val row = root.optJSONArray("data")?.optJSONObject(0) ?: return NeteaseStreamData(null, false, 0)
        val url = row.text("url").takeIf { it.isNotBlank() }
        return NeteaseStreamData(url, !row.isNull("freeTrialInfo"), row.optInt("fee", root.optInt("fee", 0)))
    }

    fun lyrics(id: String, auth: NeteaseAuth): NeteaseLyricsData {
        val numeric = id.toLongOrNull() ?: throw NeteaseException(NeteaseErrorKind.API_CHANGED, "歌曲标识无效")
        val root = call("/weapi/song/lyric", JSONObject().put("id", numeric).put("lv", -1).put("kv", -1).put("tv", -1).put("rv", -1), auth)
        return NeteaseLyricsData(
            original = root.optJSONObject("lrc")?.optString("lyric", "").orEmpty(),
            translation = root.optJSONObject("tlyric")?.optString("lyric", "").orEmpty(),
            pureMusic = root.optBoolean("nolyric", false) || root.optBoolean("pureMusic", false),
        )
    }

    fun daily(auth: NeteaseAuth): List<NeteaseTrackData> =
        NeteaseParsing.tracks(call("/weapi/v3/discovery/recommend/songs", JSONObject(), auth).optJSONObject("data")?.optJSONArray("dailySongs"))

    fun personalized(auth: NeteaseAuth): List<NeteasePlaylistData> =
        NeteaseParsing.playlists(call("/weapi/personalized/playlist", JSONObject().put("limit", 30).put("total", true).put("n", 1000), auth).optJSONArray("result"))

    fun toplists(auth: NeteaseAuth): List<NeteasePlaylistData> =
        NeteaseParsing.playlists(call("/weapi/toplist", JSONObject(), auth).optJSONArray("list"))

    /**
     * Cloud search covers the four user-visible categories. The returned songs are raw platform
     * rows; the library turns accepted rows into playable catalogue entries.
     */
    fun search(query: String, type: Category, offset: Int = 0, limit: Int = 30, auth: NeteaseAuth): NeteaseSearchResult {
        val keyword = query.trim().take(120)
        if (keyword.isEmpty()) return NeteaseSearchResult()
        val safeLimit = limit.coerceIn(1, 100)
        val safeOffset = offset.coerceAtLeast(0)
        val platformType = when (type) {
            Category.SONG -> 1
            Category.ARTIST -> 100
            Category.ALBUM -> 10
            Category.PLAYLIST -> 1000
        }
        val root = call(
            "/weapi/cloudsearch/pc",
            JSONObject().put("s", keyword).put("type", platformType).put("limit", safeLimit)
                .put("offset", safeOffset).put("total", true),
            auth,
        )
        val result = root.optJSONObject("result") ?: JSONObject()
        val countKey = when (type) {
            Category.SONG -> "songCount"
            Category.ARTIST -> "artistCount"
            Category.ALBUM -> "albumCount"
            Category.PLAYLIST -> "playlistCount"
        }
        val total = result.optInt(countKey, -1).takeIf { it >= 0 }
        val serverMore = when {
            !result.isNull("more") -> result.optBoolean("more")
            !result.isNull("hasMore") -> result.optBoolean("hasMore")
            else -> null
        }
        return when (type) {
            Category.SONG -> {
                val rows = result.optJSONArray("songs")
                NeteaseSearchResult(songs = NeteaseParsing.tracks(rows), total = total,
                    nextOffset = nextSearchOffset(safeOffset, rows?.length() ?: 0, safeLimit, total, serverMore))
            }
            Category.ARTIST -> {
                val rows = result.optJSONArray("artists")
                NeteaseSearchResult(artists = NeteaseParsing.artists(rows), total = total,
                    nextOffset = nextSearchOffset(safeOffset, rows?.length() ?: 0, safeLimit, total, serverMore))
            }
            Category.ALBUM -> {
                val rows = result.optJSONArray("albums")
                NeteaseSearchResult(albums = NeteaseParsing.albums(rows), total = total,
                    nextOffset = nextSearchOffset(safeOffset, rows?.length() ?: 0, safeLimit, total, serverMore))
            }
            Category.PLAYLIST -> {
                val rows = result.optJSONArray("playlists")
                NeteaseSearchResult(playlists = NeteaseParsing.playlists(rows), total = total,
                    nextOffset = nextSearchOffset(safeOffset, rows?.length() ?: 0, safeLimit, total, serverMore))
            }
        }
    }

    fun artist(id: Long, auth: NeteaseAuth): NeteaseArtistDetail {
        val root = call("/weapi/v1/artist/$id", JSONObject(), auth)
        val artist = NeteaseParsing.artist(root.optJSONObject("artist"))
            ?: throw NeteaseException(NeteaseErrorKind.API_CHANGED, "无法读取歌手资料，请稍后重试")
        return NeteaseArtistDetail(artist, NeteaseParsing.tracks(root.optJSONArray("hotSongs")))
    }

    fun artistAlbums(id: Long, auth: NeteaseAuth, offset: Int = 0, limit: Int = 100): NeteaseAlbumPage {
        val safeLimit = limit.coerceIn(1, 100)
        val safeOffset = offset.coerceAtLeast(0)
        val root = call("/weapi/artist/albums/$id", JSONObject().put("limit", safeLimit).put("offset", safeOffset).put("total", true), auth)
        val rows = root.optJSONArray("hotAlbums") ?: root.optJSONArray("albums") ?: JSONArray()
        val total = root.optInt("total", -1).takeIf { it >= 0 }
            ?: root.optInt("albumCount", -1).takeIf { it >= 0 }
        val more = when {
            !root.isNull("more") -> root.optBoolean("more")
            !root.isNull("hasMore") -> root.optBoolean("hasMore")
            else -> null
        }
        return NeteaseAlbumPage(NeteaseParsing.albums(rows), total, nextSearchOffset(safeOffset, rows.length(), safeLimit, total, more))
    }

    fun album(id: Long, auth: NeteaseAuth): NeteaseAlbumDetail {
        val root = call("/weapi/v1/album/$id", JSONObject(), auth)
        val album = NeteaseParsing.album(root.optJSONObject("album"))
            ?: throw NeteaseException(NeteaseErrorKind.API_CHANGED, "无法读取专辑资料，请稍后重试")
        return NeteaseAlbumDetail(album, NeteaseParsing.tracks(root.optJSONArray("songs")))
    }
}

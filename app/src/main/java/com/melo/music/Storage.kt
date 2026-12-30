package com.melo.music

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private val Context.prefs by preferencesDataStore("settings")
typealias Prefs = Map<String,String>
fun Prefs.opt(k:String,d:String="")=get(k)?:d
fun Prefs.on(k:String,d:Boolean=true)=get(k)?.toBoolean()?:d
fun Prefs.num(k:String,d:Int)=get(k)?.toIntOrNull()?:d

class Melo: Application() {
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    internal val covers by lazy { CoverStore(scope,{java.io.File(cacheDir,"album-art-v1")}) }
    val repository by lazy { Repository(this) }
    private val stored by lazy { prefs.data.catch { if(it is IOException)emit(emptyPreferences()) else throw it } }
    private val liveNumbers=MutableStateFlow<Map<String,String>>(emptyMap())
    private val pendingNumbers=mutableMapOf<String,Job>()
    val prefsState by lazy { stored.combine(liveNumbers) { p,live ->
        p.asMap().entries.associate { it.key.name to it.value.toString() } + live
    }.stateIn(scope,SharingStarted.Eagerly,emptyMap()) }
    suspend fun startPage()=stored.first()[stringPreferencesKey("start")]?.toIntOrNull()?.coerceIn(0,2)?:0
    fun setting(key:String,value:Any) = settings(key to value)
    fun settings(vararg values:Pair<String,Any>) {
        scope.launch {
            try { prefs.edit { record ->
                for ((key,value) in values) record[stringPreferencesKey(key)]=value.toString()
            } }
            catch(_:IOException){repository.message("无法保存设置")}
        }
    }

    // Keep dragging responsive without queuing a DataStore write per pointer movement.
    // A short trailing write also saves values when a slider leaves composition mid-touch.
    fun number(key:String,value:Int,finished:Boolean) {
        val raw=value.toString()
        pendingNumbers.remove(key)?.cancel()
        liveNumbers.update { it+(key to raw) }
        pendingNumbers[key]=scope.launch(start=CoroutineStart.LAZY) {
            if(!finished)delay(180)
            try { prefs.edit { it[stringPreferencesKey(key)]=raw } }
            catch(_:IOException){repository.message("无法保存设置")}
            finally {
                if (isActive) {
                    pendingNumbers.remove(key)
                    liveNumbers.update { it-key }
                }
            }
        }.also { it.start() }
    }
    var sleepPreset=0
    val sleepUntil=MutableStateFlow(0L)
    val account by lazy { NeteaseAccount(this) }
}

internal fun addQuery(history:List<String>,query:String):List<String>{
    val q=query.trim().take(120)
    return if(q.isBlank())history else (listOf(q)+history.filterNot{it.equals(q,true)}).take(25)
}

internal data class QueueMark(val uid:Long,val songIds:List<String>,val index:Int,val position:Long,val mode:Int)
class Repository(private val app:Melo){
    private val io=Dispatchers.IO.limitedParallelism(1)
    private val historyKey=stringPreferencesKey("searchHistory")
    private val queue=DeviceVault(app,"melo.player.queue.v2")
    val messages=MutableSharedFlow<String>(extraBufferCapacity=10)
    fun message(text:String){messages.tryEmit(text)}
    private fun queries(data:String?):List<String> = runCatching {
        val a=JSONArray(data?:"[]")
        List(minOf(a.length(),25)){a.getString(it)}
    }.getOrDefault(emptyList())
    val history=app.prefs.data.map { queries(it[historyKey]) }.catch { emit(emptyList()) }
        .stateIn(app.scope,SharingStarted.Eagerly,emptyList())
    fun updateHistory(change:(List<String>)->List<String>){
        app.scope.launch {
            try {app.prefs.edit {p->p[historyKey]=JSONArray(change(queries(p[historyKey]))).toString()}}
            catch(_:IOException){message("搜索历史未能保存")}
        }
    }
    internal fun saveQueue(cloud:CloudLibrary,ids:List<String>,index:Int,position:Long,mode:Int){
        app.scope.launch(io){
            if(!cloud.isOpen||app.account.state.value.cloud!==cloud)return@launch
            try {
                if(ids.isEmpty()){queue.clear();return@launch}
                val entries=JSONArray()
                for(id in ids)entries.put(cloud.lookup(id)?.cloud?.songId?:return@launch)
                if(!cloud.isOpen)return@launch
                queue.write(JSONObject().put("uid",cloud.uid).put("ids",entries).put("at",index)
                    .put("ms",position.coerceAtLeast(0)).put("mode",mode))
            }catch(_:Exception){message("无法保存播放进度")}
        }
    }
    internal suspend fun loadQueue(uid:Long):QueueMark?=withContext(io){
        runCatching{
            val o=queue.read()
            if(o.optLong("uid")!=uid)return@runCatching null
            val rows=o.getJSONArray("ids")
            QueueMark(uid,List(rows.length()){rows.getString(it)},o.getInt("at"),o.getLong("ms"),o.getInt("mode"))
        }.getOrNull()
    }
    internal suspend fun clearQueue()=withContext(io){queue.clear()}
}

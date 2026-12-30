package com.melo.music

data class Song(val id:String, val title:String, val artist:String, val album:String, val duration:Long,
                val added:Long=0, val type:String="网易云音乐", val cloud:CloudTrack?=null, val image:String?=null)

fun clock(ms:Long):String {
    val s=ms.coerceAtLeast(0)/1000
    return (s/60).toString()+":"+(s%60).toString().padStart(2,'0')
}

data class Word(val at:Long,val text:String)
data class Line(val at:Long,val text:String,val translation:String="",val words:List<Word> = emptyList())
private val stamp=Regex("""\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]""")
private val syllable=Regex("""<(\d+):(\d{1,2})(?:[.:](\d{1,3}))?>([^<]*)""")
private fun MatchResult.ms()=groupValues[1].toLong()*60000+groupValues[2].toLong()*1000+groupValues[3].padEnd(3,'0').toLong()
fun parseLyrics(raw:String):List<Line> {
    val shift=Regex("""\[offset:([+-]?\d+)]""",RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.toLongOrNull()?:0L
    val rows=sortedMapOf<Long,Line>()
    raw.lineSequence().forEach { row ->
        val body=row.replace(stamp,"").trim().removePrefix("\uFEFF")
        val text=body.replace(syllable,"$4").trim()
        if(text.isNotBlank()) stamp.findAll(row).forEach {
            val time=it.ms()+shift
            val prior=rows[time]
            rows[time]=prior?.copy(translation=text)?:Line(time,text,words=syllable.findAll(body).map { m->Word(m.ms()+shift,m.groupValues[4]) }.toList())
        }
    }
    return rows.values.toList()
}
fun List<Line>.active(at:Long):Int {
    val p=binarySearchBy(at){it.at}
    return if(p>=0) p else (-p-2).coerceAtLeast(0)
}

data class Profile(val id:String,val nickname:String,val avatar:String?,val membership:String?,
                   val level:Int?, val following:Int?,val followers:Int?,val listens:Long?)
enum class Category { SONG, ARTIST, ALBUM, PLAYLIST }


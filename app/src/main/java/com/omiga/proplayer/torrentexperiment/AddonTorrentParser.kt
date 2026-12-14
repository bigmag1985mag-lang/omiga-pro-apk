package com.omiga.proplayer.torrentexperiment
import org.json.JSONObject
import java.util.Locale

/** Stremio stream infoHash subset only; no API keys, magnet URI, trackers or HTTP streams. */
internal data class TorrentResult(val name:String,val description:String,val infoHash:String,val fileIndex:Int?)
internal object AddonTorrentParser {
    fun parse(response:JSONObject):List<TorrentResult> {
        val results=ArrayList<TorrentResult>()
        val streams=response.optJSONArray("streams") ?: return results
        val seen=HashSet<Pair<String,Int?>>()
        fun label(s:String,max:Int):String = s.filter{!it.isISOControl()}.trim().take(max)
        for(i in 0 until minOf(streams.length(),80)) {
            val item=streams.optJSONObject(i) ?: continue
            val raw=item.opt("infoHash") as? String ?: continue
            if(!raw.matches(Regex("[A-Fa-f0-9]{40}")))continue
            val hash=raw.lowercase(Locale.ROOT)
            val index = if(!item.has("fileIdx") || item.isNull("fileIdx")) null else {
                val number=item.opt("fileIdx")
                if(number !is Int && number !is Long) continue
                val v=(number as Number).toLong()
                if(v !in 0..9999)continue
                v.toInt()
            }
            if(!seen.add(hash to index))continue
            val title=label(item.optString("name","Torrent"),100).ifEmpty{"Torrent"}
            val description=label(item.optString("description",item.optString("title","")),400)
            results.add(TorrentResult(title,description,hash,index))
        }
        return results
    }
}

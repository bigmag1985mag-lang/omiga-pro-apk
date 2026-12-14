package com.omiga.proplayer.torrentexperiment
import org.libtorrent4j.SessionManager
import java.io.IOException
import java.nio.file.Path
import java.util.Locale

/** Blocking worker-thread-only metadata lookup. The caller owns and must stop the session.
 * This version deliberately accepts no embedded trackers, credentials, or arbitrary URLs. */
internal object MagnetMetadata {
    fun fetch(session:SessionManager, hash:String, temporary:Path, timeoutSeconds:Int=20):ByteArray {
        require(hash.matches(Regex("[0-9a-fA-F]{40}")))
        require(timeoutSeconds in 1..60)
        val magnet="magnet:?xt=urn:btih:"+hash.lowercase(Locale.ROOT)
        val data=session.fetchMagnet(magnet,timeoutSeconds,temporary.toFile())
            ?: throw IOException("torrent metadata unavailable or interrupted")
        if(data.size !in 1..2_097_152) throw IOException("invalid torrent metadata size")
        val info=org.libtorrent4j.TorrentInfo(data)
        if(!info.isValid || !info.infoHash().toHex().equals(hash,ignoreCase=true)) throw IOException("metadata hash mismatch")
        return data
    }
}

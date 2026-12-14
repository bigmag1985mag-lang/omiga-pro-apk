package com.omiga.proplayer.torrentexperiment

import org.libtorrent4j.TorrentHandle
import java.io.Closeable
import java.io.IOException

/** Small seam for testability; implementations own no torrent session. */
internal interface PieceHandle {
    fun isValid(): Boolean
    fun havePiece(piece: Int): Boolean
    fun clearDeadlines()
    fun deadline(piece: Int, delayMs: Int)
}
internal class NativePieceHandle(private val handle: TorrentHandle) : PieceHandle {
    override fun isValid() = handle.isValid
    override fun havePiece(piece: Int) = handle.havePiece(piece)
    override fun clearDeadlines() = handle.clearPieceDeadlines()
    override fun deadline(piece: Int, delayMs: Int) = handle.setPieceDeadline(piece, delayMs)
}
/** One active reader owns one adapter; close cancels adapter, not the torrent session. */
internal class LibtorrentPieces(private val handle: PieceHandle, private val totalPieces: Int) : VerifiedPieces, Closeable {
    private val monitor = Object()
    @Volatile private var closed = false
    init { require(totalPieces > 0) }
    private fun ensureLive() {
        if (closed) throw IOException("torrent adapter closed")
        if (!handle.isValid()) throw IOException("torrent handle invalid")
    }
    override fun prioritize(first: Int, last: Int) {
        require(first >= 0 && last >= first && last < totalPieces)
        synchronized(monitor) {
            ensureLive()
            // Bounded number of deadlines; reads will request more on subsequent calls.
            handle.clearDeadlines()
            val end = minOf(last.toLong(), first.toLong() + 31).toInt()
            for (i in first..end) if (!handle.havePiece(i)) handle.deadline(i, (i-first)*150)
        }
    }
    override fun hasVerified(piece: Int): Boolean {
        require(piece in 0 until totalPieces)
        synchronized(monitor) { ensureLive(); return handle.havePiece(piece) }
    }
    override fun awaitChange(maxWaitMillis: Long) {
        require(maxWaitMillis > 0)
        synchronized(monitor) { ensureLive(); monitor.wait(minOf(maxWaitMillis, 250)); ensureLive() }
    }
    /** Called by a future piece-finished alert listener. Polling remains as a fallback. */
    fun wake() { synchronized(monitor) { monitor.notifyAll() } }
    override fun close() {
        synchronized(monitor) {
            if (!closed) {
                closed = true
                try { if (handle.isValid()) handle.clearDeadlines() } finally { monitor.notifyAll() }
            }
        }
    }
}

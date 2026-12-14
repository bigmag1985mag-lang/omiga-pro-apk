package com.omiga.proplayer.torrentexperiment

import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.RandomAccessFile
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** Backend implementation must wake waiters on piece completion and cancellation.
 * This experiment provides no backend, network, torrent session or player integration. */
internal interface VerifiedPieces {
    fun prioritize(first: Int, last: Int)
    fun hasVerified(piece: Int): Boolean
    fun awaitChange(maxWaitMillis: Long)
}

internal class VerifiedRangeReader(
    private val file: RandomAccessFile,
    private val fileOffset: Long,
    private val fileSize: Long,
    private val pieceLength: Int,
    private val numPieces: Int,
    private val pieces: VerifiedPieces,
    private val waitTimeoutMillis: Long = 30000,
    private val clockNanos: () -> Long = System::nanoTime,
    private val onClosed: () -> Unit = {}
) : Closeable {
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
    init {
        require(waitTimeoutMillis in 1..3_600_000)
        PiecePlanner.map(fileOffset, fileSize, pieceLength, numPieces, 0, 1)
        PiecePlanner.map(fileOffset, fileSize, pieceLength, numPieces, fileSize - 1, 1)
    }
    /** Read at selected-file position; partial returns are valid. Not concurrent-reader safe. */
    @Throws(IOException::class)
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        require(position in 0..fileSize)
        require(offset >= 0 && length >= 0 && offset <= buffer.size - length)
        if (closed.get()) throw IOException("reader closed")
        if (length == 0) return 0
        if (position == fileSize) return -1
        val requestLength = minOf(length.toLong(), fileSize - position)
        val window = PiecePlanner.map(fileOffset, fileSize, pieceLength, numPieces, position, requestLength)
        pieces.prioritize(window.first, window.last)
        val started = clockNanos()
        while (true) {
            if (closed.get()) throw IOException("reader closed")
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("interrupted")
            val available = PiecePlanner.verifiedBytes(fileOffset,fileSize,pieceLength,numPieces,position,requestLength,pieces::hasVerified)
            if (available > 0) {
                val toRead = minOf(available, requestLength).toInt()
                file.seek(position)
                val read = file.read(buffer, offset, toRead)
                if (read <= 0) throw EOFException("verified data missing from selected file")
                return read
            }
            val elapsedNanos = (clockNanos() - started).coerceAtLeast(0)
            val remainingNanos = TimeUnit.MILLISECONDS.toNanos(waitTimeoutMillis) - elapsedNanos
            if (remainingNanos <= 0) throw SocketTimeoutException("torrent piece timeout")
            try { pieces.awaitChange(minOf(250L, maxOf(1L,TimeUnit.NANOSECONDS.toMillis(remainingNanos)))) }
            catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw java.io.InterruptedIOException("interrupted") }
        }
    }
    override fun close() { if (closed.compareAndSet(false, true)) try { file.close() } finally { onClosed() } }
}

package com.omiga.proplayer.torrentexperiment

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSourceException
import java.io.EOFException
import java.io.IOException

/** Experimental adapter only; no live engine, playback UI, consent or integration yet. */
internal class TorrentDataSource(
    private val fileSize: Long,
    private val createReader: () -> VerifiedRangeReader
) : BaseDataSource(true) {
    private var reader: VerifiedRangeReader? = null
    private var remaining: Long = 0
    private var position: Long = 0
    private var activeUri: Uri? = null
    private var started = false

    @Throws(IOException::class)
    override fun open(spec: DataSpec): Long {
        check(reader == null && !started) { "already open" }
        transferInitializing(spec)
        if (spec.position > fileSize) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        position = spec.position
        remaining = fileSize - position
        if (spec.length != C.LENGTH_UNSET.toLong()) remaining = minOf(remaining, spec.length)
        val created = createReader()
        reader = created
        activeUri = spec.uri
        started = true
        transferStarted(spec)
        return remaining
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val r = reader ?: throw IOException("source is closed")
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val count = r.read(position, buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (count < 0) throw EOFException("premature torrent file EOF")
        position += count
        remaining -= count
        bytesTransferred(count)
        return count
    }
    override fun getUri(): Uri? = activeUri
    @Throws(IOException::class)
    override fun close() {
        activeUri = null
        val r = reader
        reader = null
        try { r?.close() } finally {
            if (started) { started = false; transferEnded() }
        }
    }
    class Factory(private val fileSize: Long, private val createReader: () -> VerifiedRangeReader) : DataSource.Factory {
        override fun createDataSource(): DataSource = TorrentDataSource(fileSize, createReader)
    }
}

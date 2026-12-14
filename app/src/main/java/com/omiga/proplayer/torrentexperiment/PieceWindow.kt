package com.omiga.proplayer.torrentexperiment

/** Pure range mapping for a single selected file within a multi-file torrent.
 * Does not start a torrent or read network data. end is exclusive. */
internal data class PieceWindow(val first: Int, val last: Int)
internal object PiecePlanner {
    fun map(fileOffset: Long, fileSize: Long, pieceLength: Int, numberOfPieces: Int,
            position: Long, length: Long): PieceWindow {
        require(fileOffset >= 0 && fileSize > 0 && pieceLength > 0 && numberOfPieces > 0)
        require(fileOffset <= Long.MAX_VALUE - fileSize)
        require(position >= 0 && position < fileSize && length > 0)
        val endInFile = if (length >= fileSize - position) fileSize else position + length
        val start = fileOffset + position
        val endInclusive = fileOffset + endInFile - 1
        val first = start / pieceLength
        val last = endInclusive / pieceLength
        require(last < numberOfPieces.toLong() && first <= last)
        return PieceWindow(first.toInt(), last.toInt())
    }
    /** Number of contiguous readable bytes at position given verified pieces only. */
    fun verifiedBytes(fileOffset: Long, fileSize: Long, pieceLength: Int, numberOfPieces: Int,
                      position: Long, length: Long, verified: (Int) -> Boolean): Long {
        val window = map(fileOffset, fileSize, pieceLength, numberOfPieces, position, length)
        val requestedEnd = if (length >= fileSize - position) fileSize else position + length
        var safeEnd = requestedEnd
        for (piece in window.first..window.last) {
            if (!verified(piece)) {
                safeEnd = minOf(safeEnd, maxOf(position, piece.toLong() * pieceLength - fileOffset))
                break
            }
        }
        return safeEnd - position
    }
}

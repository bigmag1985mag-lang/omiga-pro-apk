package com.omiga.proplayer.torrentexperiment

import org.libtorrent4j.Priority
import org.libtorrent4j.TorrentInfo
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.Locale

/** Metadata validation only: caller is responsible for consent and session cleanup. */
internal class TorrentSelection private constructor(
    val info: TorrentInfo, val fileIndex: Int, val relativePath: Path,
    val fileOffset: Long, val fileSize: Long, val priorities: Array<Priority>
) {
    /** Validate again immediately before opening; not sufficient against all filesystem races. */
    fun existingFileUnder(root: Path): Path {
        val base = root.toRealPath()
        val path = base.resolve(relativePath).normalize()
        if (!path.startsWith(base) || path == base) throw IOException("invalid file path")
        var part = base
        for (component in relativePath) {
            part = part.resolve(component)
            if (Files.isSymbolicLink(part)) throw IOException("symbolic link in torrent path")
        }
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw IOException("torrent file is not yet available")
        return path
    }
    companion object {
        /** Limits avoid unexpected giant metadata, file lists and downloads. */
        fun parse(bytes: ByteArray, expectedInfoHash: String, requestedIndex: Int?, maxFileSize: Long): TorrentSelection {
            require(bytes.size in 1..2_097_152)
            require(expectedInfoHash.matches(Regex("[a-fA-F0-9]{40}")))
            require(maxFileSize > 0)
            val info = TorrentInfo(bytes)
            require(info.isValid && info.infoHash().toHex().lowercase(Locale.ROOT)==expectedInfoHash.lowercase(Locale.ROOT)) { "metadata hash mismatch" }
            val files = info.files()
            require(files.numFiles() in 1..10000 && info.pieceLength()>0 && info.numPieces()>0)
            val idx=requestedIndex ?: (0 until files.numFiles()).maxByOrNull { files.fileSize(it) }!!
            require(idx in 0 until files.numFiles())
            val size=files.fileSize(idx)
            require(size in 1..maxFileSize) { "selected file size outside limit" }
            val raw=files.filePath(idx)
            require(raw.isNotEmpty() && !raw.contains('\\') && !raw.contains('\u0000'))
            val relative=java.nio.file.Paths.get(raw)
            require(!relative.isAbsolute && relative.nameCount>0 && relative.none { it.toString()==".." || it.toString()=="." })
            val start=files.fileOffset(idx)
            require(start>=0 && start<=Long.MAX_VALUE-size)
            val priorities=Array(files.numFiles()){ if(it==idx) Priority.DEFAULT else Priority.IGNORE }
            return TorrentSelection(info,idx,relative,start,size,priorities)
        }
    }
}

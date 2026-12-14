package com.omiga.proplayer.torrentexperiment

import org.libtorrent4j.SessionManager
import java.io.Closeable
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.atomic.AtomicBoolean

internal interface SessionStopper { fun stop() }
internal class NativeSessionStopper(private val session: SessionManager): SessionStopper {
    override fun stop() = session.stop()
}
/** Test-only building block. Construct, use and close on a worker thread, not Android UI thread.
 * Owns one private session and one new, exclusive cache folder. */
internal class TorrentSessionScope private constructor(
    val folder: Path, private val stopper: SessionStopper, private val pieces: Closeable?
) : Closeable {
    private val closing = AtomicBoolean(false)
    /** Folder is only removed after stop succeeds; no symbolic links are followed. */
    override fun close() {
        if (!closing.compareAndSet(false,true)) return
        var pieceFailure: Exception? = null
        try { pieces?.close() } catch(e: Exception) { pieceFailure = e }
        // If stop throws, never delete data still potentially in use.
        stopper.stop()
        deleteOwnedTree(folder)
        if (pieceFailure != null) throw IOException("piece adapter cleanup failed after session stop",pieceFailure)
    }
    companion object {
        fun create(privateCache: Path, stopper: SessionStopper, pieces: Closeable? = null): TorrentSessionScope {
            require(Files.isDirectory(privateCache))
            val root = privateCache.toRealPath()
            val folder = Files.createTempDirectory(root, "omiga-torrent-")
            check(folder.parent == root && Files.isDirectory(folder))
            return TorrentSessionScope(folder, stopper, pieces)
        }
        private fun deleteOwnedTree(folder: Path) {
            // Files.walkFileTree does not follow symlinks unless FOLLOW_LINKS is explicitly set.
            Files.walkFileTree(folder, object: SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.delete(file); return FileVisitResult.CONTINUE
                }
                override fun postVisitDirectory(dir: Path, error: IOException?): FileVisitResult {
                    if (error != null) throw error
                    Files.delete(dir); return FileVisitResult.CONTINUE
                }
            })
        }
    }
}

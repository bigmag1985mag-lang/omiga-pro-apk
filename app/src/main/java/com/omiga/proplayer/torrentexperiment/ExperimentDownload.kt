package com.omiga.proplayer.torrentexperiment

import org.libtorrent4j.*
import org.libtorrent4j.swig.torrent_flags_t
import java.io.Closeable
import java.io.RandomAccessFile
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Experimental session wiring. BLOCKING: callers must use a worker thread.
 * No Android UI, network consent, magnet retrieval or background lifecycle provided. */
internal class ExperimentDownload private constructor(
    val selection: TorrentSelection,
    private val scope: TorrentSessionScope,
    private val pieces: LibtorrentPieces,
    private val file: Path
): Closeable {
    private val closed=AtomicBoolean(false)
    private val lock=Any()
    private var active:VerifiedRangeReader?=null
    fun newReader(): VerifiedRangeReader = synchronized(lock) {
        check(!closed.get()) { "session closed" }
        check(active == null) { "only one active reader supported in this experiment" }
        selection.existingFileUnder(scope.folder)
        val fresh=VerifiedRangeReader(RandomAccessFile(file.toFile(),"r"),selection.fileOffset,selection.fileSize,
            selection.info.pieceLength(),selection.info.numPieces(),pieces,onClosed={synchronized(lock){active=null}})
        active=fresh
        fresh
    }
    override fun close(){
        if(!closed.compareAndSet(false,true)) return
        var failure:Exception?=null
        try { pieces.close() } catch(e:Exception) { failure=e }
        try { val r=synchronized(lock){active.also{active=null}};r?.close() } catch(e:Exception) { if(failure==null)failure=e else failure.addSuppressed(e) }
        try { scope.close() } catch(e:Exception) { if(failure==null)failure=e else failure.addSuppressed(e) }
        if(failure!=null) throw IOException("torrent cleanup failed",failure)
    }
    companion object {
        fun open(cache:Path, selection:TorrentSelection, settings:SettingsPack,
                 timeoutMs:Long=15000, onHandle:(TorrentHandle)->Unit={}): ExperimentDownload {
            require(timeoutMs in 1..120_000)
            val session=SessionManager()
            val scope=TorrentSessionScope.create(cache,NativeSessionStopper(session))
            var pieces:LibtorrentPieces?=null
            try {
                session.start(SessionParams(settings))
                session.download(selection.info,scope.folder.toFile(),null,selection.priorities,null,torrent_flags_t())
                val start=System.nanoTime()
                fun waitOnce(){
                    if(Thread.currentThread().isInterrupted) throw InterruptedException("cancelled")
                    if(System.nanoTime()-start>=TimeUnit.MILLISECONDS.toNanos(timeoutMs)) throw SocketTimeoutException("torrent preparation timeout")
                    Thread.sleep(50)
                }
                var handle:TorrentHandle?=null
                while(handle==null || !handle.isValid){waitOnce();handle=session.find(selection.info.infoHash())}
                onHandle(handle)
                var file:Path?=null
                while(file==null){
                    file=try{selection.existingFileUnder(scope.folder)}catch(_:IOException){null}
                    if(file==null)waitOnce()
                }
                pieces=LibtorrentPieces(NativePieceHandle(handle),selection.info.numPieces())
                return ExperimentDownload(selection,scope,pieces,file)
            } catch(t:Throwable){
                try{pieces?.close()}catch(e:Throwable){t.addSuppressed(e)}
                try{scope.close()}catch(e:Throwable){t.addSuppressed(e)}
                throw t
            }
        }
    }
}

package com.omiga.proplayer.torrentexperiment

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.DialogInterface
import android.os.Build
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.SessionParams
import java.util.concurrent.atomic.AtomicBoolean

/** Preliminary UI integration. Not released or Android-device-tested. Main-thread only. */
internal object TorrentPilot {
    private var active: Job? = null
    private class Job(val activity:Activity){
        val cancelled=AtomicBoolean(false)
        var waiting:AlertDialog?=null
        var dialog:Dialog?=null
        var download:ExperimentDownload?=null
        var player:ExoPlayer?=null
        var surface:PlayerView?=null
    }
    private fun message(a:Activity,s:String){if(!a.isFinishing && !a.isDestroyed)Toast.makeText(a,s,Toast.LENGTH_LONG).show()}
    private fun cleanup(download:ExperimentDownload?){if(download!=null)Thread{try{download.close()}catch(_:Exception){}}.start()}
    private fun stop(job:Job){
        if(!job.cancelled.compareAndSet(false,true))return
        if(active===job)active=null
        job.waiting?.dismiss();job.waiting=null
        job.surface?.player=null
        job.player?.release();job.player=null;job.surface=null
        val popup=job.dialog;job.dialog=null;popup?.dismiss()
        val d=job.download;job.download=null;cleanup(d)
    }
    fun stopFor(a:Activity){active?.let{if(it.activity===a)stop(it)}}
    fun start(a:Activity,hash:String,fileIndex:Int?,played:()->Unit){
        if(Build.VERSION.SDK_INT<28){message(a,"تجربة التورنت تتطلب Android 9 أو أحدث");return}
        if(!hash.matches(Regex("[a-fA-F0-9]{40}"))){message(a,"مصدر التورنت غير صالح");return}
        AlertDialog.Builder(a).setTitle("تجربة التورنت")
          .setMessage("قد يشارك جهازك أجزاء الملف مع مستخدمين آخرين، وقد يظهر لهم عنوان الإنترنت. قد يستهلك التشغيل مساحة وبيانات كبيرة. استخدم محتوى مسموحًا بمشاركته.\n\nهذه تجربة محدودة؛ قد لا يتوفر المصدر أو يفشل التشغيل، وقد تبقى ملفات مؤقتة عند إغلاق التطبيق قسرًا.")
          .setNegativeButton("إلغاء",null).setPositiveButton("أوافق وأجرب"){_,_->prepare(a,hash,fileIndex,played)}.show()
    }
    private fun prepare(a:Activity,hash:String,fileIndex:Int?,played:()->Unit){
        active?.let(::stop)
        val job=Job(a);active=job
        val waiting=AlertDialog.Builder(a).setTitle("جارٍ تجهيز المصدر…")
            .setMessage("قد يستغرق البحث عن الأجزاء دقيقة أو أكثر.")
            .setNegativeButton("إلغاء"){_,_->stop(job)}.setCancelable(false).create()
        job.waiting=waiting;waiting.show()
        Thread {
            var result:ExperimentDownload?=null
            try {
                val session=SessionManager()
                val folder=TorrentSessionScope.create(a.cacheDir.toPath(),NativeSessionStopper(session))
                val metadata=try{session.start(SessionParams(SettingsPack()));MagnetMetadata.fetch(session,hash,folder.folder,30)}finally{folder.close()}
                if(job.cancelled.get())return@Thread
                val free=a.cacheDir.usableSpace
                val limit=minOf(20L*1024*1024*1024,free-1024L*1024*1024)
                require(limit>0){"space"}
                val selection=TorrentSelection.parse(metadata,hash,fileIndex,limit)
                result=ExperimentDownload.open(a.cacheDir.toPath(),selection,SettingsPack(),30000)
                if(job.cancelled.get()){cleanup(result);result=null;return@Thread}
                val ready=result;result=null
                a.runOnUiThread{
                    if(job.cancelled.get() || a.isFinishing || a.isDestroyed){cleanup(ready);return@runOnUiThread}
                    job.waiting?.dismiss();job.waiting=null
                    job.download=ready
                    try{
                        val source=TorrentDataSource.Factory(ready.selection.fileSize){ready.newReader()}
                        val player=ExoPlayer.Builder(a).setMediaSourceFactory(DefaultMediaSourceFactory(source)).build()
                        val surface=PlayerView(a).apply{this.player=player;useController=true;keepScreenOn=true;setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)}
                        val dialog=Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen)
                        job.player=player;job.surface=surface;job.dialog=dialog
                        dialog.setContentView(surface);dialog.setOnDismissListener{stop(job)}
                        player.addListener(object:Player.Listener{
                            override fun onIsPlayingChanged(isPlaying:Boolean){if(isPlaying)played()}
                            override fun onPlayerError(error:PlaybackException){stop(job);message(a,"تعذر التشغيل. جرّب مصدرًا آخر.")}
                        })
                        dialog.show();dialog.window?.decorView?.systemUiVisibility=5894;surface.requestFocus()
                        player.setMediaItem(MediaItem.fromUri("https://example.invalid/omiga-torrent.mp4"))
                        player.prepare();player.playWhenReady=true
                    }catch(_:Exception){stop(job);message(a,"تعذر فتح مشغّل التجربة")}
                }
            }catch(_:Throwable){
                cleanup(result)
                a.runOnUiThread{if(!job.cancelled.get()){stop(job);message(a,"تعذر تجهيز التورنت: المصدر غير متاح أو المساحة غير كافية")}}
            }
        }.start()
    }
}

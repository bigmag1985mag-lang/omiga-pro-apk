package com.omiga.proplayer.ui

import android.app.AlertDialog
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks

object OmigaDiag {
    private val seen = java.util.WeakHashMap<Player, Boolean>()
    private val h = Handler(Looper.getMainLooper())
    private var ctx: Context? = null
    private var frame = false
    private var error = "لا يوجد"
    private var dialog: AlertDialog? = null

    fun watch(p: Player, c: Context) {
        ctx = c
        if (seen.put(p, true) != null) return
        p.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) { schedule(p) }
            override fun onRenderedFirstFrame() { frame = true }
            override fun onPlayerError(e: PlaybackException) {
                error = e.errorCodeName + " / " + (e.cause?.message ?: "").take(200)
                schedule(p, 1000L)
            }
        })
        schedule(p)
    }

    private fun schedule(p: Player, delay: Long = 12000L) {
        h.removeCallbacksAndMessages(null)
        if (delay > 1000L) { frame = false; error = "لا يوجد" }
        h.postDelayed({ report(p) }, delay)
    }

    private fun tracks(t: Tracks, type: Int): String {
        val out = StringBuilder()
        for (g in t.groups) {
            if (g.type != type) continue
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                out.append("\n ").append(f.sampleMimeType).append(" ").append(f.codecs ?: "")
                if (type == C.TRACK_TYPE_VIDEO) out.append(" ").append(f.width).append("x").append(f.height)
                out.append(if (g.isTrackSupported(i)) " مدعوم" else " غير مدعوم")
                if (g.isTrackSelected(i)) out.append(" (مختار)")
            }
        }
        return if (out.isEmpty()) " لا يوجد" else out.toString()
    }

    private fun report(p: Player) {
        val c = ctx ?: return
        val state = when (p.playbackState) {
            Player.STATE_IDLE -> "متوقف"
            Player.STATE_BUFFERING -> "تحميل"
            Player.STATE_READY -> "جاهز"
            else -> "انتهى"
        }
        val text = "الجهاز: " + Build.MODEL + " / Android " + Build.VERSION.RELEASE +
            "\nالحالة: " + state +
            "\nظهرت الصورة: " + (if (frame) "نعم" else "لا") +
            "\nالخطأ: " + error +
            "\nالفيديو:" + tracks(p.currentTracks, C.TRACK_TYPE_VIDEO) +
            "\nالصوت:" + tracks(p.currentTracks, C.TRACK_TYPE_AUDIO)
        try {
            dialog?.dismiss()
            dialog = AlertDialog.Builder(c).setTitle("تشخيص البث").setMessage(text)
                .setPositiveButton("إغلاق", null).show()
        } catch (e: Exception) {
            Toast.makeText(c.applicationContext, text, Toast.LENGTH_LONG).show()
        }
    }
}

package com.omiga.proplayer.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import android.view.KeyEvent
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.omiga.proplayer.R
import java.lang.ref.WeakReference
import java.util.Collections

/** OMIGA warm UI sounds: soft tick on D-pad focus, warm chime on screen and channel changes. */
object SoundHelper {
  private var pool: SoundPool? = null
  private var navId = 0
  private var transId = 0
  private val ready: MutableSet<Int> = Collections.synchronizedSet(HashSet<Int>())
  private var lastNav = 0L
  private var lastTrans = 0L
  private var attached: WeakReference<Player>? = null

  private val mediaListener = object : Player.Listener {
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { transition() }
  }

  fun init(context: Context) {
    if (pool != null) return
    try {
      val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
      val sp = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(attrs).build()
      sp.setOnLoadCompleteListener { _, id, status -> if (status == 0) ready.add(id) }
      val app = context.applicationContext
      navId = sp.load(app, R.raw.omiga_nav, 1)
      transId = sp.load(app, R.raw.omiga_transition, 1)
      pool = sp
    } catch (_: Throwable) {}
  }

  fun nav() {
    val now = SystemClock.uptimeMillis()
    if (now - lastNav < 80L) return
    lastNav = now
    play(navId, 0.32f)
  }

  fun transition() {
    val now = SystemClock.uptimeMillis()
    if (now - lastTrans < 600L) return
    lastTrans = now
    play(transId, 0.42f)
  }

  fun playClick() = nav()

  fun onKey(event: KeyEvent) {
    if (event.action != KeyEvent.ACTION_DOWN) return
    when (event.keyCode) {
      KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
      KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> nav()
    }
  }

  fun <T : Player> attach(player: T): T {
    if (attached?.get() !== player) {
      attached?.get()?.removeListener(mediaListener)
      player.addListener(mediaListener)
      attached = WeakReference<Player>(player)
    }
    return player
  }

  private fun play(id: Int, vol: Float) {
    if (id != 0 && ready.contains(id)) pool?.play(id, vol, vol, 1, 0, 1f)
  }
}

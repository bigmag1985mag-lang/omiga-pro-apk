package com.omiga.proplayer.ui

import android.content.Context
import android.view.KeyEvent
import androidx.media3.common.Player

/** Navigation and transition sounds are intentionally disabled throughout the app. */
object SoundHelper {
  fun init(context: Context) = Unit
  fun nav() = Unit
  fun transition() = Unit
  fun playClick() = Unit
  fun onKey(event: KeyEvent) = Unit
  fun <T : Player> attach(player: T): T = player
}

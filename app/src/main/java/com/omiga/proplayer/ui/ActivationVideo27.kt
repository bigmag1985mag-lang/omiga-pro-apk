package com.omiga.proplayer.ui

import android.graphics.drawable.ColorDrawable
import android.media.MediaPlayer
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.omiga.proplayer.R

// OMIGA PRO V2.7
// Silent local video background for ActivationActivity only.

internal fun installActivationVideo27(
    activity: ActivationActivity,
    panel: View
) {
    val host = activity.findViewById<View>(
        android.R.id.content
    ) as? FrameLayout ?: return

    host.post {
        if (activity.isFinishing ||
            activity.isDestroyed ||
            !panel.isAttachedToWindow
        ) return@post

        val originalBackground = panel.background
        val shade = ColorDrawable(0x48000000)

        val video = SurfaceView(activity).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = false
            importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        var player: MediaPlayer? = null
        var resumed = false
        var surfaceReady = false

        fun releaseVideo() {
            val old = player
            player = null

            if (panel.background === shade) {
                panel.background = originalBackground
            }

            try {
                old?.release()
            } catch (e: Exception) {
                Log.w("ActivationVideo27", "Release failed", e)
            }
        }

        fun startVideo() {
            if (!resumed ||
                !surfaceReady ||
                player != null ||
                activity.isFinishing ||
                activity.isDestroyed
            ) return

            try {
                val mp = MediaPlayer()
                player = mp

                mp.setDisplay(video.holder)

                val fd = activity.resources.openRawResourceFd(
                    R.raw.activation_loop_v27
                ) ?: error("Background resource unavailable")

                fd.use {
                    mp.setDataSource(
                        it.fileDescriptor,
                        it.startOffset,
                        it.length
                    )
                }

                mp.setOnErrorListener { current, what, extra ->
                    Log.w(
                        "ActivationVideo27",
                        "Playback error: $what / $extra"
                    )

                    if (current === player) {
                        releaseVideo()
                    }
                    true
                }

                // Keep the original background until the first frame.
                mp.setOnInfoListener { current, what, _ ->
                    if (current === player &&
                        resumed &&
                        what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START
                    ) {
                        panel.background = shade
                    }
                    false
                }

                mp.setOnPreparedListener { current ->
                    if (current === player &&
                        resumed &&
                        surfaceReady
                    ) {
                        try {
                            current.setVolume(0f, 0f)
                            current.isLooping = true

                            current.setVideoScalingMode(
                                MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
                            )

                            current.start()
                        } catch (e: Exception) {
                            Log.w("ActivationVideo27", "Start failed", e)
                            releaseVideo()
                        }
                    }
                }

                mp.prepareAsync()

            } catch (e: Exception) {
                Log.w("ActivationVideo27", "Prepare failed", e)
                releaseVideo()
            }
        }

        video.holder.addCallback(object : SurfaceHolder.Callback {

            override fun surfaceCreated(holder: SurfaceHolder) {
                surfaceReady = true
                startVideo()
            }

            override fun surfaceChanged(
                holder: SurfaceHolder,
                format: Int,
                width: Int,
                height: Int
            ) {
                startVideo()
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                surfaceReady = false
                releaseVideo()
            }
        })

        // Insert behind the existing activation interface.
        host.addView(
            video,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        activity.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        resumed = true
                        startVideo()
                    }

                    Lifecycle.Event.ON_PAUSE,
                    Lifecycle.Event.ON_STOP,
                    Lifecycle.Event.ON_DESTROY -> {
                        resumed = false
                        releaseVideo()
                    }

                    else -> Unit
                }
            }
        )
    }
}

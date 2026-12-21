package com.omiga.proplayer.ui

import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.omiga.proplayer.R

// OMIGA PRO V2.7 - Media3 ExoPlayer Seamless FullScreen Background
internal fun installActivationVideo27(
    activity: ActivationActivity,
    panel: View
) {
    val host = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return

    host.post {
        if (activity.isFinishing || activity.isDestroyed || !panel.isAttachedToWindow) return@post

        val shade = ColorDrawable(0x48000000)

        // حاوية عرض الفيديو ملء الشاشة بالكامل
        val playerView = PlayerView(activity).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            alpha = 0f // يبدأ مخفياً حتى جاهزية أول إطار لمنع أي وميض
        }

        var exoPlayer: ExoPlayer? = null

        fun releasePlayer() {
            try {
                exoPlayer?.stop()
                exoPlayer?.release()
            } catch (_: Exception) {}
            exoPlayer = null
        }

        fun initAndStart() {
            if (activity.isFinishing || activity.isDestroyed || exoPlayer != null) return

            try {
                val player = ExoPlayer.Builder(activity).build().apply {
                    volume = 0f // بدون صوت نهائياً
                    repeatMode = Player.REPEAT_MODE_ALL // تكرار لا نهائي حقيقي
                    playWhenReady = true

                    val rawUri = Uri.parse("android.resource://${activity.packageName}/${R.raw.activation_loop_v27}")
                    setMediaItem(MediaItem.fromUri(rawUri))
                    prepare()

                    addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() {
                            // عند بدء رسم أول إطار يظهر الفيديو وتطبق طبقة التعتيم
                            playerView.animate().alpha(1f).setDuration(250).start()
                            panel.background = shade
                        }
                    })
                }

                exoPlayer = player
                playerView.player = player

            } catch (_: Exception) {
                releasePlayer()
            }
        }

        // إضافة عرض الفيديو في أدنى طبقة خلف لوحة التفعيل
        host.addView(
            playerView,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // إدارة دورة الحياة: إيقاف وتشغيل وتحرير الذاكرة
        activity.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        if (exoPlayer == null) {
                            initAndStart()
                        } else {
                            exoPlayer?.play()
                        }
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        exoPlayer?.pause()
                    }
                    Lifecycle.Event.ON_DESTROY -> {
                        releasePlayer()
                    }
                    else -> Unit
                }
            }
        )

        initAndStart()
    }
}

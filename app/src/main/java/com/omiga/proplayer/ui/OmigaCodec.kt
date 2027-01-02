package com.omiga.proplayer.ui

import android.content.Context
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

object OmigaCodec {
    private val soft = MediaCodecSelector { mime, secure, tunnel ->
        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunnel)
        val rest = all.filter { !it.name.contains("amlogic", ignoreCase = true) }
        if (rest.isEmpty()) all else rest
    }
    fun factory(c: Context): RenderersFactory =
        DefaultRenderersFactory(c).setEnableDecoderFallback(true).setMediaCodecSelector(soft)
}

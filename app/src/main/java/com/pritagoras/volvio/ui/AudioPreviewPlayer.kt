package com.pritagoras.volvio.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import com.pritagoras.volvio.data.AudioMetadataHelper

class AudioPreviewPlayer(private val context: Context) {

    private var player: MediaPlayer? = null

    fun play(
        uriString: String?,
        onStarted: (usedFallback: Boolean) -> Unit,
        onCompleted: () -> Unit,
        onError: () -> Unit
    ) {
        stop()

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val customUri = uriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (customUri != null && startWithUri(customUri, attrs, onCompleted)) {
            onStarted(false)
            return
        }

        val fallbackUri = AudioMetadataHelper.getDefaultAlarmUri()
        if (fallbackUri != null && startWithUri(fallbackUri, attrs, onCompleted)) {
            onStarted(customUri != null)
            return
        }

        onError()
    }

    private fun startWithUri(
        uri: Uri,
        attributes: AudioAttributes,
        onCompleted: () -> Unit
    ): Boolean {
        return runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(context, uri)
                setOnCompletionListener {
                    stop()
                    onCompleted()
                }
                prepare()
                start()
            }
            player = mp
            true
        }.getOrElse {
            false
        }
    }

    fun stop() {
        player?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        player = null
    }
}

package dev.quietweather.ui.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import dev.quietweather.R
import kotlinx.coroutines.CompletableDeferred

internal class ConfirmationSound(context: Context) {
    val sample = CompletableDeferred<Int>()
    private val pool = try {
        SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
        ).build()
    } catch (_: RuntimeException) {
        null
    }

    init {
        pool?.setOnLoadCompleteListener { _, id, status -> sample.complete(if (status == 0) id else 0) }
        if (pool == null || pool.load(context, R.raw.feedback_confirm, 1) == 0) sample.complete(0)
    }

    fun play(id: Int) { pool?.play(id, 1f, 1f, 1, 0, 1f) }

    fun release() {
        sample.complete(0)
        pool?.setOnLoadCompleteListener(null)
        pool?.release()
    }
}

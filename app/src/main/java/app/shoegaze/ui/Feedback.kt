package app.shoegaze.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import app.shoegaze.R
import app.shoegaze.data.Settings

/** Two tiny, preloaded mechanical sounds. Dial ticks stay tactile only. */
object Feedback {
    var haptics = true
        private set
    private var player: SoundPool? = null
    private var audio: AudioManager? = null
    private var click = 0
    private var latch = 0
    private var last = 0L

    fun configure(context: Context, settings: Settings) {
        haptics = settings.haptics
        if (!settings.cues) {
            player?.release()
            player = null
        } else if (player == null) {
            audio = context.applicationContext.getSystemService(AudioManager::class.java)
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            player = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attrs).build().apply {
                click = load(context, R.raw.detent, 1)
                latch = load(context, R.raw.latch, 1)
            }
        }
    }

    fun play(confirm: Boolean = true) {
        val pool = player ?: return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - last < 80 || audio?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        last = now
        pool.play(if (confirm) latch else click, .34f, .34f, 1, 0, 1f)
    }
}

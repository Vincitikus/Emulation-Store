package com.vincitikus.emulationstore.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import com.vincitikus.emulationstore.feedback.Tones.Effect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Menu sounds, background music and vibration. Everything follows the user's settings, and the
 * sounds are generated on first use rather than shipped as files.
 */
class Feedback(private val context: Context, private val settings: SettingsRepository, private val scope: CoroutineScope) {
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private var pool: SoundPool? = null
    private val sounds = mutableMapOf<Effect, Int>()
    private var music: AudioTrack? = null
    private var foreground = false

    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    init {
        scope.launch {
            settings.settings.map { it.prefs.soundEffects }.distinctUntilChanged().collect { if (it) loadEffects() }
        }
        scope.launch {
            settings.settings.map { it.prefs.music to it.prefs.musicVolume }.distinctUntilChanged().collect { updateMusic() }
        }
    }

    fun play(effect: Effect) {
        val prefs = settings.current.prefs
        if (prefs.haptics && effect != Effect.Move) vibrate(if (effect == Effect.Error) 40 else 12)
        if (!prefs.soundEffects) return
        val id = sounds[effect] ?: return
        val volume = prefs.effectsVolume / 100f
        pool?.play(id, volume, volume, 1, 0, 1f)
    }

    /** Called when the app comes to the front or leaves it; music only plays in front. */
    fun setForeground(value: Boolean) {
        foreground = value
        scope.launch { updateMusic() }
    }

    private fun vibrate(millis: Long) {
        runCatching { vibrator?.vibrate(VibrationEffect.createOneShot(millis, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    private suspend fun loadEffects() {
        if (pool != null) return
        val dir = File(context.cacheDir, "tones").apply { mkdirs() }
        val files = withContext(Dispatchers.Default) {
            Effect.entries.associateWith { effect ->
                File(dir, "${effect.name.lowercase()}-v1.wav").also { if (!it.exists()) Tones.writeWav(it, Tones.effect(effect)) }
            }
        }
        val created = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build()
        files.forEach { (effect, file) -> sounds[effect] = created.load(file.path, 1) }
        pool = created
    }

    /**
     * The music is one buffer that the audio track repeats by itself, sample after sample. A media
     * player would stop and start again at the end of the file, which is heard as a gap and a click.
     */
    private suspend fun updateMusic() {
        val prefs = settings.current.prefs
        val shouldPlay = prefs.music && foreground
        if (!shouldPlay) {
            music?.let { runCatching { if (it.playState == AudioTrack.PLAYSTATE_PLAYING) it.pause() } }
            return
        }
        val player = music ?: run {
            val pcm = withContext(Dispatchers.Default) { Tones.ambientLoop() }
            runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(
                        AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Tones.SampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .build()
                    .apply {
                        write(pcm, 0, pcm.size)
                        setLoopPoints(0, pcm.size, -1)
                    }
            }.getOrNull()?.also { music = it } ?: return
        }
        val volume = prefs.musicVolume / 100f
        runCatching {
            player.setVolume(volume)
            if (player.playState != AudioTrack.PLAYSTATE_PLAYING) player.play()
        }
    }
}

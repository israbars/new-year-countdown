package com.newyear.countdown

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Build
import kotlin.random.Random

class MusicPlaylistManager(
    private val context: Context,
    private val onTrackChanged: (trackTitle: String, isMuted: Boolean) -> Unit,
    private val onAnthemFinished: () -> Unit = {}
) {

    data class Track(val resId: Int, val title: String)

    // Lively, varied live-orchestra, symphony & jazz holiday repertoire (15 tracks, shuffled on launch)
    private val playlist: List<Track> = listOf(
        Track(R.raw.track_sugar_plum_fairy, "Чайковский · Танец феи Драже"),
        Track(R.raw.track_waltz_of_the_flowers, "Чайковский · Вальс цветов"),
        Track(R.raw.track_vivaldi_winter_allegro, "Вивальди · Зима (Allegro)"),
        Track(R.raw.track_vivaldi_winter_largo, "Вивальди · Зима (Largo)"),
        Track(R.raw.track_blue_danube, "Штраус · На голубом Дунае"),
        Track(R.raw.track_carol_of_the_bells, "Леонтович · Щедрик (Carol of the Bells)"),
        Track(R.raw.track_jingle_bells, "Jingle Bells (Live Band)"),
        Track(R.raw.track_deck_the_halls, "Deck the Halls (Concert Band)"),
        Track(R.raw.track_we_wish_you, "We Wish You a Merry Christmas"),
        Track(R.raw.track_auld_lang_syne, "Auld Lang Syne (Big Band Jazz)"),
        Track(R.raw.track_christmas_overture, "A Christmas Overture"),
        Track(R.raw.track_o_tannenbaum, "O Tannenbaum · Ёлочка"),
        Track(R.raw.track_joy_to_the_world, "Joy to the World (Live Band)"),
        Track(R.raw.track_ring_the_bells, "Ring the Bells (Live Band)"),
        Track(R.raw.track_silent_night, "Silent Night (Concert Band)")
    ).shuffled()

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null

    private var mediaPlayer: MediaPlayer? = null
    private var preloadedSpecialPlayer: MediaPlayer? = null
    private var preloadedSpecialResId: Int? = null
    private var currentIndex = 0
    private var currentPhase: CountdownPhase = CountdownPhase.NORMAL
    private var playingSpecialResId: Int? = null

    // Parallel SoundPool for subtle, atmospheric firework sounds beneath the anthem
    private var soundPool: SoundPool? = null
    private var sfxBoomId: Int = 0
    private var sfxCrackleId: Int = 0
    private var lastFireworkSfxMs: Long = 0L

    var isMuted: Boolean = false
        private set

    init {
        initFireworkSfx()
    }

    private fun initFireworkSfx() {
        try {
            val pool = SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(buildAudioAttributes())
                .build()
            sfxBoomId = pool.load(context, R.raw.sfx_firework_boom, 1)
            sfxCrackleId = pool.load(context, R.raw.sfx_firework_crackle, 1)
            soundPool = pool
        } catch (_: Exception) {
            soundPool = null
        }
    }

    private fun currentMusicVolume(): Float =
        (AppSettings.musicVolumePercent / 100f).coerceIn(0f, 1f)

    fun applyMusicVolumeFromSettings() {
        val vol = currentMusicVolume()
        if (vol <= 0.001f) {
            if (!isMuted) {
                isMuted = true
                pause()
            }
        } else {
            if (isMuted) {
                isMuted = false
                startOrResume()
            }
            val effectiveVol = if (currentPhase == CountdownPhase.NORMAL) vol else maxOf(vol, 0.85f)
            setVolumeSafe(effectiveVol)
        }
    }

    /**
     * Plays a gentle, stereo-panned distant firework burst sound without
     * overpowering the national anthem or holiday music.
     */
    fun playFireworkSfx(panNorm: Float, isCrackle: Boolean, isLarge: Boolean) {
        if (isMuted) return
        val sfxSettingVol = (AppSettings.fireworksVolumePercent / 100f).coerceIn(0f, 1f)
        if (sfxSettingVol <= 0.001f) return
        val pool = soundPool ?: return
        val soundId = if (isCrackle && sfxCrackleId != 0) sfxCrackleId else sfxBoomId
        if (soundId == 0) return

        // Throttle bursts slightly so rapid multi-salvos sound crisp, not muddy
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastFireworkSfxMs < 240L) return
        lastFireworkSfxMs = now

        val baseVol = sfxSettingVol * (if (isLarge) 1.05f else 0.78f)
        val p = panNorm.coerceIn(0.15f, 0.85f)
        val leftVol = (baseVol * (1.15f - p * 0.55f)).coerceIn(0f, 1f)
        val rightVol = (baseVol * (0.60f + p * 0.55f)).coerceIn(0f, 1f)
        val rate = 0.90f + Random.nextFloat() * 0.22f
        try {
            pool.play(soundId, leftVol, rightVol, 1, 0, rate)
        } catch (_: Exception) {
        }
    }

    fun preloadForPhase(upcomingPhase: CountdownPhase) {
        val targetRes = when (upcomingPhase) {
            CountdownPhase.FINAL_MINUTE, CountdownPhase.CHIMES -> R.raw.kremlin_final_minute
            CountdownPhase.CELEBRATION -> R.raw.anthem_israel
            else -> return
        }
        if (preloadedSpecialResId == targetRes && preloadedSpecialPlayer != null) return
        releasePreloaded()
        try {
            val mp = MediaPlayer.create(context, targetRes) ?: return
            mp.setAudioAttributes(buildAudioAttributes())
            mp.setVolume(1.0f, 1.0f)
            preloadedSpecialPlayer = mp
            preloadedSpecialResId = targetRes
        } catch (_: Exception) {
            releasePreloaded()
        }
    }

    private fun releasePreloaded() {
        try {
            preloadedSpecialPlayer?.release()
        } catch (_: Exception) {
        }
        preloadedSpecialPlayer = null
        preloadedSpecialResId = null
    }

    val currentTrackTitle: String
        get() = when (playingSpecialResId) {
            R.raw.kremlin_final_minute -> "Бой курантов"
            R.raw.anthem_israel -> "Гимн Израиля (התקווה)"
            R.raw.celebration_party -> "Всё будет хорошо!"
            else -> playlist[currentIndex].title
        }

    fun onPhaseChanged(
        newPhase: CountdownPhase,
        remainingMillis: Long,
        forceResync: Boolean = false
    ) {
        if (!forceResync && newPhase == currentPhase) return

        val oldPhase = currentPhase
        currentPhase = newPhase

        when (newPhase) {
            CountdownPhase.NORMAL -> {
                val vol = currentMusicVolume()
                if (playingSpecialResId != null || oldPhase != CountdownPhase.NORMAL || forceResync) {
                    playingSpecialResId = null
                    if (!isMuted && vol > 0.001f) {
                        playPlaylistTrack(currentIndex, volume = vol, notify = false)
                    } else {
                        releasePlayer()
                    }
                } else {
                    setVolumeSafe(vol)
                }
            }

            CountdownPhase.FINAL_MINUTE,
            CountdownPhase.CHIMES -> {
                val alreadyPlayingChimes = playingSpecialResId == R.raw.kremlin_final_minute &&
                    mediaPlayer != null
                if (!alreadyPlayingChimes || forceResync) {
                    val seekMs = (60_000L - remainingMillis).coerceIn(0L, 59_500L).toInt()
                    playSpecialTrack(
                        resId = R.raw.kremlin_final_minute,
                        volume = 1.0f,
                        seekMs = seekMs,
                        continueWithPlaylist = false
                    )
                }
            }

            CountdownPhase.CELEBRATION -> {
                playSpecialTrack(
                    resId = R.raw.anthem_israel,
                    volume = 1.0f,
                    seekMs = 0,
                    continueWithPlaylist = true
                )
            }
        }
    }

    /**
     * Immediately plays the upbeat post-anthem party track ("Всё будет хорошо!")
     * and then smoothly continues into the shuffled holiday playlist.
     */
    fun playCelebrationPartyTrack() {
        currentPhase = CountdownPhase.CELEBRATION
        if (isMuted) {
            isMuted = false
        }
        val vol = maxOf(currentMusicVolume(), 0.90f)
        playSpecialTrack(
            resId = R.raw.celebration_party,
            volume = vol,
            seekMs = 0,
            continueWithPlaylist = true
        )
        onTrackChanged(currentTrackTitle, isMuted)
    }

    fun startOrResume() {
        if (isMuted) return
        requestAudioFocus()
        val liveState = NewYearCountdownCalculator.calculate()
        if (liveState.phase == CountdownPhase.FINAL_MINUTE || liveState.phase == CountdownPhase.CHIMES) {
            // Always resync chimes to the exact live millisecond when resuming or unmuting
            val player = mediaPlayer
            if (player != null && playingSpecialResId == R.raw.kremlin_final_minute) {
                try {
                    val seekMs = (60_000L - liveState.remainingMillis).coerceIn(0L, 59_500L).toInt()
                    if (seekMs > 250) player.seekTo(seekMs)
                    if (!player.isPlaying) player.start()
                    return
                } catch (_: IllegalStateException) {
                }
            }
            currentPhase = liveState.phase
            startForCurrentPhase()
            return
        }

        val player = mediaPlayer
        if (player != null) {
            try {
                if (!player.isPlaying) {
                    player.start()
                }
            } catch (_: IllegalStateException) {
                startForCurrentPhase()
            }
        } else {
            startForCurrentPhase()
        }
    }

    private fun startForCurrentPhase() {
        val liveState = NewYearCountdownCalculator.calculate()
        currentPhase = liveState.phase
        when (currentPhase) {
            CountdownPhase.FINAL_MINUTE,
            CountdownPhase.CHIMES -> {
                val seekMs = (60_000L - liveState.remainingMillis).coerceIn(0L, 59_500L).toInt()
                playSpecialTrack(
                    R.raw.kremlin_final_minute, 1.0f, seekMs, continueWithPlaylist = false
                )
            }
            CountdownPhase.CELEBRATION -> playSpecialTrack(
                R.raw.anthem_israel, 1.0f, 0, continueWithPlaylist = true
            )
            CountdownPhase.NORMAL -> playPlaylistTrack(
                currentIndex, volume = currentMusicVolume(), notify = false
            )
        }
    }

    fun pause() {
        try {
            mediaPlayer?.let { if (it.isPlaying) it.pause() }
        } catch (_: IllegalStateException) {
        }
        abandonAudioFocus()
    }

    fun toggleMute(): Boolean {
        isMuted = !isMuted
        if (isMuted) {
            pause()
        } else {
            startOrResume()
        }
        onTrackChanged(currentTrackTitle, isMuted)
        return isMuted
    }

    fun nextTrack() {
        currentIndex = (currentIndex + 1) % playlist.size
        playingSpecialResId = null
        if (isMuted) {
            isMuted = false
        }
        val vol = currentMusicVolume().let { if (it <= 0.001f) 0.80f else it }
        playPlaylistTrack(currentIndex, volume = vol, notify = true)
    }

    fun previousTrack() {
        currentIndex = (currentIndex - 1 + playlist.size) % playlist.size
        playingSpecialResId = null
        if (isMuted) {
            isMuted = false
        }
        val vol = currentMusicVolume().let { if (it <= 0.001f) 0.80f else it }
        playPlaylistTrack(currentIndex, volume = vol, notify = true)
    }

    private fun setVolumeSafe(volume: Float) {
        try {
            mediaPlayer?.setVolume(volume, volume)
        } catch (_: IllegalStateException) {
        }
    }

    private fun buildAudioAttributes(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

    @Suppress("DEPRECATION")
    private fun requestAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(buildAudioAttributes())
                    .setWillPauseWhenDucked(false)
                    .build()
                focusRequest = req
                am.requestAudioFocus(req)
            } else {
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
    }

    private fun playSpecialTrack(
        resId: Int,
        volume: Float,
        seekMs: Int,
        continueWithPlaylist: Boolean
    ) {
        releasePlayer()
        playingSpecialResId = resId
        if (isMuted) return
        requestAudioFocus()

        try {
            val mp = if (preloadedSpecialResId == resId && preloadedSpecialPlayer != null) {
                val ready = preloadedSpecialPlayer!!
                preloadedSpecialPlayer = null
                preloadedSpecialResId = null
                ready
            } else {
                MediaPlayer.create(context, resId)?.also {
                    it.setAudioAttributes(buildAudioAttributes())
                } ?: return
            }
            mp.setVolume(volume, volume)
            mp.setOnCompletionListener {
                val finishedResId = playingSpecialResId
                playingSpecialResId = null
                if (finishedResId == R.raw.anthem_israel && currentPhase == CountdownPhase.CELEBRATION) {
                    // Right after the Israeli anthem ends: switch scene to live fireplace & start party track!
                    onAnthemFinished()
                    if (!isMuted) {
                        val partyVol = maxOf(currentMusicVolume(), 0.90f)
                        playSpecialTrack(
                            resId = R.raw.celebration_party,
                            volume = partyVol,
                            seekMs = 0,
                            continueWithPlaylist = true
                        )
                        onTrackChanged(currentTrackTitle, isMuted)
                    }
                } else if (continueWithPlaylist && !isMuted) {
                    playPlaylistTrack(currentIndex, volume = currentMusicVolume(), notify = false)
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                releasePlayer()
                true
            }
            // Skip seekTo when starting cleanly at 23:59:00 (0..250ms) to avoid OGG granule seek latency
            if (seekMs > 250) {
                mp.seekTo(seekMs)
            }
            mp.start()
            mediaPlayer = mp
        } catch (_: Exception) {
        }
    }

    private fun playPlaylistTrack(index: Int, volume: Float, notify: Boolean) {
        releasePlayer()
        playingSpecialResId = null
        val track = playlist[index]
        if (isMuted) {
            if (notify) onTrackChanged(track.title, true)
            return
        }
        requestAudioFocus()

        try {
            val mp = MediaPlayer.create(context, track.resId) ?: return
            mp.setAudioAttributes(buildAudioAttributes())
            mp.setVolume(volume, volume)
            mp.setOnCompletionListener {
                currentIndex = (currentIndex + 1) % playlist.size
                if (!isMuted && (currentPhase == CountdownPhase.NORMAL || currentPhase == CountdownPhase.CELEBRATION)) {
                    playPlaylistTrack(currentIndex, volume = currentMusicVolume(), notify = false)
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                releasePlayer()
                true
            }
            mp.start()
            mediaPlayer = mp
            if (notify) {
                onTrackChanged(track.title, isMuted)
            }
        } catch (_: Exception) {
        }
    }

    private fun releasePlayer() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    fun release() {
        releasePlayer()
        releasePreloaded()
        try {
            soundPool?.release()
        } catch (_: Exception) {
        }
        soundPool = null
        abandonAudioFocus()
    }
}

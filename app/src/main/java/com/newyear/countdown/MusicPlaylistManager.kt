package com.newyear.countdown

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build

class MusicPlaylistManager(
    private val context: Context,
    private val onTrackChanged: (trackTitle: String, isMuted: Boolean) -> Unit
) {

    data class Track(val resId: Int, val title: String)

    private val playlist = listOf(
        Track(R.raw.track_jingle_bells, "Jingle Bells"),
        Track(R.raw.track_yolochka, "В лесу родилась ёлочка"),
        Track(R.raw.track_we_wish_you, "We Wish You a Merry Christmas"),
        Track(R.raw.track_silent_night, "Silent Night")
    )

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null

    private var mediaPlayer: MediaPlayer? = null
    private var currentIndex = 0
    private var currentPhase: CountdownPhase = CountdownPhase.NORMAL
    private var playingSpecialResId: Int? = null
    private var lastRemainingMillis: Long = 0L

    var isMuted: Boolean = false
        private set

    val currentTrackTitle: String
        get() = when (playingSpecialResId) {
            R.raw.kremlin_final_minute -> "Кремлёвские куранты"
            R.raw.track_celebration_fanfare -> "Торжественная новогодняя музыка"
            else -> playlist[currentIndex].title
        }

    fun onPhaseChanged(
        newPhase: CountdownPhase,
        remainingMillis: Long,
        forceResync: Boolean = false
    ) {
        lastRemainingMillis = remainingMillis
        if (!forceResync && newPhase == currentPhase) return

        val oldPhase = currentPhase
        currentPhase = newPhase

        when (newPhase) {
            CountdownPhase.NORMAL -> {
                if (playingSpecialResId != null || oldPhase != CountdownPhase.NORMAL || forceResync) {
                    playingSpecialResId = null
                    if (!isMuted) {
                        playPlaylistTrack(currentIndex, volume = 0.85f, notify = false)
                    } else {
                        releasePlayer()
                    }
                } else {
                    setVolumeSafe(0.85f)
                }
            }

            CountdownPhase.FINAL_MINUTE,
            CountdownPhase.CHIMES -> {
                // Continuous 61.5s Kremlin Spasskaya Tower track (ticking -> 4-quarter melody -> 12 strokes).
                // When transitioning seamlessly FINAL_MINUTE -> CHIMES without forceResync, keep playing uninterrupted!
                val alreadyPlayingKremlin = playingSpecialResId == R.raw.kremlin_final_minute &&
                    mediaPlayer != null
                if (!alreadyPlayingKremlin || forceResync) {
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
                    resId = R.raw.track_celebration_fanfare,
                    volume = 1.0f,
                    seekMs = 0,
                    continueWithPlaylist = true
                )
            }
        }
    }

    fun startOrResume() {
        if (isMuted) return
        requestAudioFocus()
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
        when (currentPhase) {
            CountdownPhase.FINAL_MINUTE,
            CountdownPhase.CHIMES -> {
                val seekMs = (60_000L - lastRemainingMillis).coerceIn(0L, 59_500L).toInt()
                playSpecialTrack(
                    R.raw.kremlin_final_minute, 1.0f, seekMs, continueWithPlaylist = false
                )
            }
            CountdownPhase.CELEBRATION -> playSpecialTrack(
                R.raw.track_celebration_fanfare, 1.0f, 0, continueWithPlaylist = true
            )
            CountdownPhase.NORMAL -> playPlaylistTrack(
                currentIndex, volume = 0.85f, notify = false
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
        playPlaylistTrack(currentIndex, volume = 0.85f, notify = true)
    }

    fun previousTrack() {
        currentIndex = (currentIndex - 1 + playlist.size) % playlist.size
        playingSpecialResId = null
        if (isMuted) {
            isMuted = false
        }
        playPlaylistTrack(currentIndex, volume = 0.85f, notify = true)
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
            val mp = MediaPlayer.create(context, resId) ?: return
            mp.setAudioAttributes(buildAudioAttributes())
            mp.setVolume(volume, volume)
            mp.setOnCompletionListener {
                playingSpecialResId = null
                if (continueWithPlaylist && !isMuted) {
                    playPlaylistTrack(currentIndex, volume = 0.85f, notify = false)
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                releasePlayer()
                true
            }
            if (seekMs > 0) {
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
                    playPlaylistTrack(currentIndex, volume = 0.85f, notify = false)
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
        abandonAudioFocus()
    }
}

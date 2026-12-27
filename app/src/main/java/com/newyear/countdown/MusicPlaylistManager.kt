package com.newyear.countdown

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer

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

    private var mediaPlayer: MediaPlayer? = null
    private var currentIndex = 0
    private var currentPhase: CountdownPhase = CountdownPhase.NORMAL
    private var playingSpecialResId: Int? = null

    var isMuted: Boolean = false
        private set

    val currentTrackTitle: String
        get() = when (playingSpecialResId) {
            R.raw.chimes_12_strokes -> "Бой курантов"
            R.raw.track_celebration_fanfare -> "Торжественная новогодняя музыка"
            else -> playlist[currentIndex].title
        }

    fun onPhaseChanged(newPhase: CountdownPhase, remainingMillis: Long) {
        if (newPhase == currentPhase) return
        val oldPhase = currentPhase
        currentPhase = newPhase

        when (newPhase) {
            CountdownPhase.NORMAL -> {
                if (playingSpecialResId != null || oldPhase != CountdownPhase.NORMAL) {
                    playingSpecialResId = null
                    if (!isMuted) {
                        playPlaylistTrack(currentIndex, volume = 0.65f, notify = false)
                    } else {
                        releasePlayer()
                    }
                } else {
                    setVolumeSafe(0.65f)
                }
            }

            CountdownPhase.FINAL_MINUTE -> {
                // Softly lower background music to create solemn TV Eve anticipation
                if (playingSpecialResId != null) {
                    playingSpecialResId = null
                    if (!isMuted) {
                        playPlaylistTrack(currentIndex, volume = 0.22f, notify = false)
                    }
                } else {
                    setVolumeSafe(0.22f)
                }
            }

            CountdownPhase.CHIMES -> {
                // Start 12 Kremlin-style tower bell strokes synced to the final 12 seconds
                val seekMs = (12_000L - remainingMillis).coerceIn(0L, 11_200L).toInt()
                playSpecialTrack(
                    resId = R.raw.chimes_12_strokes,
                    volume = 0.95f,
                    seekMs = seekMs,
                    continueWithPlaylist = false
                )
            }

            CountdownPhase.CELEBRATION -> {
                // Midnight! Play triumphant New Year celebration fanfare, then joyful playlist
                playSpecialTrack(
                    resId = R.raw.track_celebration_fanfare,
                    volume = 0.90f,
                    seekMs = 0,
                    continueWithPlaylist = true
                )
            }
        }
    }

    fun startOrResume() {
        if (isMuted) return
        val player = mediaPlayer
        if (player != null) {
            try {
                if (!player.isPlaying) {
                    player.start()
                }
            } catch (_: IllegalStateException) {
                playPlaylistTrack(currentIndex, volume = volumeForCurrentPhase(), notify = false)
            }
        } else {
            when (currentPhase) {
                CountdownPhase.CHIMES -> playSpecialTrack(
                    R.raw.chimes_12_strokes, 0.95f, 0, continueWithPlaylist = false
                )
                CountdownPhase.CELEBRATION -> playSpecialTrack(
                    R.raw.track_celebration_fanfare, 0.90f, 0, continueWithPlaylist = true
                )
                else -> playPlaylistTrack(
                    currentIndex, volume = volumeForCurrentPhase(), notify = false
                )
            }
        }
    }

    fun pause() {
        try {
            mediaPlayer?.let { if (it.isPlaying) it.pause() }
        } catch (_: IllegalStateException) {
        }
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
        playPlaylistTrack(currentIndex, volume = volumeForCurrentPhase(), notify = true)
    }

    fun previousTrack() {
        currentIndex = (currentIndex - 1 + playlist.size) % playlist.size
        playingSpecialResId = null
        if (isMuted) {
            isMuted = false
        }
        playPlaylistTrack(currentIndex, volume = volumeForCurrentPhase(), notify = true)
    }

    private fun volumeForCurrentPhase(): Float = when (currentPhase) {
        CountdownPhase.FINAL_MINUTE -> 0.22f
        CountdownPhase.CHIMES -> 0.95f
        CountdownPhase.CELEBRATION -> 0.85f
        CountdownPhase.NORMAL -> 0.65f
    }

    private fun setVolumeSafe(volume: Float) {
        try {
            mediaPlayer?.setVolume(volume, volume)
        } catch (_: IllegalStateException) {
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

        try {
            val afd = context.resources.openRawResourceFd(resId) ?: return
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                setVolume(volume, volume)
                setOnCompletionListener {
                    playingSpecialResId = null
                    if (continueWithPlaylist && !isMuted) {
                        playPlaylistTrack(currentIndex, volume = 0.70f, notify = false)
                    }
                }
                prepare()
                if (seekMs > 0) {
                    seekTo(seekMs)
                }
                start()
            }
            mediaPlayer = mp
        } catch (_: Exception) {
        }
    }

    private fun playPlaylistTrack(index: Int, volume: Float, notify: Boolean) {
        releasePlayer()
        playingSpecialResId = null
        val track = playlist[index]
        try {
            val afd = context.resources.openRawResourceFd(track.resId) ?: return
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                setVolume(volume, volume)
                setOnCompletionListener {
                    currentIndex = (currentIndex + 1) % playlist.size
                    if (!isMuted && currentPhase != CountdownPhase.CHIMES) {
                        playPlaylistTrack(currentIndex, volume = volumeForCurrentPhase(), notify = false)
                    }
                }
                prepare()
                if (!isMuted) {
                    start()
                }
            }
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
    }
}

package com.newyear.countdown

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.view.View

/**
 * Hardware-accelerated looping HD Christmas fireplace video background on a TextureView
 * with automatic CenterCrop scaling for both 16:9 Android TV and 9:16 portrait smartphones.
 */
class FireplaceVideoController(
    private val context: Context,
    private val textureView: TextureView,
    private val onRenderingChanged: (Boolean) -> Unit
) : TextureView.SurfaceTextureListener {

    private var mediaPlayer: MediaPlayer? = null
    private var videoSurface: Surface? = null
    private var isPrepared = false
    private var isRenderingFrame = false
    private var shouldBeActive = false
    private var isActivityResumed = false
    private var videoWidth = 1280
    private var videoHeight = 720

    init {
        textureView.surfaceTextureListener = this
        textureView.alpha = 0f
        textureView.visibility = View.GONE
    }

    fun setActive(active: Boolean) {
        if (shouldBeActive == active) return
        shouldBeActive = active

        if (active) {
            textureView.visibility = View.VISIBLE
            textureView.animate().cancel()
            textureView.animate().alpha(1f).setDuration(800L).start()
            if (textureView.isAvailable) {
                prepareAndPlayIfNeeded(textureView.surfaceTexture)
            }
        } else {
            isRenderingFrame = false
            onRenderingChanged(false)
            pausePlayer()
            textureView.animate().cancel()
            textureView.animate()
                .alpha(0f)
                .setDuration(650L)
                .withEndAction {
                    if (!shouldBeActive) {
                        textureView.visibility = View.GONE
                    }
                }
                .start()
        }
    }

    fun onResume() {
        isActivityResumed = true
        if (shouldBeActive && textureView.isAvailable) {
            prepareAndPlayIfNeeded(textureView.surfaceTexture)
        }
    }

    fun onPause() {
        isActivityResumed = false
        pausePlayer()
    }

    fun release() {
        shouldBeActive = false
        isRenderingFrame = false
        releasePlayer()
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        applyCenterCropTransform(width, height)
        if (shouldBeActive && isActivityResumed) {
            prepareAndPlayIfNeeded(surface)
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        applyCenterCropTransform(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        isRenderingFrame = false
        onRenderingChanged(false)
        releasePlayer()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        if (shouldBeActive && !isRenderingFrame) {
            isRenderingFrame = true
            onRenderingChanged(true)
        }
    }

    private fun prepareAndPlayIfNeeded(surfaceTexture: SurfaceTexture?) {
        if (surfaceTexture == null || !isActivityResumed || !shouldBeActive) return
        val existing = mediaPlayer
        if (existing != null) {
            if (isPrepared) {
                try {
                    if (!existing.isPlaying) existing.start()
                } catch (_: IllegalStateException) {
                    releasePlayer()
                    prepareAndPlayIfNeeded(surfaceTexture)
                }
            }
            return
        }

        try {
            val afd = context.resources.openRawResourceFd(R.raw.bg_fireplace_video) ?: return
            val mp = MediaPlayer()
            val surf = Surface(surfaceTexture)
            videoSurface = surf
            mp.setSurface(surf)
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnVideoSizeChangedListener { _, vw, vh ->
                if (vw > 0 && vh > 0) {
                    videoWidth = vw
                    videoHeight = vh
                    applyCenterCropTransform(textureView.width, textureView.height)
                }
            }
            mp.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && shouldBeActive) {
                    isRenderingFrame = true
                    onRenderingChanged(true)
                }
                false
            }
            mp.setOnPreparedListener { ready ->
                isPrepared = true
                applyCenterCropTransform(textureView.width, textureView.height)
                if (shouldBeActive && isActivityResumed) {
                    try {
                        ready.start()
                    } catch (_: IllegalStateException) {
                    }
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                isRenderingFrame = false
                onRenderingChanged(false)
                releasePlayer()
                true
            }
            mediaPlayer = mp
            mp.prepareAsync()
        } catch (_: Exception) {
            releasePlayer()
        }
    }

    private fun pausePlayer() {
        try {
            mediaPlayer?.let { if (it.isPlaying) it.pause() }
        } catch (_: IllegalStateException) {
        }
    }

    private fun releasePlayer() {
        isPrepared = false
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        try {
            videoSurface?.release()
        } catch (_: Exception) {
        }
        videoSurface = null
    }

    private fun applyCenterCropTransform(viewW: Int, viewH: Int) {
        if (viewW <= 0 || viewH <= 0 || videoWidth <= 0 || videoHeight <= 0) return
        val vw = viewW.toFloat()
        val vh = viewH.toFloat()
        val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
        val viewAspect = vw / vh

        val scaleX: Float
        val scaleY: Float
        if (viewAspect > videoAspect) {
            // View is wider than video -> match width, crop top/bottom
            scaleX = 1f
            scaleY = viewAspect / videoAspect
        } else {
            // View is taller than video (portrait phone) -> match height, crop left/right cleanly on hearth center
            scaleX = videoAspect / viewAspect
            scaleY = 1f
        }

        val matrix = Matrix()
        matrix.setScale(scaleX, scaleY, vw * 0.5f, vh * 0.5f)
        textureView.setTransform(matrix)
    }
}

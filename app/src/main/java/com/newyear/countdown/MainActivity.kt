package com.newyear.countdown

import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var sceneView: NewYearSceneView
    private lateinit var controlsContainer: LinearLayout
    private lateinit var btnMute: Button
    private lateinit var btnNext: Button
    private lateinit var btnFireworks: Button
    private lateinit var btnSettings: Button
    private lateinit var statusPill: TextView

    private lateinit var settingsOverlay: FrameLayout
    private lateinit var settingsNowPlaying: TextView
    private lateinit var btnTestFinalMinute: Button
    private lateinit var btnTestChimes: Button
    private lateinit var btnTestMidnight: Button
    private lateinit var btnStopTest: Button
    private lateinit var btnCloseSettings: Button

    private lateinit var musicManager: MusicPlaylistManager
    private val uiHandler = Handler(Looper.getMainLooper())

    private var controlsVisible = true

    private val hideControlsRunnable = Runnable {
        hideControls()
    }

    private val hideStatusRunnable = Runnable {
        statusPill.animate()
            .alpha(0f)
            .setDuration(450L)
            .withEndAction { statusPill.visibility = View.GONE }
            .start()
    }

    private val isSettingsOpen: Boolean
        get() = settingsOverlay.visibility == View.VISIBLE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ensure hardware volume buttons on phone & TV remote always control media volume
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveFullscreen()

        setContentView(R.layout.activity_main)

        sceneView = findViewById(R.id.newYearSceneView)
        controlsContainer = findViewById(R.id.controlsContainer)
        btnMute = findViewById(R.id.btnMute)
        btnNext = findViewById(R.id.btnNext)
        btnFireworks = findViewById(R.id.btnFireworks)
        btnSettings = findViewById(R.id.btnSettings)
        statusPill = findViewById(R.id.statusPill)

        settingsOverlay = findViewById(R.id.settingsOverlay)
        settingsNowPlaying = findViewById(R.id.settingsNowPlaying)
        btnTestFinalMinute = findViewById(R.id.btnTestFinalMinute)
        btnTestChimes = findViewById(R.id.btnTestChimes)
        btnTestMidnight = findViewById(R.id.btnTestMidnight)
        btnStopTest = findViewById(R.id.btnStopTest)
        btnCloseSettings = findViewById(R.id.btnCloseSettings)

        musicManager = MusicPlaylistManager(this) { title, muted ->
            updateMuteButton(muted)
            val text = if (muted) {
                getString(R.string.status_music_off)
            } else {
                getString(R.string.status_now_playing, title)
            }
            showStatus(text)
        }

        sceneView.onPhaseChanged = { phase, remainingMillis, forceResync ->
            musicManager.onPhaseChanged(phase, remainingMillis, forceResync)
        }

        btnMute.setOnClickListener {
            showControls(requestFocus = false)
            musicManager.toggleMute()
        }

        btnNext.setOnClickListener {
            showControls(requestFocus = false)
            musicManager.nextTrack()
        }

        btnFireworks.setOnClickListener {
            showControls(requestFocus = false)
            toggleFireworksPreview()
        }

        btnSettings.setOnClickListener {
            openSettings()
        }

        // Tapping the background toggles the bottom bar cleanly
        sceneView.setOnClickListener {
            if (controlsVisible) {
                hideControls()
            } else {
                showControls(requestFocus = false)
            }
        }

        // Keep control bar alive while moving D-Pad focus across its buttons
        val focusWatcher = View.OnFocusChangeListener { _, hasFocus ->
            if (hasFocus && controlsVisible) {
                scheduleAutoHideControls()
            }
        }
        btnMute.onFocusChangeListener = focusWatcher
        btnNext.onFocusChangeListener = focusWatcher
        btnFireworks.onFocusChangeListener = focusWatcher
        btnSettings.onFocusChangeListener = focusWatcher

        settingsOverlay.setOnClickListener { closeSettings() }
        btnCloseSettings.setOnClickListener { closeSettings() }

        btnTestFinalMinute.setOnClickListener { startTest(secondsBeforeMidnight = 60) }
        btnTestChimes.setOnClickListener { startTest(secondsBeforeMidnight = 42) }
        btnTestMidnight.setOnClickListener { startTest(secondsBeforeMidnight = 10) }
        btnStopTest.setOnClickListener { stopTest() }

        updateMuteButton(musicManager.isMuted)
        showControls(requestFocus = true)
    }

    private fun showControls(requestFocus: Boolean) {
        uiHandler.removeCallbacks(hideControlsRunnable)
        controlsVisible = true
        controlsContainer.visibility = View.VISIBLE
        controlsContainer.animate().alpha(1f).setDuration(200L).start()
        if (requestFocus) {
            btnMute.post { btnMute.requestFocus() }
        }
        scheduleAutoHideControls()
    }

    private fun hideControls() {
        uiHandler.removeCallbacks(hideControlsRunnable)
        controlsVisible = false
        controlsContainer.animate()
            .alpha(0f)
            .setDuration(450L)
            .withEndAction {
                if (!controlsVisible) {
                    controlsContainer.visibility = View.INVISIBLE
                }
            }
            .start()
    }

    private fun scheduleAutoHideControls() {
        uiHandler.removeCallbacks(hideControlsRunnable)
        uiHandler.postDelayed(hideControlsRunnable, 7000L)
    }

    private fun openSettings() {
        uiHandler.removeCallbacks(hideControlsRunnable)
        btnStopTest.visibility = if (NewYearCountdownCalculator.isTestModeActive) {
            View.VISIBLE
        } else {
            View.GONE
        }
        settingsNowPlaying.text = if (musicManager.isMuted) {
            getString(R.string.status_music_off)
        } else {
            getString(R.string.settings_now_playing, musicManager.currentTrackTitle)
        }
        settingsOverlay.visibility = View.VISIBLE
        btnTestFinalMinute.post { btnTestFinalMinute.requestFocus() }
    }

    private fun closeSettings() {
        settingsOverlay.visibility = View.GONE
        showControls(requestFocus = true)
    }

    private fun startTest(secondsBeforeMidnight: Int) {
        if (musicManager.isMuted) {
            musicManager.toggleMute()
        }
        NewYearCountdownCalculator.startTestSimulation(secondsBeforeMidnight)
        settingsOverlay.visibility = View.GONE
        hideControls()
        sceneView.forceRefreshState(forceAudioResync = true)
        showStatus(getString(R.string.status_test_started))
    }

    private fun stopTest() {
        NewYearCountdownCalculator.stopTestSimulation()
        settingsOverlay.visibility = View.GONE
        showControls(requestFocus = true)
        sceneView.forceRefreshState(forceAudioResync = true)
        showStatus(getString(R.string.status_test_stopped))
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
        musicManager.startOrResume()
    }

    override fun onPause() {
        super.onPause()
        musicManager.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacks(hideControlsRunnable)
        uiHandler.removeCallbacks(hideStatusRunnable)
        musicManager.release()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveFullscreen()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Handle Back cleanly across all states
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (isSettingsOpen) {
                closeSettings()
                return true
            }
            if (NewYearCountdownCalculator.isTestModeActive) {
                stopTest()
                return true
            }
            if (controlsVisible) {
                hideControls()
                return true
            }
            return super.onKeyDown(keyCode, event)
        }

        // Settings menu open -> standard Android TV D-Pad navigation
        if (isSettingsOpen) {
            if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) {
                closeSettings()
                return true
            }
            return super.onKeyDown(keyCode, event)
        }

        // Dedicated remote media/menu shortcuts work anytime
        when (keyCode) {
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SETTINGS -> {
                openSettings()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_M -> {
                musicManager.toggleMute()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                musicManager.nextTrack()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                musicManager.previousTrack()
                return true
            }
        }

        // Standard Android TV UX:
        // If bottom dock is hidden, ANY D-Pad or OK key reveals the dock with visible focus!
        // Once visible, D-Pad Left/Right/OK naturally navigate and press the focused button!
        val isNavKey = keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

        if (isNavKey) {
            if (!controlsVisible) {
                showControls(requestFocus = true)
                return true
            }
            scheduleAutoHideControls()
            // Ensure one of the dock buttons has focus if focus was lost
            if (currentFocus == null) {
                btnMute.requestFocus()
                return true
            }
        }

        return super.onKeyDown(keyCode, event)
    }

    private fun toggleFireworksPreview() {
        val next = !sceneView.fireworksPreviewEnabled
        sceneView.fireworksPreviewEnabled = next
        showStatus(
            if (next) getString(R.string.status_fireworks_on)
            else getString(R.string.status_fireworks_off)
        )
    }

    private fun updateMuteButton(muted: Boolean) {
        btnMute.text = getString(if (muted) R.string.btn_sound_off else R.string.btn_sound_on)
        btnMute.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_on,
            0, 0, 0
        )
    }

    private fun showStatus(message: String) {
        uiHandler.removeCallbacks(hideStatusRunnable)
        statusPill.text = message
        statusPill.visibility = View.VISIBLE
        statusPill.animate().alpha(1f).setDuration(200L).start()
        uiHandler.postDelayed(hideStatusRunnable, 3200L)
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

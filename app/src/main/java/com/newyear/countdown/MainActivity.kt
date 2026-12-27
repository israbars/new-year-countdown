package com.newyear.countdown

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var sceneView: NewYearSceneView
    private lateinit var controlsBar: LinearLayout
    private lateinit var btnMute: ImageButton
    private lateinit var btnNext: ImageButton
    private lateinit var btnFireworks: ImageButton
    private lateinit var btnSettings: ImageButton
    private lateinit var statusPill: TextView

    private lateinit var settingsOverlay: FrameLayout
    private lateinit var btnTestFinalMinute: Button
    private lateinit var btnTestChimes: Button
    private lateinit var btnTestMidnight: Button
    private lateinit var btnStopTest: Button
    private lateinit var btnCloseSettings: Button

    private lateinit var musicManager: MusicPlaylistManager
    private val uiHandler = Handler(Looper.getMainLooper())

    private val dimControlsRunnable = Runnable {
        controlsBar.animate().alpha(0.28f).setDuration(600L).start()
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

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveFullscreen()

        setContentView(R.layout.activity_main)

        sceneView = findViewById(R.id.newYearSceneView)
        controlsBar = findViewById(R.id.controlsBar)
        btnMute = findViewById(R.id.btnMute)
        btnNext = findViewById(R.id.btnNext)
        btnFireworks = findViewById(R.id.btnFireworks)
        btnSettings = findViewById(R.id.btnSettings)
        statusPill = findViewById(R.id.statusPill)

        settingsOverlay = findViewById(R.id.settingsOverlay)
        btnTestFinalMinute = findViewById(R.id.btnTestFinalMinute)
        btnTestChimes = findViewById(R.id.btnTestChimes)
        btnTestMidnight = findViewById(R.id.btnTestMidnight)
        btnStopTest = findViewById(R.id.btnStopTest)
        btnCloseSettings = findViewById(R.id.btnCloseSettings)

        musicManager = MusicPlaylistManager(this) { title, muted ->
            updateMuteIcon(muted)
            val text = if (muted) {
                getString(R.string.status_music_off)
            } else {
                getString(R.string.status_now_playing, title)
            }
            showStatus(text)
        }

        // Sync audio phases (normal playlist -> quiet final minute -> 12 chimes -> celebration fanfare)
        sceneView.onPhaseChanged = { phase, remainingMillis ->
            musicManager.onPhaseChanged(phase, remainingMillis)
        }

        btnMute.setOnClickListener {
            wakeControls()
            musicManager.toggleMute()
        }

        btnNext.setOnClickListener {
            wakeControls()
            musicManager.nextTrack()
        }

        btnFireworks.setOnClickListener {
            wakeControls()
            toggleFireworksPreview()
        }

        btnSettings.setOnClickListener {
            openSettings()
        }

        sceneView.setOnClickListener {
            wakeControls()
        }

        // Settings overlay clicks
        settingsOverlay.setOnClickListener { closeSettings() }
        btnCloseSettings.setOnClickListener { closeSettings() }

        btnTestFinalMinute.setOnClickListener {
            startTest(secondsBeforeMidnight = 60)
        }

        btnTestChimes.setOnClickListener {
            startTest(secondsBeforeMidnight = 15)
        }

        btnTestMidnight.setOnClickListener {
            startTest(secondsBeforeMidnight = 0)
        }

        btnStopTest.setOnClickListener {
            stopTest()
        }

        updateMuteIcon(musicManager.isMuted)
        wakeControls()
    }

    private fun openSettings() {
        btnStopTest.visibility = if (NewYearCountdownCalculator.isTestModeActive) {
            View.VISIBLE
        } else {
            View.GONE
        }
        settingsOverlay.visibility = View.VISIBLE
        // Focus first test button for seamless Android TV D-Pad navigation
        btnTestFinalMinute.post { btnTestFinalMinute.requestFocus() }
    }

    private fun closeSettings() {
        settingsOverlay.visibility = View.GONE
        wakeControls()
    }

    private fun startTest(secondsBeforeMidnight: Int) {
        if (musicManager.isMuted) {
            musicManager.toggleMute()
        }
        NewYearCountdownCalculator.startTestSimulation(secondsBeforeMidnight)
        closeSettings()
        sceneView.forceRefreshState()
        showStatus(getString(R.string.status_test_started))
    }

    private fun stopTest() {
        NewYearCountdownCalculator.stopTestSimulation()
        closeSettings()
        sceneView.forceRefreshState()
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
        uiHandler.removeCallbacks(dimControlsRunnable)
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
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (isSettingsOpen) {
                closeSettings()
                return true
            }
            if (NewYearCountdownCalculator.isTestModeActive) {
                stopTest()
                return true
            }
            return super.onKeyDown(keyCode, event)
        }

        // While settings menu is open, let D-Pad navigate buttons naturally
        if (isSettingsOpen) {
            if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) {
                closeSettings()
                return true
            }
            return super.onKeyDown(keyCode, event)
        }

        wakeControls()
        return when (keyCode) {
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SETTINGS,
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                openSettings()
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                musicManager.toggleMute()
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                musicManager.nextTrack()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                musicManager.previousTrack()
                true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_F -> {
                toggleFireworksPreview()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun toggleFireworksPreview() {
        val next = !sceneView.fireworksPreviewEnabled
        sceneView.fireworksPreviewEnabled = next
        showStatus(
            if (next) getString(R.string.status_fireworks_on)
            else getString(R.string.status_fireworks_off)
        )
    }

    private fun updateMuteIcon(muted: Boolean) {
        btnMute.setImageResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_on)
        btnMute.contentDescription = getString(
            if (muted) R.string.cd_unmute else R.string.cd_mute
        )
    }

    private fun wakeControls() {
        uiHandler.removeCallbacks(dimControlsRunnable)
        controlsBar.animate().alpha(0.92f).setDuration(220L).start()
        uiHandler.postDelayed(dimControlsRunnable, 4500L)
    }

    private fun showStatus(message: String) {
        uiHandler.removeCallbacks(hideStatusRunnable)
        statusPill.text = message
        statusPill.visibility = View.VISIBLE
        statusPill.animate().alpha(1f).setDuration(200L).start()
        uiHandler.postDelayed(hideStatusRunnable, 3000L)
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

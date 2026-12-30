package com.newyear.countdown

import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.KeyEvent
import android.view.TextureView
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
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var fireplaceVideoView: TextureView
    private lateinit var fireplaceController: FireplaceVideoController
    private lateinit var sceneView: NewYearSceneView
    private lateinit var controlsContainer: LinearLayout
    private lateinit var btnMute: Button
    private lateinit var btnNext: Button
    private lateinit var btnFireworks: Button
    private lateinit var btnSettings: Button
    private lateinit var statusPill: TextView

    private lateinit var settingsOverlay: FrameLayout
    private lateinit var tabEffects: Button
    private lateinit var tabCities: Button
    private lateinit var tabSystem: Button
    private lateinit var panelEffects: LinearLayout
    private lateinit var panelCities: LinearLayout
    private lateinit var panelSystem: LinearLayout

    // Tab 1: Effects & Volume controls
    private lateinit var btnSceneTheme: Button
    private lateinit var btnSnowLevel: Button
    private lateinit var btnStarsLevel: Button
    private lateinit var btnBgFireworks: Button
    private lateinit var btnFireworksLevel: Button
    private lateinit var btnMusicVolume: Button
    private lateinit var btnFireworksVolume: Button

    // Tab 2: World Cities
    private lateinit var citiesSyncStatus: TextView
    private lateinit var citiesListContainer: LinearLayout
    private val cityButtons = LinkedHashMap<String, Button>()

    // Tab 3: Tests, NTP & Auto-Update
    private lateinit var settingsNowPlaying: TextView
    private lateinit var settingsTimeStatus: TextView
    private lateinit var btnTestFinalMinute: Button
    private lateinit var btnTestChimes: Button
    private lateinit var btnTestMidnight: Button
    private lateinit var btnTestFireplaceParty: Button
    private lateinit var btnSyncTime: Button
    private lateinit var btnUpdateApp: Button
    private lateinit var btnStopTest: Button
    private lateinit var btnCloseSettings: Button

    private lateinit var musicManager: MusicPlaylistManager
    private val uiHandler = Handler(Looper.getMainLooper())

    private var controlsVisible = true
    private var availableUpdate: UpdateInfo? = null
    private var isDownloadingUpdate = false
    private var activeTabIndex = 0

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

    // Re-sync NTP & online city timezones every 30 min, pausing during 23:58:30..00:01:00
    private val periodicTimeSyncRunnable = object : Runnable {
        override fun run() {
            val state = NewYearCountdownCalculator.calculate()
            val inCriticalMidnightWindow = state.phase != CountdownPhase.NORMAL ||
                state.remainingMillis <= 90_000L
            if (!inCriticalMidnightWindow) {
                NtpTimeSync.syncAsync { updateSettingsTimeStatus() }
                WorldCitiesManager.syncTimeZonesFromInternet {
                    updateCitiesUi()
                    sceneView.applySettings()
                }
            }
            val nextDelayMs = if (!state.isTestMode && state.remainingMillis in 185_000L..1_980_000L) {
                (state.remainingMillis - 180_000L).coerceAtLeast(15_000L)
            } else {
                30L * 60L * 1000L
            }
            uiHandler.postDelayed(this, nextDelayMs)
        }
    }

    private val isSettingsOpen: Boolean
        get() = settingsOverlay.visibility == View.VISIBLE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize persisted settings and cached online timezone offsets before UI inflation
        AppSettings.init(this)
        WorldCitiesManager.loadCachedOffsets()

        volumeControlStream = AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveFullscreen()

        setContentView(R.layout.activity_main)

        bindViews()

        fireplaceController = FireplaceVideoController(this, fireplaceVideoView) { rendering ->
            sceneView.setFireplaceVideoRendering(rendering)
        }

        musicManager = MusicPlaylistManager(
            context = this,
            onTrackChanged = { title, muted ->
                updateMuteButton(muted)
                val text = if (muted) {
                    getString(R.string.status_music_off)
                } else {
                    getString(R.string.status_now_playing, title)
                }
                showStatus(text)
            },
            onAnthemFinished = {
                uiHandler.post {
                    sceneView.enterAfterAnthemFireplaceMode()
                    showStatus(getString(R.string.status_fireplace_party))
                }
            }
        )

        sceneView.onFireplaceVisibilityChanged = { active ->
            fireplaceController.setActive(active)
        }

        sceneView.onPhaseChanged = { phase, remainingMillis, forceResync ->
            if (phase == CountdownPhase.FINAL_MINUTE || phase == CountdownPhase.CHIMES) {
                if (isSettingsOpen) settingsOverlay.visibility = View.GONE
                if (controlsVisible) hideControls()
            }
            musicManager.onPhaseChanged(phase, remainingMillis, forceResync)
        }

        sceneView.onPreloadRequested = { upcomingPhase ->
            musicManager.preloadForPhase(upcomingPhase)
        }

        sceneView.onFireworkBurst = { panNorm, isCrackle, isLarge ->
            musicManager.playFireworkSfx(panNorm, isCrackle, isLarge)
        }

        sceneView.onCityNewYearArrived = { snap ->
            showStatus(getString(R.string.status_city_new_year, snap.city.nameRu, snap.targetYear))
        }

        setupDockListeners()
        setupSettingsListeners()
        buildCityButtons()

        // Apply saved settings immediately
        sceneView.applySettings()
        musicManager.applyMusicVolumeFromSettings()
        updateMuteButton(musicManager.isMuted)
        updateEffectsButtons()
        updateCitiesUi()
        updateUpdateButtonLabel()
        updateSettingsTimeStatus()
        selectSettingsTab(0, focusTab = false)
        showControls(requestFocus = true)

        // Start high-precision NTP + online timezone sync & GitHub update check
        uiHandler.post(periodicTimeSyncRunnable)
        checkForUpdatesSilently()
    }

    private fun bindViews() {
        fireplaceVideoView = findViewById(R.id.fireplaceVideoView)
        sceneView = findViewById(R.id.newYearSceneView)
        controlsContainer = findViewById(R.id.controlsContainer)
        btnMute = findViewById(R.id.btnMute)
        btnNext = findViewById(R.id.btnNext)
        btnFireworks = findViewById(R.id.btnFireworks)
        btnSettings = findViewById(R.id.btnSettings)
        statusPill = findViewById(R.id.statusPill)

        settingsOverlay = findViewById(R.id.settingsOverlay)
        tabEffects = findViewById(R.id.tabEffects)
        tabCities = findViewById(R.id.tabCities)
        tabSystem = findViewById(R.id.tabSystem)
        panelEffects = findViewById(R.id.panelEffects)
        panelCities = findViewById(R.id.panelCities)
        panelSystem = findViewById(R.id.panelSystem)

        btnSceneTheme = findViewById(R.id.btnSceneTheme)
        btnSnowLevel = findViewById(R.id.btnSnowLevel)
        btnStarsLevel = findViewById(R.id.btnStarsLevel)
        btnBgFireworks = findViewById(R.id.btnBgFireworks)
        btnFireworksLevel = findViewById(R.id.btnFireworksLevel)
        btnMusicVolume = findViewById(R.id.btnMusicVolume)
        btnFireworksVolume = findViewById(R.id.btnFireworksVolume)

        citiesSyncStatus = findViewById(R.id.citiesSyncStatus)
        citiesListContainer = findViewById(R.id.citiesListContainer)

        settingsNowPlaying = findViewById(R.id.settingsNowPlaying)
        settingsTimeStatus = findViewById(R.id.settingsTimeStatus)
        btnTestFinalMinute = findViewById(R.id.btnTestFinalMinute)
        btnTestChimes = findViewById(R.id.btnTestChimes)
        btnTestMidnight = findViewById(R.id.btnTestMidnight)
        btnTestFireplaceParty = findViewById(R.id.btnTestFireplaceParty)
        btnSyncTime = findViewById(R.id.btnSyncTime)
        btnUpdateApp = findViewById(R.id.btnUpdateApp)
        btnStopTest = findViewById(R.id.btnStopTest)
        btnCloseSettings = findViewById(R.id.btnCloseSettings)
    }

    private fun setupDockListeners() {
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

        sceneView.setOnClickListener {
            if (controlsVisible) hideControls() else showControls(requestFocus = false)
        }

        val focusWatcher = View.OnFocusChangeListener { _, hasFocus ->
            if (hasFocus && controlsVisible) scheduleAutoHideControls()
        }
        btnMute.onFocusChangeListener = focusWatcher
        btnNext.onFocusChangeListener = focusWatcher
        btnFireworks.onFocusChangeListener = focusWatcher
        btnSettings.onFocusChangeListener = focusWatcher
    }

    private fun setupSettingsListeners() {
        settingsOverlay.setOnClickListener { closeSettings() }
        btnCloseSettings.setOnClickListener { closeSettings() }

        tabEffects.setOnClickListener { selectSettingsTab(0, focusTab = false) }
        tabCities.setOnClickListener { selectSettingsTab(1, focusTab = false) }
        tabSystem.setOnClickListener { selectSettingsTab(2, focusTab = false) }

        // Tab 1: Scene Theme, Effects & Volume
        btnSceneTheme.setOnClickListener {
            AppSettings.cycleMainSceneTheme()
            sceneView.applySettings()
            updateEffectsButtons()
        }
        btnSnowLevel.setOnClickListener {
            AppSettings.cycleSnowLevel()
            sceneView.applySettings()
            updateEffectsButtons()
        }
        btnStarsLevel.setOnClickListener {
            AppSettings.cycleStarsLevel()
            sceneView.applySettings()
            updateEffectsButtons()
        }
        btnBgFireworks.setOnClickListener {
            sceneView.fireworksPreviewEnabled = !sceneView.fireworksPreviewEnabled
            updateEffectsButtons()
        }
        btnFireworksLevel.setOnClickListener {
            AppSettings.cycleFireworksLevel()
            sceneView.applySettings()
            updateEffectsButtons()
        }
        btnMusicVolume.setOnClickListener {
            AppSettings.cycleMusicVolume()
            musicManager.applyMusicVolumeFromSettings()
            updateMuteButton(musicManager.isMuted)
            updateEffectsButtons()
        }
        btnFireworksVolume.setOnClickListener {
            AppSettings.cycleFireworksVolume()
            updateEffectsButtons()
            // Gentle audible preview when adjusting firework volume above 0%
            if (AppSettings.fireworksVolumePercent > 0) {
                musicManager.playFireworkSfx(0.5f, isCrackle = true, isLarge = true)
            }
        }

        // Tab 3: Tests, NTP & Updates
        btnTestFinalMinute.setOnClickListener { startTest(secondsBeforeMidnight = 60) }
        btnTestChimes.setOnClickListener { startTest(secondsBeforeMidnight = 42) }
        btnTestMidnight.setOnClickListener { startTest(secondsBeforeMidnight = 10) }
        btnTestFireplaceParty.setOnClickListener { startFireplacePartyTest() }
        btnStopTest.setOnClickListener { stopTest() }

        btnSyncTime.setOnClickListener {
            showStatus(getString(R.string.status_time_syncing))
            NtpTimeSync.syncAsync { status ->
                updateSettingsTimeStatus()
                if (status.isSynced) {
                    sceneView.forceRefreshState(forceAudioResync = false)
                    showStatus(getString(R.string.status_time_synced, status.accuracyMs))
                } else {
                    showStatus(getString(R.string.status_time_failed))
                }
            }
            WorldCitiesManager.syncTimeZonesFromInternet {
                updateCitiesUi()
                sceneView.applySettings()
            }
        }

        btnUpdateApp.setOnClickListener { handleUpdateButtonClick() }
    }

    private fun buildCityButtons() {
        citiesListContainer.removeAllViews()
        cityButtons.clear()
        val marginBottomPx = dpToPx(7)
        val padPx = dpToPx(9)
        val minHeightPx = dpToPx(42)

        for (city in WorldCitiesManager.allCities) {
            val btn = Button(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = marginBottomPx
                }
                setBackgroundResource(R.drawable.bg_dialog_button)
                isFocusable = true
                minHeight = minHeightPx
                setPadding(padPx, padPx, padPx, padPx)
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setOnClickListener {
                    AppSettings.toggleCity(city.id)
                    updateCitiesUi()
                    sceneView.applySettings()
                }
            }
            cityButtons[city.id] = btn
            citiesListContainer.addView(btn)
        }
    }

    private fun selectSettingsTab(index: Int, focusTab: Boolean) {
        activeTabIndex = index
        panelEffects.visibility = if (index == 0) View.VISIBLE else View.GONE
        panelCities.visibility = if (index == 1) View.VISIBLE else View.GONE
        panelSystem.visibility = if (index == 2) View.VISIBLE else View.GONE

        styleTab(tabEffects, index == 0)
        styleTab(tabCities, index == 1)
        styleTab(tabSystem, index == 2)

        if (focusTab) {
            val target = when (index) {
                0 -> tabEffects
                1 -> tabCities
                else -> tabSystem
            }
            target.post { target.requestFocus() }
        }
    }

    private fun styleTab(tab: Button, active: Boolean) {
        tab.setBackgroundResource(if (active) R.drawable.bg_tab_active else R.drawable.bg_tab_inactive)
        tab.setTextColor(Color.parseColor(if (active) "#FFD166" else "#BFD7FF"))
    }

    private fun updateEffectsButtons() {
        btnSceneTheme.text = getString(R.string.opt_scene_theme, AppSettings.mainSceneTheme.labelRu)
        btnSnowLevel.text = getString(R.string.opt_snow, AppSettings.snowLevel.labelRu)
        btnStarsLevel.text = getString(R.string.opt_stars, AppSettings.starsLevel.labelRu)
        val bgState = getString(if (AppSettings.backgroundFireworksEnabled) R.string.opt_on else R.string.opt_off)
        btnBgFireworks.text = getString(R.string.opt_bg_fireworks, bgState)
        btnFireworksLevel.text = getString(R.string.opt_fireworks_level, AppSettings.fireworksLevel.labelRu)
        btnMusicVolume.text = getString(R.string.opt_music_volume, AppSettings.musicVolumePercent)
        btnFireworksVolume.text = getString(R.string.opt_sfx_volume, AppSettings.fireworksVolumePercent)
    }

    private fun updateCitiesUi() {
        val synced = WorldCitiesManager.onlineSyncCount
        citiesSyncStatus.text = if (synced > 0) {
            getString(R.string.cities_sync_online, synced)
        } else {
            getString(R.string.cities_sync_local)
        }
        val now = NtpTimeSync.currentTimeMillis()
        for (city in WorldCitiesManager.allCities) {
            val btn = cityButtons[city.id] ?: continue
            val enabled = AppSettings.isCityEnabled(city.id)
            val check = if (enabled) "☑" else "☐"
            val offsetStr = WorldCitiesManager.getOffsetDisplayForCity(city, now)
            btn.text = "$check  ${city.nameRu}  ($offsetStr)"
            btn.setTextColor(Color.parseColor(if (enabled) "#FFE49E" else "#9FB5D6"))
        }
    }

    private fun dpToPx(dp: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp.toFloat(), resources.displayMetrics).toInt()

    private fun checkForUpdatesSilently() {
        AppUpdater.checkForUpdate(BuildConfig.VERSION_NAME) { update, _ ->
            if (update != null) {
                availableUpdate = update
                updateUpdateButtonLabel()
                showStatus(getString(R.string.status_update_available, update.versionName))
            }
        }
    }

    private fun handleUpdateButtonClick() {
        if (isDownloadingUpdate) return
        val update = availableUpdate
        if (update != null) {
            isDownloadingUpdate = true
            btnUpdateApp.text = getString(R.string.btn_downloading_update, update.versionName, 0)
            AppUpdater.downloadAndInstall(
                context = this,
                update = update,
                onProgress = { pct ->
                    btnUpdateApp.text = getString(R.string.btn_downloading_update, update.versionName, pct)
                    if (pct >= 100) {
                        isDownloadingUpdate = false
                        updateUpdateButtonLabel()
                    }
                },
                onError = { err ->
                    isDownloadingUpdate = false
                    updateUpdateButtonLabel()
                    showStatus(getString(R.string.status_update_error, err))
                },
                onPermissionRequired = {
                    isDownloadingUpdate = false
                    updateUpdateButtonLabel()
                    showStatus(getString(R.string.status_update_permission))
                }
            )
        } else {
            showStatus(getString(R.string.status_update_checking))
            AppUpdater.checkForUpdate(BuildConfig.VERSION_NAME) { found, err ->
                if (found != null) {
                    availableUpdate = found
                    updateUpdateButtonLabel()
                    showStatus(getString(R.string.status_update_available, found.versionName))
                } else if (err != null) {
                    showStatus(getString(R.string.status_update_error, err))
                } else {
                    showStatus(getString(R.string.status_update_latest, BuildConfig.VERSION_NAME))
                }
            }
        }
    }

    private fun updateUpdateButtonLabel() {
        val upd = availableUpdate
        btnUpdateApp.text = if (upd != null) {
            getString(R.string.btn_install_update, upd.versionName)
        } else {
            getString(R.string.btn_check_update, BuildConfig.VERSION_NAME)
        }
    }

    private fun updateSettingsTimeStatus() {
        val s = NtpTimeSync.status
        settingsTimeStatus.text = if (s.isSynced) {
            val offsetSec = s.deviceClockOffsetMs / 1000.0
            val offsetStr = String.format(Locale.US, "%+.2f с", offsetSec)
            getString(R.string.settings_time_synced, s.source, s.accuracyMs, offsetStr, s.timeZoneDisplay)
        } else {
            getString(R.string.settings_time_local, s.timeZoneDisplay)
        }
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
                if (!controlsVisible) controlsContainer.visibility = View.INVISIBLE
            }
            .start()
    }

    private fun scheduleAutoHideControls() {
        uiHandler.removeCallbacks(hideControlsRunnable)
        uiHandler.postDelayed(hideControlsRunnable, 7000L)
    }

    private fun openSettings() {
        uiHandler.removeCallbacks(hideControlsRunnable)
        btnStopTest.visibility = if (NewYearCountdownCalculator.isTestModeActive) View.VISIBLE else View.GONE
        settingsNowPlaying.text = if (musicManager.isMuted) {
            getString(R.string.status_music_off)
        } else {
            getString(R.string.settings_now_playing, musicManager.currentTrackTitle)
        }
        updateEffectsButtons()
        updateCitiesUi()
        updateSettingsTimeStatus()
        updateUpdateButtonLabel()
        settingsOverlay.visibility = View.VISIBLE
        selectSettingsTab(activeTabIndex, focusTab = true)
    }

    private fun closeSettings() {
        settingsOverlay.visibility = View.GONE
        showControls(requestFocus = true)
    }

    private fun startTest(secondsBeforeMidnight: Int) {
        if (musicManager.isMuted) {
            musicManager.toggleMute()
        }
        sceneView.resetAfterAnthemFireplaceMode()
        NewYearCountdownCalculator.startTestSimulation(secondsBeforeMidnight)
        settingsOverlay.visibility = View.GONE
        hideControls()
        sceneView.forceRefreshState(forceAudioResync = true)
        showStatus(getString(R.string.status_test_started))
    }

    private fun startFireplacePartyTest() {
        NewYearCountdownCalculator.startTestSimulation(0)
        settingsOverlay.visibility = View.GONE
        hideControls()
        sceneView.startAfterAnthemFireplaceTest()
        musicManager.playCelebrationPartyTrack()
        showStatus(getString(R.string.status_fireplace_party))
    }

    private fun stopTest() {
        sceneView.resetAfterAnthemFireplaceMode()
        NewYearCountdownCalculator.stopTestSimulation()
        settingsOverlay.visibility = View.GONE
        showControls(requestFocus = true)
        sceneView.forceRefreshState(forceAudioResync = true)
        showStatus(getString(R.string.status_test_stopped))
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
        fireplaceController.onResume()
        musicManager.startOrResume()
    }

    override fun onPause() {
        super.onPause()
        fireplaceController.onPause()
        musicManager.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacks(hideControlsRunnable)
        uiHandler.removeCallbacks(hideStatusRunnable)
        uiHandler.removeCallbacks(periodicTimeSyncRunnable)
        fireplaceController.release()
        musicManager.release()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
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
            if (controlsVisible) {
                hideControls()
                return true
            }
            return super.onKeyDown(keyCode, event)
        }

        if (isSettingsOpen) {
            if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) {
                closeSettings()
                return true
            }
            // Allow Left/Right on tabs to switch tabs immediately even without pressing OK!
            val focused = currentFocus
            if (focused == tabEffects || focused == tabCities || focused == tabSystem) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    selectSettingsTab((activeTabIndex + 1) % 3, focusTab = true)
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    selectSettingsTab((activeTabIndex + 2) % 3, focusTab = true)
                    return true
                }
            }
            return super.onKeyDown(keyCode, event)
        }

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
        updateEffectsButtons()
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
        uiHandler.postDelayed(hideStatusRunnable, 3800L)
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

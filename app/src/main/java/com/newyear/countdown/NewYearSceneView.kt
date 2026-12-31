package com.newyear.countdown

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class NewYearSceneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private data class Snowflake(
        var x: Float,
        var y: Float,
        val radius: Float,
        val speedY: Float,
        val driftAmp: Float,
        val driftSpeed: Float,
        val phase: Float,
        val alpha: Int,
        val layer: Int, // 0 = far ice glints, 1 = mid 6-point crystals, 2 = foreground crystals
        var rotation: Float,
        val spinSpeed: Float,
        val spriteIdx: Int
    )

    private data class TreeGarlandLight(
        val u: Float,            // exact normalized X (0..1) on source winter bitmap
        val v: Float,            // exact normalized Y (0..1) on source winter bitmap
        val sizeFactor: Float,
        val phase: Float,
        val speed: Float,
        val color: Int
    )

    private data class ShootingStar(
        var x: Float,
        var y: Float,
        val vx: Float,
        val vy: Float,
        var life: Float,
        val maxLife: Float,
        val tailLength: Float,
        val thickness: Float
    )

    private data class FireworkRocket(
        var x: Float,
        var y: Float,
        val targetY: Float,
        val vx: Float,
        val vy: Float,
        val color: Int,
        val isLarge: Boolean
    )

    private data class FireworkSpark(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var life: Float,
        val maxLife: Float,
        val color: Int,
        val size: Float,
        val glitter: Boolean,
        val trailFactor: Float,
        val dragFactor: Float
    )

    private data class SkyFlash(
        val x: Float,
        val y: Float,
        val maxR: Float,
        val color: Int,
        var life: Float,
        val maxLife: Float
    )

    private data class FireplaceEmber(
        var x: Float,
        var y: Float,
        val speedY: Float,
        val driftAmp: Float,
        val driftSpeed: Float,
        val phase: Float,
        val radius: Float,
        val color: Int
    )

    private val random = Random(2027)
    private val snowflakes = ArrayList<Snowflake>(140)
    private val embers = ArrayList<FireplaceEmber>(32)
    private val landscapeGarlandLights = ArrayList<TreeGarlandLight>(58)
    private val portraitGarlandLights = ArrayList<TreeGarlandLight>(58)
    private val shootingStars = ArrayList<ShootingStar>(3)
    private val rockets = ArrayList<FireworkRocket>(12)
    private val sparks = ArrayList<FireworkSpark>(900)
    private val skyFlashes = ArrayList<SkyFlash>(12)

    private val romanNumerals = arrayOf(
        "XII", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI"
    )

    // Real uploaded Kremlin chimes audio timings (60s total):
    // 00:00..00:19 -> 4-quarter Spasskaya melody; 00:19..00:59 -> 12 deep strokes (~3.45s apart)
    private val chimesStartElapsedSec = 19.0f
    private val chimeStrokeIntervalSec = 3.45f

    private val fireworkPalette = intArrayOf(
        Color.parseColor("#FFE49E"), // champagne gold
        Color.parseColor("#FFD166"), // warm gold
        Color.parseColor("#70D6FF"), // icy blue
        Color.parseColor("#FFFFFF"), // silver white
        Color.parseColor("#FF758F"), // festive rose
        Color.parseColor("#9BF6FF"), // crystal cyan
        Color.parseColor("#FFBE0B")  // amber sparkle
    )

    private val garlandPalette = intArrayOf(
        Color.parseColor("#FFE49E"), // warm champagne gold
        Color.parseColor("#FFD166"), // rich amber bulb
        Color.parseColor("#FFF8E1"), // bright warm white
        Color.parseColor("#FFB347"), // cozy tungsten orange
        Color.parseColor("#FF9E64"), // festive candle glow
        Color.parseColor("#FFF3C4")  // soft cream twinkle
    )

    // Pre-rendered 6-pointed dendritic ice crystal sprites (cool moonlight + warm lantern light)
    private val coldCrystalSprites = arrayOfNulls<Bitmap>(3)
    private val warmCrystalSprites = arrayOfNulls<Bitmap>(3)
    // Pre-rendered 64x64 radial glow sprites (eliminates ~95 per-frame GPU RadialGradient shaders on 4K TV boxes!)
    private var warmGlowSprite: Bitmap? = null
    private var amberGlowSprite: Bitmap? = null
    private var darkPineDimSprite: Bitmap? = null
    private var whiteGlowSprite: Bitmap? = null
    // Pre-rendered combined scrim+vignette overlays (256x144 scaled by GPU bilinear filter -> cuts 4K overdraw in half!)
    private var scrimVignetteOverlay: Bitmap? = null
    private var fireplaceOverlay: Bitmap? = null
    private val fullScreenRect = RectF()
    private val spriteDstRect = RectF()
    private val glowBitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val crystalPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val crystalMatrix = Matrix()

    // Cached shaders & formatted timer strings to achieve zero GC allocations in onDraw()
    private var cachedCardTop = -1f
    private var cachedCardH = -1f
    private var cachedClockCx = -1f
    private var cachedClockCy = -1f
    private var cachedClockR = -1f
    private var cachedTargetYear = -1
    private var cachedTitleRu = ""
    private var cachedTitleHe = ""
    private var cachedFinalSubRu = ""
    private var cachedCelebrationRu = ""
    private var cachedCelebrationHe = ""
    private var cachedTimeKey = -1L
    private val cachedDigits = arrayOf("00", "00", "00", "00")
    private val cachedLabelsRu = arrayOf("ДНЕЙ", "ЧАСОВ", "МИНУТ", "СЕКУНД")
    private val labelsHe = arrayOf("ימים", "שעות", "דקות", "שניות")
    private val textShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    // Photorealistic background bitmaps (scaled smoothly for TV & Phone)
    private var winterBitmap: Bitmap? = null
    private var midnightBitmap: Bitmap? = null
    private var fireplacePosterBitmap: Bitmap? = null
    private var loadedIsLandscape: Boolean? = null
    private var midnightSceneBlend = 0f // 0 = winter tree scene, 1 = Jerusalem night scene
    private var fireplaceBlend = 0f     // 0 = static winter/Jerusalem scene, 1 = live HD fireplace video

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bgFillPaint = Paint()
    private val bgMatrix = Matrix()
    private val winterBgMatrix = Matrix()
    private var winterBgMatrixReady = false
    private val mappedPoint = FloatArray(2)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fireplaceTopScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Pre-allocated soft snow / bokeh / firework / glass-UI paints
    private val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val softGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shootingStarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    private val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(132, 6, 14, 34)
        style = Paint.Style.FILL
    }
    private val cardHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(165, 255, 218, 130)
        style = Paint.Style.STROKE
    }

    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF8E7")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    private val subHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4E4FF")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val digitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5CF7A")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val hebrewAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFE49E")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val hebrewSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DCEBFF")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }

    // Realistic Kremlin clock face paints
    private val clockFacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val clockBezelOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val clockBezelInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 255, 226, 145)
        style = Paint.Style.STROKE
    }
    private val clockRomanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F7D379")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    private val clockTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(215, 247, 211, 121)
        strokeCap = Paint.Cap.ROUND
    }
    private val clockHandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFE49E")
        strokeCap = Paint.Cap.ROUND
    }
    private val clockSecondHandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF5E6C")
        strokeCap = Paint.Cap.ROUND
    }
    private val clockCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFE49E")
    }
    private val chimeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FFE082")
    }
    private val testBadgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(185, 165, 32, 46)
        style = Paint.Style.FILL
    }
    private val testBadgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val cityCardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(128, 7, 17, 40)
        style = Paint.Style.FILL
    }
    private val cityCardHighlightBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(175, 42, 34, 14)
        style = Paint.Style.FILL
    }
    private val cityCardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(125, 255, 218, 130)
        style = Paint.Style.STROKE
    }
    private val cityNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D6E7FF")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val cityTimePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFE49E")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val reusableRect = RectF()

    private var elapsedSec = 0f
    private var lastFrameMs = 0L
    private var lastCountdownCheckMs = 0L
    private var nextFireworkSec = 0.5f
    private var nextShootingStarSec = 2.5f
    private var celebrationBurstTimerSec = 0f
    private var cityCelebrationEndSec = 0f
    private var citySnapshots: List<CityCountdownSnapshot> = emptyList()
    private val celebratedCityKeys = HashSet<String>()
    private var lastAppliedSnowLevel: SnowLevel? = null

    private var countdownState = NewYearCountdownCalculator.calculate()
    private var lastReportedPhase: CountdownPhase? = null

    var onPhaseChanged: ((CountdownPhase, Long, Boolean) -> Unit)? = null
    var onPreloadRequested: ((CountdownPhase) -> Unit)? = null
    var onFireworkBurst: ((panNorm: Float, isCrackle: Boolean, isLarge: Boolean) -> Unit)? = null
    var onCityNewYearArrived: ((CityCountdownSnapshot) -> Unit)? = null
    var onFireplaceVisibilityChanged: ((Boolean) -> Unit)? = null

    private var preloadedChimes = false
    private var preloadedAnthem = false
    private var isAfterAnthemFireplaceMode = false
    private var isFireplaceVideoRendering = false
    private var lastReportedFireplaceActive: Boolean? = null

    fun setFireplaceVideoRendering(rendering: Boolean) {
        isFireplaceVideoRendering = rendering
        invalidate()
    }

    fun enterAfterAnthemFireplaceMode() {
        isAfterAnthemFireplaceMode = true
        updateFireplaceVideoVisibility()
        invalidate()
    }

    fun startAfterAnthemFireplaceTest() {
        countdownState = NewYearCountdownCalculator.calculate()
        lastReportedPhase = countdownState.phase
        isAfterAnthemFireplaceMode = true
        midnightSceneBlend = 1f
        rockets.clear()
        sparks.clear()
        skyFlashes.clear()
        updateFireplaceVideoVisibility()
        invalidate()
    }

    fun resetAfterAnthemFireplaceMode() {
        isAfterAnthemFireplaceMode = false
        updateFireplaceVideoVisibility()
        invalidate()
    }

    private fun shouldUseFireplaceScene(phase: CountdownPhase = countdownState.phase): Boolean =
        (phase == CountdownPhase.NORMAL && AppSettings.mainSceneTheme == MainSceneTheme.FIREPLACE) ||
            (phase == CountdownPhase.CELEBRATION && isAfterAnthemFireplaceMode)

    private fun updateFireplaceVideoVisibility() {
        val active = shouldUseFireplaceScene()
        if (lastReportedFireplaceActive != active) {
            lastReportedFireplaceActive = active
            onFireplaceVisibilityChanged?.invoke(active)
        }
    }

    var fireworksPreviewEnabled: Boolean = false
        set(value) {
            field = value
            AppSettings.setBackgroundFireworks(value)
            if (value && width > 0 && height > 0) {
                spawnFireworkBurst(width * 0.62f, height * 0.25f)
                nextFireworkSec = elapsedSec + 0.55f
            }
            invalidate()
        }

    fun applySettings() {
        fireworksPreviewEnabled = AppSettings.backgroundFireworksEnabled
        if (width > 0 && height > 0 && lastAppliedSnowLevel != AppSettings.snowLevel) {
            initSnowflakes(width.toFloat(), height.toFloat())
        }
        val starsLvl = AppSettings.starsLevel
        if (starsLvl == StarsLevel.OFF) {
            shootingStars.clear()
        } else {
            nextShootingStarSec = min(nextShootingStarSec, elapsedSec + starsLvl.minDelaySec)
        }
        citySnapshots = WorldCitiesManager.getEnabledCitySnapshots(
            NewYearCountdownCalculator.currentEffectiveTimeMillis()
        )
        updateFireplaceVideoVisibility()
        invalidate()
    }

    init {
        initTreeGarlands()
        initCrystalSprites()
        initGlowSprites()
    }

    fun forceRefreshState(forceAudioResync: Boolean = false) {
        countdownState = NewYearCountdownCalculator.calculate()
        reportPhaseIfChanged(forceAudioResync)
        invalidate()
    }

    private fun reportPhaseIfChanged(forceResync: Boolean = false) {
        val phase = countdownState.phase
        if (forceResync || phase != lastReportedPhase) {
            val prev = lastReportedPhase
            lastReportedPhase = phase
            if (phase != CountdownPhase.CELEBRATION) {
                isAfterAnthemFireplaceMode = false
            }
            if (phase == CountdownPhase.CELEBRATION && prev != null && width > 0 && height > 0) {
                celebrationBurstTimerSec = elapsedSec + 14f
                spawnFireworkBurst(width * 0.24f, height * 0.24f, isLarge = true, styleOverride = 0)
                spawnFireworkBurst(width * 0.54f, height * 0.16f, isLarge = true, styleOverride = 2)
                spawnFireworkBurst(width * 0.80f, height * 0.23f, isLarge = true, styleOverride = 1)
                spawnFireworkBurst(width * 0.68f, height * 0.34f, isLarge = false, styleOverride = 3)
                nextFireworkSec = elapsedSec + 0.35f
            }
            updateFireplaceVideoVisibility()
            onPhaseChanged?.invoke(phase, countdownState.remainingMillis, forceResync)
        }
    }

    private fun initTreeGarlands() {
        // Exact painted fairy-light bulb positions (normalized 0..1 on bg_winter_landscape.jpg)
        val landscapeCoords = floatArrayOf(
            0.1979f, 0.7870f, 0.1339f, 0.6323f, 0.2225f, 0.6746f, 0.2344f, 0.7619f,
            0.1964f, 0.6653f, 0.2679f, 0.7606f, 0.2805f, 0.7712f, 0.1719f, 0.7341f,
            0.1771f, 0.4101f, 0.2485f, 0.7659f, 0.1555f, 0.6349f, 0.2269f, 0.4048f,
            0.1830f, 0.4722f, 0.2381f, 0.4550f, 0.1600f, 0.6151f, 0.1682f, 0.5939f,
            0.2440f, 0.5516f, 0.2924f, 0.7804f, 0.1429f, 0.7672f, 0.1711f, 0.7659f,
            0.2679f, 0.5437f, 0.1257f, 0.7103f, 0.3140f, 0.6019f, 0.3266f, 0.7566f,
            0.1585f, 0.5370f, 0.2515f, 0.2434f, 0.1912f, 0.5079f, 0.1935f, 0.3280f,
            0.2403f, 0.6614f, 0.1756f, 0.6561f, 0.1793f, 0.7937f, 0.2031f, 0.2963f,
            0.1815f, 0.3876f, 0.2440f, 0.3677f, 0.2865f, 0.4127f, 0.2039f, 0.4180f,
            0.2225f, 0.5397f, 0.2894f, 0.3624f, 0.2574f, 0.3836f, 0.1682f, 0.4974f,
            0.2842f, 0.5066f, 0.3155f, 0.7011f, 0.2991f, 0.6032f, 0.2165f, 0.7857f,
            0.2054f, 0.3175f, 0.2589f, 0.6429f, 0.3073f, 0.7791f, 0.3036f, 0.6958f,
            0.3311f, 0.7196f, 0.2969f, 0.4960f, 0.2031f, 0.4563f, 0.2805f, 0.5397f,
            0.2225f, 0.2540f, 0.2188f, 0.3201f, 0.1830f, 0.6825f, 0.2798f, 0.4749f,
            0.2515f, 0.2183f, 0.1250f, 0.7460f
        )
        // Exact painted fairy-light bulb positions (normalized 0..1 on bg_winter_portrait.jpg)
        val portraitCoords = floatArrayOf(
            0.7249f, 0.7068f, 0.6310f, 0.7403f, 0.7249f, 0.7865f, 0.6733f, 0.6652f,
            0.5331f, 0.7917f, 0.6085f, 0.7329f, 0.6349f, 0.6637f, 0.7698f, 0.7827f,
            0.7751f, 0.6466f, 0.5966f, 0.6518f, 0.6005f, 0.6659f, 0.6349f, 0.7984f,
            0.5119f, 0.7991f, 0.5410f, 0.8028f, 0.7090f, 0.6570f, 0.4987f, 0.7902f,
            0.6997f, 0.6667f, 0.5952f, 0.5699f, 0.7937f, 0.6793f, 0.7262f, 0.5528f,
            0.7698f, 0.7098f, 0.6812f, 0.5677f, 0.5516f, 0.6533f, 0.6772f, 0.7850f,
            0.8135f, 0.6845f, 0.5833f, 0.8051f, 0.6257f, 0.5714f, 0.6164f, 0.4978f,
            0.5159f, 0.7708f, 0.6336f, 0.6324f, 0.8003f, 0.7798f, 0.8069f, 0.7939f,
            0.7156f, 0.5670f, 0.6257f, 0.8080f, 0.5489f, 0.7180f, 0.8148f, 0.7723f,
            0.7209f, 0.5402f, 0.7526f, 0.5923f, 0.5754f, 0.7835f, 0.5873f, 0.6436f,
            0.5661f, 0.7314f, 0.6032f, 0.5558f, 0.5675f, 0.6265f, 0.5728f, 0.5938f,
            0.6706f, 0.4903f, 0.7421f, 0.6339f, 0.8492f, 0.7842f, 0.6601f, 0.7359f,
            0.5913f, 0.6176f, 0.7090f, 0.5796f, 0.6601f, 0.5744f, 0.5291f, 0.6868f,
            0.7103f, 0.6756f, 0.5251f, 0.7247f, 0.5410f, 0.5960f, 0.6958f, 0.6116f,
            0.8135f, 0.7165f, 0.8175f, 0.7589f
        )

        fun populate(target: ArrayList<TreeGarlandLight>, coords: FloatArray) {
            target.clear()
            var idx = 0
            for (i in coords.indices step 2) {
                target.add(
                    TreeGarlandLight(
                        u = coords[i],
                        v = coords[i + 1],
                        sizeFactor = 0.0085f + random.nextFloat() * 0.0040f,
                        phase = random.nextFloat() * (2f * PI.toFloat()),
                        speed = 1.25f + random.nextFloat() * 1.40f,
                        color = garlandPalette[idx++ % garlandPalette.size]
                    )
                )
            }
        }
        populate(landscapeGarlandLights, landscapeCoords)
        populate(portraitGarlandLights, portraitCoords)
    }

    private fun initGlowSprites() {
        if (warmGlowSprite != null && amberGlowSprite != null && darkPineDimSprite != null && whiteGlowSprite != null) return
        warmGlowSprite?.recycle()
        amberGlowSprite?.recycle()
        darkPineDimSprite?.recycle()
        whiteGlowSprite?.recycle()

        warmGlowSprite = renderRadialGlowSprite(
            Color.rgb(255, 248, 214),
            Color.rgb(255, 206, 98),
            midAlpha = 135,
            midStop = 0.38f
        )
        amberGlowSprite = renderRadialGlowSprite(
            Color.rgb(255, 224, 140),
            Color.rgb(255, 172, 64),
            midAlpha = 115,
            midStop = 0.40f
        )
        darkPineDimSprite = renderRadialGlowSprite(
            Color.rgb(16, 22, 16),
            Color.rgb(16, 22, 16),
            midAlpha = 115,
            midStop = 0.55f
        )
        whiteGlowSprite = renderRadialGlowSprite(
            Color.rgb(255, 253, 236),
            Color.rgb(255, 234, 168),
            midAlpha = 125,
            midStop = 0.40f
        )
    }

    private fun renderRadialGlowSprite(
        centerColor: Int,
        midColor: Int,
        midAlpha: Int,
        midStop: Float
    ): Bitmap {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val half = size * 0.5f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                half, half, half,
                intArrayOf(
                    Color.argb(255, Color.red(centerColor), Color.green(centerColor), Color.blue(centerColor)),
                    Color.argb(midAlpha, Color.red(midColor), Color.green(midColor), Color.blue(midColor)),
                    Color.argb(0, Color.red(midColor), Color.green(midColor), Color.blue(midColor))
                ),
                floatArrayOf(0f, midStop, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawCircle(half, half, half, p)
        return bmp
    }

    private fun drawGlowSprite(
        canvas: Canvas,
        sprite: Bitmap?,
        cx: Float,
        cy: Float,
        radius: Float,
        alpha: Int
    ) {
        if (sprite == null || alpha < 5 || radius <= 0.5f) return
        glowBitmapPaint.alpha = alpha.coerceIn(0, 255)
        spriteDstRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawBitmap(sprite, null, spriteDstRect, glowBitmapPaint)
    }

    private fun drawTextFastShadow(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        paint: Paint,
        shadowOffset: Float = 2.5f,
        shadowColor: Int = Color.argb(185, 0, 0, 0)
    ) {
        textShadowPaint.typeface = paint.typeface
        textShadowPaint.textSize = paint.textSize
        textShadowPaint.textAlign = paint.textAlign
        textShadowPaint.color = shadowColor
        canvas.drawText(text, x, y + shadowOffset, textShadowPaint)
        canvas.drawText(text, x, y, paint)
    }

    private fun initCrystalSprites() {
        if (coldCrystalSprites[0] != null && warmCrystalSprites[0] != null) return
        for (i in 0 until 3) {
            coldCrystalSprites[i]?.recycle()
            warmCrystalSprites[i]?.recycle()
            coldCrystalSprites[i] = renderCrystalBitmap(variant = i, isWarm = false)
            warmCrystalSprites[i] = renderCrystalBitmap(variant = i, isWarm = true)
        }
    }

    private fun renderCrystalBitmap(variant: Int, isWarm: Boolean): Bitmap {
        val size = 56
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = size * 0.5f
        val cy = size * 0.5f
        val maxR = size * 0.45f

        val coreColor = if (isWarm) Color.rgb(255, 248, 222) else Color.rgb(244, 250, 255)
        val midColor = if (isWarm) Color.rgb(255, 212, 118) else Color.rgb(212, 236, 255)
        val haloColor = if (isWarm) Color.rgb(255, 184, 72) else Color.rgb(195, 226, 255)

        // Subtle icy/amber luminous aura behind the crystal so it reads naturally on dark sky
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, maxR * 1.05f,
                intArrayOf(
                    Color.argb(if (isWarm) 125 else 78, Color.red(haloColor), Color.green(haloColor), Color.blue(haloColor)),
                    Color.argb(if (isWarm) 48 else 24, Color.red(haloColor), Color.green(haloColor), Color.blue(haloColor)),
                    Color.argb(0, Color.red(haloColor), Color.green(haloColor), Color.blue(haloColor))
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawCircle(cx, cy, maxR * 1.05f, haloPaint)

        val armPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = coreColor
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val branchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = midColor
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        // 6 symmetric dendritic axes (real hexagonal ice crystal geometry)
        for (i in 0 until 6) {
            val baseAngle = i * (PI / 3.0)
            val cosA = cos(baseAngle).toFloat()
            val sinA = sin(baseAngle).toFloat()

            // Main radial shaft
            armPaint.strokeWidth = when (variant) {
                2 -> 2.4f
                1 -> 1.85f
                else -> 2.1f
            }
            c.drawLine(cx, cy, cx + cosA * maxR, cy + sinA * maxR, armPaint)

            // Symmetric 60-degree side dendrites along each arm
            val branchSpecs = when (variant) {
                0 -> arrayOf(floatArrayOf(0.42f, 0.34f, 1.55f), floatArrayOf(0.72f, 0.24f, 1.35f))
                1 -> arrayOf(
                    floatArrayOf(0.32f, 0.30f, 1.35f),
                    floatArrayOf(0.58f, 0.28f, 1.25f),
                    floatArrayOf(0.80f, 0.18f, 1.10f)
                )
                else -> arrayOf(floatArrayOf(0.48f, 0.36f, 1.75f), floatArrayOf(0.76f, 0.20f, 1.35f))
            }

            for (spec in branchSpecs) {
                val originR = maxR * spec[0]
                val branchLen = maxR * spec[1]
                branchPaint.strokeWidth = spec[2]
                val ox = cx + cosA * originR
                val oy = cy + sinA * originR

                val leftAngle = baseAngle - PI / 3.0
                val rightAngle = baseAngle + PI / 3.0
                c.drawLine(ox, oy, ox + cos(leftAngle).toFloat() * branchLen, oy + sin(leftAngle).toFloat() * branchLen, branchPaint)
                c.drawLine(ox, oy, ox + cos(rightAngle).toFloat() * branchLen, oy + sin(rightAngle).toFloat() * branchLen, branchPaint)
            }
        }

        // Delicate inner hexagonal ice plate
        val hexR = maxR * (if (variant == 2) 0.28f else 0.20f)
        branchPaint.strokeWidth = 1.4f
        branchPaint.color = coreColor
        for (i in 0 until 6) {
            val a1 = i * (PI / 3.0)
            val a2 = ((i + 1) % 6) * (PI / 3.0)
            c.drawLine(
                cx + cos(a1).toFloat() * hexR, cy + sin(a1).toFloat() * hexR,
                cx + cos(a2).toFloat() * hexR, cy + sin(a2).toFloat() * hexR,
                branchPaint
            )
        }

        // Crisp crystalline center sparkle
        val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = coreColor
            style = Paint.Style.FILL
        }
        c.drawCircle(cx, cy, 2.6f, centerPaint)
        return bmp
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val isLandscape = w >= h * 1.05f
        loadBackgroundBitmapsIfNeeded(w, h, isLandscape)

        fullScreenRect.set(0f, 0f, w.toFloat(), h.toFloat())
        cachedCardTop = -1f
        cachedCardH = -1f
        cachedClockR = -1f
        buildPrebakedOverlayBitmaps(isLandscape)

        initSnowflakes(w.toFloat(), h.toFloat())
        initFireplaceEmbers(w.toFloat(), h.toFloat())
    }

    /**
     * Pre-bakes scrim + vignette into tiny 256x144 (or 144x256) ARGB bitmaps.
     * GPU bilinear upscaling produces an identical silky gradient while halving 4K overdraw!
     */
    private fun buildPrebakedOverlayBitmaps(isLandscape: Boolean) {
        scrimVignetteOverlay?.recycle()
        fireplaceOverlay?.recycle()

        val ow = if (isLandscape) 256 else 144
        val oh = if (isLandscape) 144 else 256
        val fw = ow.toFloat()
        val fh = oh.toFloat()

        val vPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                fw * 0.5f, fh * 0.5f, max(fw, fh) * 0.72f,
                intArrayOf(
                    Color.argb(0, 0, 0, 0),
                    Color.argb(40, 2, 6, 18),
                    Color.argb(140, 2, 5, 15)
                ),
                floatArrayOf(0.45f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = if (isLandscape) {
                LinearGradient(
                    fw * 0.36f, 0f, fw, 0f,
                    intArrayOf(
                        Color.argb(0, 3, 9, 24),
                        Color.argb(72, 3, 9, 24),
                        Color.argb(95, 3, 9, 24)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            } else {
                LinearGradient(
                    0f, 0f, 0f, fh * 0.52f,
                    intArrayOf(
                        Color.argb(95, 3, 9, 24),
                        Color.argb(60, 3, 9, 24),
                        Color.argb(0, 3, 9, 24)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
        }

        val fPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, fh * 0.50f,
                intArrayOf(
                    Color.argb(150, 12, 6, 4),
                    Color.argb(85, 12, 6, 4),
                    Color.argb(0, 12, 6, 4)
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }

        val mainBmp = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        Canvas(mainBmp).apply {
            drawRect(0f, 0f, fw, fh, sPaint)
            drawRect(0f, 0f, fw, fh, vPaint)
        }
        scrimVignetteOverlay = mainBmp

        val fpBmp = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        Canvas(fpBmp).apply {
            drawRect(0f, 0f, fw, fh, fPaint)
            drawRect(0f, 0f, fw, fh, vPaint)
        }
        fireplaceOverlay = fpBmp
    }

    private fun initFireplaceEmbers(w: Float, h: Float) {
        embers.clear()
        val scale = (min(w, h) / 720f).coerceAtLeast(0.65f)
        val palette = intArrayOf(
            Color.parseColor("#FFD166"),
            Color.parseColor("#FF9F1C"),
            Color.parseColor("#FFE8A3"),
            Color.parseColor("#FF7B29")
        )
        repeat(32) { i ->
            embers.add(
                FireplaceEmber(
                    x = w * (0.18f + random.nextFloat() * 0.64f),
                    y = h * (0.45f + random.nextFloat() * 0.55f),
                    speedY = (24f + random.nextFloat() * 44f) * scale,
                    driftAmp = (10f + random.nextFloat() * 22f) * scale,
                    driftSpeed = 1.0f + random.nextFloat() * 1.8f,
                    phase = random.nextFloat() * (2f * PI.toFloat()),
                    radius = (1.6f + random.nextFloat() * 2.4f) * scale,
                    color = palette[i % palette.size]
                )
            )
        }
    }

    private fun loadBackgroundBitmapsIfNeeded(w: Int, h: Int, isLandscape: Boolean) {
        if (loadedIsLandscape == isLandscape && winterBitmap != null && midnightBitmap != null && fireplacePosterBitmap != null) return
        loadedIsLandscape = isLandscape

        winterBitmap?.recycle()
        midnightBitmap?.recycle()
        fireplacePosterBitmap?.recycle()

        val winterRes = if (isLandscape) R.drawable.bg_winter_landscape else R.drawable.bg_winter_portrait
        val jerusalemRes = if (isLandscape) R.drawable.bg_jerusalem_landscape else R.drawable.bg_jerusalem_portrait

        winterBitmap = decodeSampledBitmap(winterRes, min(w, 1920), min(h, 1920))
        midnightBitmap = decodeSampledBitmap(jerusalemRes, min(w, 1920), min(h, 1920))
        fireplacePosterBitmap = decodeSampledBitmap(R.drawable.bg_fireplace_poster, min(w, 1280), min(h, 1280))
    }

    private fun decodeSampledBitmap(resId: Int, reqW: Int, reqH: Int): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(resources, resId, opts)
            var inSample = 1
            while (opts.outWidth / (inSample * 2) >= reqW && opts.outHeight / (inSample * 2) >= reqH) {
                inSample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = inSample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeResource(resources, resId, decodeOpts)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        initCrystalSprites()
        initGlowSprites()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        winterBitmap?.recycle()
        winterBitmap = null
        midnightBitmap?.recycle()
        midnightBitmap = null
        fireplacePosterBitmap?.recycle()
        fireplacePosterBitmap = null
        warmGlowSprite?.recycle()
        warmGlowSprite = null
        amberGlowSprite?.recycle()
        amberGlowSprite = null
        darkPineDimSprite?.recycle()
        darkPineDimSprite = null
        whiteGlowSprite?.recycle()
        whiteGlowSprite = null
        scrimVignetteOverlay?.recycle()
        scrimVignetteOverlay = null
        fireplaceOverlay?.recycle()
        fireplaceOverlay = null
        for (i in coldCrystalSprites.indices) {
            coldCrystalSprites[i]?.recycle()
            coldCrystalSprites[i] = null
            warmCrystalSprites[i]?.recycle()
            warmCrystalSprites[i] = null
        }
        loadedIsLandscape = null
    }

    private fun initSnowflakes(w: Float, h: Float) {
        snowflakes.clear()
        val level = AppSettings.snowLevel
        lastAppliedSnowLevel = level
        val total = (135f * level.countFactor).toInt()
        if (total <= 0) return

        val scale = (min(w, h) / 720f).coerceAtLeast(0.65f)
        val farCutoff = (total * 0.44f).toInt()
        val midCutoff = (total * 0.84f).toInt()
        val speedBoost = if (level == SnowLevel.BLIZZARD) 1.32f else 1.0f

        repeat(total) { i ->
            val layer = when {
                i < farCutoff -> 0 // distant fine crystalline snow
                i < midCutoff -> 1 // mid-ground detailed 6-point ice crystals
                else -> 2          // near foreground crystals catching lantern light
            }
            val radius = when (layer) {
                0 -> (1.7f + random.nextFloat() * 1.7f) * scale
                1 -> (5.4f + random.nextFloat() * 4.2f) * scale
                else -> (10.5f + random.nextFloat() * 6.8f) * scale
            }
            val speedY = when (layer) {
                0 -> (22f + random.nextFloat() * 18f) * scale * speedBoost
                1 -> (44f + random.nextFloat() * 24f) * scale * speedBoost
                else -> (72f + random.nextFloat() * 34f) * scale * speedBoost
            }
            val alpha = when (layer) {
                0 -> 100 + random.nextInt(70)
                1 -> 150 + random.nextInt(75)
                else -> 105 + random.nextInt(70)
            }
            val spinDir = if (random.nextBoolean()) 1f else -1f
            val spinSpeed = spinDir * (14f + random.nextFloat() * 28f)
            snowflakes.add(
                Snowflake(
                    x = random.nextFloat() * w,
                    y = random.nextFloat() * h,
                    radius = radius,
                    speedY = speedY,
                    driftAmp = (16f + random.nextFloat() * 28f) * scale,
                    driftSpeed = 0.45f + random.nextFloat() * 0.95f,
                    phase = random.nextFloat() * (2f * PI.toFloat()),
                    alpha = alpha,
                    layer = layer,
                    rotation = random.nextFloat() * 360f,
                    spinSpeed = spinSpeed,
                    spriteIdx = i % 3
                )
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val nowMs = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs == 0L) 0.016f else ((nowMs - lastFrameMs) / 1000f).coerceIn(0f, 0.05f)
        lastFrameMs = nowMs
        elapsedSec += dt

        // High precision (every frame, 16ms) starting 5s before 23:59:00 so transition is exact!
        val highPrecision = countdownState.phase != CountdownPhase.NORMAL ||
            countdownState.isTestMode ||
            countdownState.remainingMillis <= 65_000L
        if (highPrecision || nowMs - lastCountdownCheckMs >= 150L) {
            lastCountdownCheckMs = nowMs
            countdownState = NewYearCountdownCalculator.calculate()

            // Preload chimes 10s before 23:59:00 and Israel anthem 10s before 00:00:00 for 0ms start lag!
            val rem = countdownState.remainingMillis
            if (countdownState.phase == CountdownPhase.NORMAL && rem in 60_001L..70_000L && !preloadedChimes) {
                preloadedChimes = true
                onPreloadRequested?.invoke(CountdownPhase.FINAL_MINUTE)
            } else if (countdownState.phase == CountdownPhase.NORMAL && rem > 75_000L) {
                preloadedChimes = false
                preloadedAnthem = false
            }
            if (countdownState.phase == CountdownPhase.CHIMES && rem in 1L..10_000L && !preloadedAnthem) {
                preloadedAnthem = true
                onPreloadRequested?.invoke(CountdownPhase.CELEBRATION)
            }

            reportPhaseIfChanged()

            // Refresh enabled world cities every tick (triggers mini-salute when any enabled city hits midnight!)
            if (countdownState.phase == CountdownPhase.NORMAL) {
                val nowUtc = NewYearCountdownCalculator.currentEffectiveTimeMillis()
                citySnapshots = WorldCitiesManager.getEnabledCitySnapshots(nowUtc)
                for (snap in citySnapshots) {
                    if (snap.justCelebrated) {
                        val key = "${snap.city.id}_${snap.targetYear}"
                        if (celebratedCityKeys.add(key)) {
                            cityCelebrationEndSec = elapsedSec + 22f
                            spawnFireworkBurst(w * 0.58f, h * 0.22f, isLarge = true)
                            onCityNewYearArrived?.invoke(snap)
                        }
                    }
                }
            }
        }

        val isLandscape = w >= h * 1.05f
        val phase = countdownState.phase

        // Smooth crossfade to night Jerusalem during 23:59 & anthem, and to live HD fireplace when selected or post-anthem
        val fireplaceTarget = if (shouldUseFireplaceScene(phase)) 1f else 0f
        fireplaceBlend += (fireplaceTarget - fireplaceBlend) * min(1f, dt * 1.9f)
        val outdoorWeight = (1f - fireplaceBlend).coerceIn(0f, 1f)

        val targetBlend = if (phase == CountdownPhase.NORMAL) 0f else 1f
        midnightSceneBlend += (targetBlend - midnightSceneBlend) * min(1f, dt * 1.8f)

        // 1. Photorealistic cinematic background (fades transparently to reveal live HD fireplace video underneath!)
        drawCinematicBackground(canvas, w, h, outdoorWeight)

        // 2. Subtle twinkling on exact painted tree garlands, classic 5-point star glow & street lamp
        val winterSceneWeight = ((1f - midnightSceneBlend) * outdoorWeight).coerceIn(0f, 1f)
        if (winterSceneWeight > 0.05f) {
            drawTreeGarlandsAndLantern(canvas, w, h, isLandscape, winterSceneWeight)
        }

        // 3. Realistic lush fireworks in the night sky (celebration during anthem, city midnight, or manual preview)
        val citySaluteActive = elapsedSec < cityCelebrationEndSec && phase == CountdownPhase.NORMAL
        val anthemFireworksActive = phase == CountdownPhase.CELEBRATION && !isAfterAnthemFireplaceMode
        val showFireworks = anthemFireworksActive || fireworksPreviewEnabled || citySaluteActive
        val rapidFireworks = anthemFireworksActive || citySaluteActive
        updateAndDrawFireworks(canvas, w, h, dt, showFireworks, rapidFireworks)

        // 4. Single-pass pre-baked scrim + vignette overlay (zero per-pixel shader overhead on 4K TVs!)
        val overlayBmp = if (phase == CountdownPhase.CELEBRATION && fireplaceBlend > 0.5f) {
            fireplaceOverlay
        } else {
            scrimVignetteOverlay
        }
        if (overlayBmp != null) {
            bgPaint.alpha = 255
            canvas.drawBitmap(overlayBmp, null, fullScreenRect, bgPaint)
        }

        // 4.5. Vivid shooting stars drawn ABOVE scrim & vignette (outdoor sky only)
        if (outdoorWeight > 0.2f) {
            updateAndDrawShootingStars(canvas, w, h, dt)
        }

        // 4.6. Cozy drifting warm embers when the live fireplace scene is visible
        if (fireplaceBlend > 0.12f) {
            updateAndDrawFireplaceEmbers(canvas, w, h, dt, fireplaceBlend)
        }

        // 5. Phase-specific Countdown / Kremlin Clock / Midnight Celebration overlay
        when (phase) {
            CountdownPhase.NORMAL -> drawNormalCountdownPanel(canvas, w, h, isLandscape)
            CountdownPhase.FINAL_MINUTE -> drawFinalMinutePanel(canvas, w, h, isLandscape)
            CountdownPhase.CHIMES -> drawChimesPanel(canvas, w, h, isLandscape)
            CountdownPhase.CELEBRATION -> drawCelebrationPanel(canvas, w, h, isLandscape)
        }

        // 6. Realistic rotating 6-point crystal snowflakes (outdoor winter/Jerusalem scenes only)
        if (outdoorWeight > 0.12f) {
            updateAndDrawSnow(canvas, w, h, dt, isLandscape, winterSceneWeight)
        }

        // 7. Test-mode badge
        if (countdownState.isTestMode) {
            drawTestBadge(canvas, w, h)
        }

        postInvalidateOnAnimation()
    }

    private fun drawCinematicBackground(canvas: Canvas, w: Float, h: Float, outdoorWeight: Float) {
        // When live fireplace TextureView is rendering underneath, leave background transparent so video shows through!
        val showLiveVideo = isFireplaceVideoRendering && fireplaceBlend > 0.01f
        if (!showLiveVideo) {
            canvas.drawColor(Color.parseColor("#040817"))
        } else if (outdoorWeight > 0.01f) {
            bgFillPaint.color = Color.argb((outdoorWeight * 255f).toInt().coerceIn(0, 255), 4, 8, 23)
            canvas.drawRect(0f, 0f, w, h, bgFillPaint)
        }

        // Very gentle breathing zoom (1.00 .. 1.032) & micro pan for living-video feel
        val zoom = 1.016f + 0.016f * sin(elapsedSec * 0.12f)
        val panX = w * 0.006f * sin(elapsedSec * 0.09f)
        val panY = h * 0.005f * cos(elapsedSec * 0.11f)

        winterBgMatrixReady = false
        if (outdoorWeight > 0.01f) {
            winterBitmap?.let { bmp ->
                if (midnightSceneBlend < 0.995f) {
                    bgPaint.alpha = ((1f - midnightSceneBlend) * outdoorWeight * 255f).toInt().coerceIn(0, 255)
                    drawCenterCropBitmap(canvas, bmp, w, h, zoom, panX, panY)
                    winterBgMatrix.set(bgMatrix)
                    winterBgMatrixReady = true
                }
            }

            midnightBitmap?.let { bmp ->
                if (midnightSceneBlend > 0.005f) {
                    bgPaint.alpha = (midnightSceneBlend * outdoorWeight * 255f).toInt().coerceIn(0, 255)
                    drawCenterCropBitmap(canvas, bmp, w, h, zoom, -panX, panY)
                }
            }
        }

        // Seamless instant poster frame while hardware video decoder warms up (first ~50ms)
        if (!isFireplaceVideoRendering && fireplaceBlend > 0.01f) {
            fireplacePosterBitmap?.let { bmp ->
                bgPaint.alpha = (fireplaceBlend * 255f).toInt().coerceIn(0, 255)
                drawCenterCropBitmap(canvas, bmp, w, h, 1.0f, 0f, 0f)
            }
        }
        bgPaint.alpha = 255
    }

    private fun updateAndDrawFireplaceEmbers(
        canvas: Canvas,
        w: Float,
        h: Float,
        dt: Float,
        visibilityFactor: Float
    ) {
        val emberSprite = amberGlowSprite
        for (i in 0 until embers.size) {
            val e = embers[i]
            e.y -= e.speedY * dt
            if (e.y < h * 0.15f) {
                e.y = h * (0.78f + random.nextFloat() * 0.22f)
                e.x = w * (0.20f + random.nextFloat() * 0.60f)
            }
            val lifeFade = ((e.y - h * 0.15f) / (h * 0.65f)).coerceIn(0f, 1f)
            val flicker = 0.55f + 0.45f * sin(elapsedSec * 5.2f + e.phase)
            val alpha = (lifeFade * flicker * 185f * visibilityFactor).toInt().coerceIn(0, 210)
            if (alpha < 10) continue

            val drawX = e.x + sin(elapsedSec * e.driftSpeed + e.phase) * e.driftAmp
            drawGlowSprite(canvas, emberSprite, drawX, e.y, e.radius * 3.2f, (alpha * 0.75f).toInt())

            snowPaint.color = Color.rgb(255, 245, 200)
            snowPaint.alpha = alpha
            canvas.drawCircle(drawX, e.y, e.radius * 0.7f, snowPaint)
        }
        snowPaint.color = Color.WHITE
    }

    private fun drawCenterCropBitmap(
        canvas: Canvas,
        bmp: Bitmap,
        w: Float,
        h: Float,
        extraZoom: Float,
        panX: Float,
        panY: Float
    ) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f) return

        val scale = max(w / bw, h / bh) * extraZoom
        val dx = (w - bw * scale) * 0.5f + panX
        val dy = (h - bh * scale) * 0.5f + panY

        bgMatrix.reset()
        bgMatrix.setScale(scale, scale)
        bgMatrix.postTranslate(dx, dy)
        canvas.drawBitmap(bmp, bgMatrix, bgPaint)
    }

    private fun mapWinterImagePoint(u: Float, v: Float, w: Float, h: Float, out: FloatArray) {
        val bmp = winterBitmap
        if (bmp != null && winterBgMatrixReady) {
            out[0] = u * bmp.width.toFloat()
            out[1] = v * bmp.height.toFloat()
            winterBgMatrix.mapPoints(out)
        } else {
            out[0] = u * w
            out[1] = v * h
        }
    }

    private fun drawTreeGarlandsAndLantern(
        canvas: Canvas,
        w: Float,
        h: Float,
        isLandscape: Boolean,
        visibilityFactor: Float
    ) {
        val minDim = min(w, h)

        // Pixel-exact coordinates mapped through winterBgMatrix so lights stay locked to the photo
        val starU = if (isLandscape) 0.2352f else 0.6528f
        val starV = if (isLandscape) 0.1272f else 0.4364f
        mapWinterImagePoint(starU, starV, w, h, mappedPoint)
        val starX = mappedPoint[0]
        val starY = mappedPoint[1]

        val lampU = if (isLandscape) 0.3916f else 0.1820f
        val lampV = if (isLandscape) 0.3657f else 0.5354f
        mapWinterImagePoint(lampU, lampV, w, h, mappedPoint)
        val lampX = mappedPoint[0]
        val lampY = mappedPoint[1]

        // A. Vintage street lamp gentle breathing glow & delicate misty downward beam (zero shader allocations!)
        val lampBreath = 0.90f + 0.10f * sin(elapsedSec * 1.6f)
        val lampHaloR = minDim * (if (isLandscape) 0.20f else 0.24f) * lampBreath
        drawGlowSprite(
            canvas, amberGlowSprite, lampX, lampY, lampHaloR,
            (110f * visibilityFactor * lampBreath).toInt().coerceIn(0, 128)
        )

        val beamDropY = lampY + h * (if (isLandscape) 0.24f else 0.18f)
        val beamCenterX = lampX + (if (isLandscape) w * 0.055f else 0f)
        val beamR = minDim * (if (isLandscape) 0.28f else 0.30f)
        drawGlowSprite(
            canvas, amberGlowSprite, beamCenterX, beamDropY, beamR,
            (46f * visibilityFactor * lampBreath).toInt().coerceIn(0, 58)
        )

        // B. Natural dim-and-bloom twinkle locked pixel-precisely to the 58 painted bulbs on the tree
        // Uses pre-rendered 64x64 sprites -> zero GPU RadialGradient compilations per frame!
        val bulbs = if (isLandscape) landscapeGarlandLights else portraitGarlandLights
        for (i in 0 until bulbs.size) {
            val g = bulbs[i]
            val wave = sin(elapsedSec * g.speed + g.phase) // -1.0 (dim) .. +1.0 (bright)
            if (kotlin.math.abs(wave) < 0.08f) continue

            mapWinterImagePoint(g.u, g.v, w, h, mappedPoint)
            val cx = mappedPoint[0]
            val cy = mappedPoint[1]
            val baseR = minDim * g.sizeFactor

            if (wave < 0f) {
                // Softly dim the painted bulb into dark pine shadow so it realistically fades down
                val dimAlpha = ((-wave) * 190f * visibilityFactor).toInt().coerceIn(0, 195)
                drawGlowSprite(canvas, darkPineDimSprite, cx, cy, baseR * 1.12f, dimAlpha)
            } else {
                // Softly bloom the painted bulb with a warm incandescent sprite halo
                val glowR = baseR * (1.20f + 0.65f * wave)
                val centerAlpha = (wave * 160f * visibilityFactor).toInt().coerceIn(0, 170)
                val sprite = if (i and 1 == 0) warmGlowSprite else amberGlowSprite
                drawGlowSprite(canvas, sprite, cx, cy, glowR, centerAlpha)

                // Subtle filament sparkle + delicate lens glint only at peak brightness
                if (wave > 0.55f) {
                    val peak = (wave - 0.55f) / 0.45f
                    snowPaint.color = Color.rgb(255, 251, 232)
                    snowPaint.alpha = (peak * 185f * visibilityFactor).toInt().coerceIn(0, 195)
                    canvas.drawCircle(cx, cy, (glowR * 0.20f).coerceAtLeast(1.4f), snowPaint)

                    val arm = glowR * 0.62f * peak
                    snowPaint.alpha = (peak * 120f * visibilityFactor).toInt().coerceIn(0, 130)
                    snowPaint.strokeWidth = (minDim * 0.0014f).coerceIn(0.9f, 1.5f)
                    canvas.drawLine(cx - arm, cy, cx + arm, cy, snowPaint)
                    canvas.drawLine(cx, cy - arm, cx, cy + arm, snowPaint)
                }
            }
        }

        // C. Subtle warm golden breathing glow on the classic 5-pointed treetop star
        val starPulse = 0.75f + 0.25f * sin(elapsedSec * 1.9f)
        val starGlowR = minDim * (if (isLandscape) 0.072f else 0.082f) * (0.94f + 0.10f * starPulse)
        drawGlowSprite(
            canvas, warmGlowSprite, starX, starY, starGlowR,
            (95f * visibilityFactor * starPulse).toInt().coerceIn(0, 110)
        )

        snowPaint.color = Color.WHITE
    }

    private fun ensureYearStringsCached(targetYear: Int) {
        if (cachedTargetYear == targetYear) return
        cachedTargetYear = targetYear
        cachedTitleRu = "До $targetYear года"
        cachedTitleHe = "עד שנת $targetYear"
        cachedFinalSubRu = "Загадайте желание — скоро $targetYear год!"
        cachedCelebrationRu = "С Новым $targetYear годом!"
        cachedCelebrationHe = "שנה אזרחית טובה $targetYear!"
    }

    /**
     * Phase 1: NORMAL — Sleek broadcast-grade glassmorphism timer (Russian + Hebrew)
     */
    private fun drawNormalCountdownPanel(canvas: Canvas, w: Float, h: Float, isLandscape: Boolean) {
        val panelLeft = if (isLandscape) w * 0.43f else w * 0.05f
        val panelRight = if (isLandscape) w * 0.94f else w * 0.95f
        val panelW = panelRight - panelLeft
        val panelCenterX = (panelLeft + panelRight) * 0.5f

        val state = countdownState
        ensureYearStringsCached(state.targetYear)

        val titleSize = (panelW * (if (isLandscape) 0.080f else 0.078f)).coerceIn(24f, 76f)
        val heTitleSize = (titleSize * 0.62f).coerceIn(18f, 48f)
        val subSize = (titleSize * 0.32f).coerceIn(12f, 25f)

        headerPaint.textSize = titleSize
        hebrewAccentPaint.textSize = heTitleSize
        subHeaderPaint.textSize = subSize
        hebrewSubPaint.textSize = subSize

        val cardGap = panelW * 0.026f
        val cardW = (panelW - cardGap * 3f) / 4f
        val cardH = (cardW * (if (isLandscape) 1.14f else 1.24f)).coerceAtMost(h * 0.29f)

        val titleY = if (isLandscape) h * 0.20f else h * 0.080f
        drawTextFastShadow(canvas, cachedTitleRu, panelCenterX, titleY, headerPaint, 3.0f)

        val heTitleY = titleY + heTitleSize * 1.28f
        drawTextFastShadow(canvas, cachedTitleHe, panelCenterX, heTitleY, hebrewAccentPaint, 2.5f)

        val subRuY = heTitleY + subSize * 1.48f
        drawTextFastShadow(canvas, "С наступающим Новым годом и Рождеством", panelCenterX, subRuY, subHeaderPaint, 2.0f)

        val subHeY = subRuY + subSize * 1.38f
        drawTextFastShadow(canvas, "שנה אזרחית טובה ומאושרת!", panelCenterX, subHeY, hebrewSubPaint, 2.0f)

        // Update formatted countdown strings ONLY once per second (zero per-frame String allocations!)
        val timeKey = ((state.days * 24L + state.hours) * 60L + state.minutes) * 60L + state.seconds
        if (timeKey != cachedTimeKey) {
            cachedTimeKey = timeKey
            cachedDigits[0] = if (state.days >= 100) state.days.toString() else String.format(Locale.US, "%02d", state.days)
            cachedDigits[1] = String.format(Locale.US, "%02d", state.hours)
            cachedDigits[2] = String.format(Locale.US, "%02d", state.minutes)
            cachedDigits[3] = String.format(Locale.US, "%02d", state.seconds)
            cachedLabelsRu[0] = NewYearCountdownCalculator.pluralRu(state.days, "ДЕНЬ", "ДНЯ", "ДНЕЙ")
            cachedLabelsRu[1] = NewYearCountdownCalculator.pluralRu(state.hours, "ЧАС", "ЧАСА", "ЧАСОВ")
            cachedLabelsRu[2] = NewYearCountdownCalculator.pluralRu(state.minutes, "МИНУТА", "МИНУТЫ", "МИНУТ")
            cachedLabelsRu[3] = NewYearCountdownCalculator.pluralRu(state.seconds, "СЕКУНДА", "СЕКУНДЫ", "СЕКУНД")
        }

        val cardsTop = subHeY + subSize * 1.05f
        val cornerR = cardW * 0.14f
        cardBorderPaint.strokeWidth = (cardW * 0.016f).coerceIn(1.2f, 3.2f)

        // Cache vertical glass highlight shader across frames (same Y for all 4 cards!)
        if (cachedCardTop != cardsTop || cachedCardH != cardH) {
            cachedCardTop = cardsTop
            cachedCardH = cardH
            cardHighlightPaint.shader = LinearGradient(
                0f, cardsTop, 0f, cardsTop + cardH * 0.45f,
                Color.argb(38, 255, 255, 255),
                Color.argb(0, 255, 255, 255),
                Shader.TileMode.CLAMP
            )
        }

        val digitSize = (cardW * 0.45f).coerceAtMost(cardH * 0.42f)
        val labelSize = (cardW * 0.130f).coerceIn(10f, 21f)
        val heLabelSize = (cardW * 0.135f).coerceIn(10f, 22f)
        digitPaint.textSize = digitSize
        labelPaint.textSize = labelSize
        hebrewSubPaint.textSize = heLabelSize

        for (i in 0 until 4) {
            val left = panelLeft + i * (cardW + cardGap)
            val right = left + cardW
            val bottom = cardsTop + cardH
            reusableRect.set(left, cardsTop, right, bottom)

            canvas.drawRoundRect(reusableRect, cornerR, cornerR, cardBgPaint)
            canvas.drawRoundRect(reusableRect, cornerR, cornerR, cardHighlightPaint)
            canvas.drawRoundRect(reusableRect, cornerR, cornerR, cardBorderPaint)

            val cx = (left + right) * 0.5f
            drawTextFastShadow(canvas, cachedDigits[i], cx, cardsTop + cardH * 0.49f, digitPaint, 2.5f)
            canvas.drawText(cachedLabelsRu[i], cx, cardsTop + cardH * 0.73f, labelPaint)
            canvas.drawText(labelsHe[i], cx, cardsTop + cardH * 0.90f, hebrewSubPaint)
        }

        // Optional World Cities mini-countdown badges below the main cards
        if (citySnapshots.isNotEmpty()) {
            drawWorldCitiesRow(canvas, panelLeft, panelRight, cardsTop + cardH + subSize * 1.15f, h, isLandscape)
        }
    }

    private fun drawWorldCitiesRow(
        canvas: Canvas,
        panelLeft: Float,
        panelRight: Float,
        topY: Float,
        screenH: Float,
        isLandscape: Boolean
    ) {
        val snaps = citySnapshots
        if (snaps.isEmpty()) return

        val panelW = panelRight - panelLeft
        val maxPerRow = 3
        val rowCount = (snaps.size + maxPerRow - 1) / maxPerRow
        val gap = panelW * 0.024f
        val pillH = (if (isLandscape) screenH * 0.114f else screenH * 0.068f).coerceIn(48f, 96f)
        val cornerR = pillH * 0.24f

        cityCardBorderPaint.strokeWidth = 1.8f
        val nameSize = (pillH * 0.30f).coerceIn(13f, 26f)
        val timeSize = (pillH * 0.36f).coerceIn(15f, 32f)
        cityNamePaint.textSize = nameSize
        cityTimePaint.textSize = timeSize

        var idx = 0
        for (row in 0 until rowCount) {
            val itemsInRow = min(maxPerRow, snaps.size - idx)
            val pillW = (panelW - gap * (itemsInRow - 1)) / itemsInRow
            val rowTop = topY + row * (pillH + gap * 0.90f)
            if (rowTop + pillH > screenH * 0.91f) break

            for (col in 0 until itemsInRow) {
                val snap = snaps[idx++]
                val left = panelLeft + col * (pillW + gap)
                val right = left + pillW
                val bottom = rowTop + pillH
                reusableRect.set(left, rowTop, right, bottom)

                val bg = if (snap.isNewYearDay) cityCardHighlightBgPaint else cityCardBgPaint
                canvas.drawRoundRect(reusableRect, cornerR, cornerR, bg)
                canvas.drawRoundRect(reusableRect, cornerR, cornerR, cityCardBorderPaint)

                val cx = (left + right) * 0.5f
                val cityHeader = "${snap.city.shortNameRu} · ${snap.utcOffsetDisplay}"
                canvas.drawText(cityHeader, cx, rowTop + pillH * 0.40f, cityNamePaint)
                drawTextFastShadow(canvas, snap.formattedRemaining, cx, rowTop + pillH * 0.83f, cityTimePaint, 1.8f)
            }
        }
    }

    /**
     * Phase 2: FINAL_MINUTE (23:59:00 -> 23:59:19) — Real 4-quarter chimes melody (Russian + Hebrew)
     */
    private fun drawFinalMinutePanel(canvas: Canvas, w: Float, h: Float, isLandscape: Boolean) {
        val panelLeft = if (isLandscape) w * 0.44f else w * 0.06f
        val panelRight = w * 0.94f
        val panelW = panelRight - panelLeft
        val panelCenterX = (panelLeft + panelRight) * 0.5f

        val state = countdownState
        ensureYearStringsCached(state.targetYear)
        val remSecFloat = state.remainingMillis / 1000f

        val titleSize = (panelW * 0.062f).coerceIn(21f, 54f)
        val heTitleSize = (titleSize * 0.62f).coerceIn(15f, 34f)
        val subSize = (titleSize * 0.42f).coerceIn(12f, 23f)

        headerPaint.textSize = titleSize
        hebrewAccentPaint.textSize = heTitleSize
        subHeaderPaint.textSize = subSize
        hebrewSubPaint.textSize = subSize

        val clockR: Float
        val clockCx: Float
        val clockCy: Float
        if (isLandscape) {
            clockR = min(panelW * 0.24f, h * 0.21f)
            clockCx = panelCenterX
            clockCy = h * 0.54f
            val y1 = h * 0.12f
            drawTextFastShadow(canvas, "ПЕРЕЗВОН КУРАНТОВ", panelCenterX, y1, headerPaint, 3.0f)
            drawTextFastShadow(canvas, "הדקה האחרונה של השנה", panelCenterX, y1 + heTitleSize * 1.32f, hebrewAccentPaint, 2.5f)
            drawTextFastShadow(canvas, cachedFinalSubRu, panelCenterX, y1 + heTitleSize * 1.32f + subSize * 1.48f, subHeaderPaint, 2.0f)
        } else {
            clockR = min(panelW * 0.25f, h * 0.125f)
            clockCx = panelCenterX
            clockCy = h * 0.30f
            val y1 = h * 0.068f
            drawTextFastShadow(canvas, "ПЕРЕЗВОН КУРАНТОВ", panelCenterX, y1, headerPaint, 3.0f)
            drawTextFastShadow(canvas, "הדקה האחרונה של השנה", panelCenterX, y1 + heTitleSize * 1.28f, hebrewAccentPaint, 2.5f)
            drawTextFastShadow(canvas, cachedFinalSubRu, panelCenterX, y1 + heTitleSize * 1.28f + subSize * 1.42f, subHeaderPaint, 2.0f)
        }

        val shimmer = 0.18f + 0.15f * sin(elapsedSec * 4.2f)
        drawRealisticKremlinClock(canvas, clockCx, clockCy, clockR, remSecFloat, strikePulse = shimmer)

        val bigNumSize = (clockR * 0.44f).coerceIn(24f, 56f)
        digitPaint.textSize = bigNumSize
        val totalRemSec = ((state.remainingMillis + 999L) / 1000L).coerceIn(1L, 60L)
        val formattedTime = if (totalRemSec >= 60L) "01:00" else String.format(Locale.US, "00:%02d", totalRemSec)
        val numY = clockCy + clockR + bigNumSize * 1.08f
        drawTextFastShadow(canvas, formattedTime, clockCx, numY, digitPaint, 2.5f)
        drawTextFastShadow(canvas, "הביעו משאלה!", clockCx, numY + subSize * 1.45f, hebrewSubPaint, 2.0f)
    }

    /**
     * Phase 3: CHIMES (23:59:19 -> 00:00:00) — Real 12 strokes (Russian + Hebrew)
     */
    private fun drawChimesPanel(canvas: Canvas, w: Float, h: Float, isLandscape: Boolean) {
        val panelLeft = if (isLandscape) w * 0.44f else w * 0.06f
        val panelRight = w * 0.94f
        val panelW = panelRight - panelLeft
        val panelCenterX = (panelLeft + panelRight) * 0.5f

        val state = countdownState
        val remSecFloat = state.remainingMillis / 1000f
        val elapsedInMinute = (60f - remSecFloat).coerceIn(0f, 60f)
        val sinceFirstStroke = (elapsedInMinute - chimesStartElapsedSec).coerceAtLeast(0f)

        val strokeIdx = (sinceFirstStroke / chimeStrokeIntervalSec).toInt().coerceIn(0, 11)
        val strokeNumber = strokeIdx + 1 // 1..12
        val fracInStroke = ((sinceFirstStroke - strokeIdx * chimeStrokeIntervalSec) / chimeStrokeIntervalSec).coerceIn(0f, 1f)
        val strikePulse = (1f - (fracInStroke * 2.1f)).coerceIn(0f, 1f)

        val clockR: Float
        val clockCx: Float
        val clockCy: Float
        if (isLandscape) {
            clockR = min(panelW * 0.24f, h * 0.21f)
            clockCx = panelCenterX
            clockCy = h * 0.50f
        } else {
            clockR = min(panelW * 0.25f, h * 0.122f)
            clockCx = panelCenterX
            clockCy = h * 0.28f
        }

        val titleSize = (panelW * 0.064f).coerceIn(22f, 56f)
        val heTitleSize = (titleSize * 0.60f).coerceIn(15f, 34f)
        headerPaint.textSize = titleSize
        hebrewAccentPaint.textSize = heTitleSize

        val titleY = if (isLandscape) h * 0.12f else h * 0.068f
        drawTextFastShadow(canvas, "БОЙ КУРАНТОВ", panelCenterX, titleY, headerPaint, 3.0f)
        drawTextFastShadow(canvas, "12 צלצולי חצות", panelCenterX, titleY + heTitleSize * 1.32f, hebrewAccentPaint, 2.5f)

        // Expanding golden bell resonance wave on every single stroke
        val ringProgress = (fracInStroke * 1.6f).coerceIn(0f, 1f)
        if (ringProgress < 1f) {
            val ringR = clockR * (1.02f + ringProgress * 0.55f)
            chimeRingPaint.strokeWidth = (clockR * 0.036f * (1f - ringProgress)).coerceAtLeast(1.2f)
            chimeRingPaint.alpha = ((1f - ringProgress) * 195f).toInt().coerceIn(0, 195)
            canvas.drawCircle(clockCx, clockCy, ringR, chimeRingPaint)
        }

        drawRealisticKremlinClock(canvas, clockCx, clockCy, clockR, remSecFloat, strikePulse = strikePulse)

        // Stroke badge (Russian + Hebrew) + crisp remaining seconds to midnight
        val strokeSize = (clockR * 0.22f).coerceIn(15f, 30f)
        val pulsedStrokeSize = strokeSize * (1f + 0.12f * strikePulse * strikePulse)
        labelPaint.textSize = pulsedStrokeSize
        hebrewSubPaint.textSize = (strokeSize * 0.96f).coerceIn(14f, 28f)

        val strokeY = clockCy + clockR + strokeSize * 1.38f
        drawTextFastShadow(canvas, "УДАР $strokeNumber ИЗ 12", clockCx, strokeY, labelPaint, 2.0f)

        val strokeHeY = strokeY + strokeSize * 1.25f
        drawTextFastShadow(canvas, "צלצול $strokeNumber מתוך 12", clockCx, strokeHeY, hebrewSubPaint, 2.0f)

        val secSize = (clockR * 0.38f).coerceIn(22f, 52f)
        digitPaint.textSize = secSize
        val totalRemSec = ((state.remainingMillis + 999L) / 1000L).coerceIn(1L, 60L)
        drawTextFastShadow(
            canvas,
            String.format(Locale.US, "00:%02d", totalRemSec),
            clockCx,
            strokeHeY + secSize * 1.15f,
            digitPaint,
            2.5f
        )
    }

    /**
     * Phase 4: CELEBRATION (00:00:00 — Happy New Year in Russian & Hebrew + Israeli Anthem / Live Fireplace!)
     */
    private fun drawCelebrationPanel(canvas: Canvas, w: Float, h: Float, isLandscape: Boolean) {
        val centeredOverFireplace = fireplaceBlend > 0.5f
        val panelLeft = when {
            centeredOverFireplace -> w * 0.06f
            isLandscape -> w * 0.42f
            else -> w * 0.05f
        }
        val panelRight = if (centeredOverFireplace) w * 0.94f else w * 0.95f
        val panelW = panelRight - panelLeft
        val panelCenterX = (panelLeft + panelRight) * 0.5f
        val panelCenterY = when {
            centeredOverFireplace && isLandscape -> h * 0.21f
            centeredOverFireplace -> h * 0.20f
            isLandscape -> h * 0.46f
            else -> h * 0.23f
        }

        val state = countdownState
        ensureYearStringsCached(state.targetYear)
        val pulse = 1f + 0.024f * sin(elapsedSec * 2.8f)

        val titleSize = (panelW * (if (centeredOverFireplace && isLandscape) 0.056f else if (isLandscape) 0.086f else 0.082f) * pulse).coerceIn(26f, 78f)
        val heTitleSize = (titleSize * 0.78f).coerceIn(22f, 64f)
        val subSize = (titleSize * 0.34f).coerceIn(13f, 27f)

        headerPaint.textSize = titleSize
        hebrewAccentPaint.textSize = heTitleSize
        subHeaderPaint.textSize = subSize
        hebrewSubPaint.textSize = subSize

        val ruTitleY = panelCenterY - titleSize * 0.55f
        drawTextFastShadow(canvas, cachedCelebrationRu, panelCenterX, ruTitleY, headerPaint, 3.5f, Color.argb(215, 0, 0, 0))

        val heTitleY = ruTitleY + heTitleSize * 1.42f
        drawTextFastShadow(canvas, cachedCelebrationHe, panelCenterX, heTitleY, hebrewAccentPaint, 3.0f, Color.argb(215, 0, 0, 0))

        val subRuY = heTitleY + subSize * 1.95f
        drawTextFastShadow(
            canvas,
            "Пусть новый год принесёт мир, счастье и надежду!",
            panelCenterX,
            subRuY,
            subHeaderPaint,
            2.2f
        )

        val subHeY = subRuY + subSize * 1.55f
        drawTextFastShadow(
            canvas,
            "שתהיה שנה של שלום, אושר ותקווה!",
            panelCenterX,
            subHeY,
            hebrewSubPaint,
            2.2f
        )
    }

    private fun drawRealisticKremlinClock(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        remainingSeconds: Float,
        strikePulse: Float
    ) {
        // Warm golden halo behind the dial (pre-rendered sprite -> zero per-frame RadialGradient!)
        val glowR = radius * (1.42f + 0.18f * strikePulse)
        drawGlowSprite(
            canvas, warmGlowSprite, cx, cy, glowR,
            (110 + (strikePulse * 95f).toInt()).coerceIn(90, 215)
        )

        // Cache clock dial & bezel shaders across frames so they are built once per layout!
        if (cachedClockCx != cx || cachedClockCy != cy || cachedClockR != radius) {
            cachedClockCx = cx
            cachedClockCy = cy
            cachedClockR = radius
            clockFacePaint.shader = RadialGradient(
                cx - radius * 0.22f, cy - radius * 0.22f, radius * 1.25f,
                intArrayOf(
                    Color.argb(242, 28, 34, 52),
                    Color.argb(245, 11, 15, 28),
                    Color.argb(250, 5, 7, 14)
                ),
                null,
                Shader.TileMode.CLAMP
            )
            clockBezelOuterPaint.shader = LinearGradient(
                cx - radius, cy - radius, cx + radius, cy + radius,
                intArrayOf(
                    Color.parseColor("#FFF0B8"),
                    Color.parseColor("#D4A138"),
                    Color.parseColor("#FFE49E"),
                    Color.parseColor("#9E711D")
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, radius, clockFacePaint)

        // Metallic gold gradient bezel
        clockBezelOuterPaint.strokeWidth = (radius * 0.064f).coerceAtLeast(3f)
        canvas.drawCircle(cx, cy, radius, clockBezelOuterPaint)

        clockBezelInnerPaint.strokeWidth = (radius * 0.018f).coerceAtLeast(1.2f)
        canvas.drawCircle(cx, cy, radius * 0.90f, clockBezelInnerPaint)
        canvas.drawCircle(cx, cy, radius * 0.56f, clockBezelInnerPaint)

        // 60 fine gold minute ticks
        for (i in 0 until 60) {
            val angle = -PI / 2.0 + i * (2.0 * PI / 60.0)
            val isHour = i % 5 == 0
            val innerF = if (isHour) 0.855f else 0.880f
            clockTickPaint.strokeWidth = (radius * (if (isHour) 0.024f else 0.011f)).coerceAtLeast(1f)
            canvas.drawLine(
                cx + (radius * innerF * cos(angle)).toFloat(),
                cy + (radius * innerF * sin(angle)).toFloat(),
                cx + (radius * 0.92f * cos(angle)).toFloat(),
                cy + (radius * 0.92f * sin(angle)).toFloat(),
                clockTickPaint
            )
        }

        // Gold Roman numerals XII..XI
        val romanSize = (radius * 0.17f).coerceIn(11f, 32f)
        clockRomanPaint.textSize = romanSize
        val numeralR = radius * 0.72f
        for (i in 0 until 12) {
            val angle = -PI / 2.0 + i * (2.0 * PI / 12.0)
            val nx = cx + (numeralR * cos(angle)).toFloat()
            val ny = cy + (numeralR * sin(angle)).toFloat() + romanSize * 0.35f
            canvas.drawText(romanNumerals[i], nx, ny, clockRomanPaint)
        }

        // Live ceremonial hands moving cleanly from 23:59:00 to 00:00:00
        val secElapsedInMin = (60f - remainingSeconds).coerceIn(0f, 60f)
        val minFrac = (59f + secElapsedInMin / 60f) / 60f
        val hourFrac = (11f + minFrac) / 12f

        val hourAngle = -PI / 2.0 + hourFrac * 2.0 * PI
        val minAngle = -PI / 2.0 + minFrac * 2.0 * PI
        val secAngle = -PI / 2.0 + (secElapsedInMin / 60.0) * 2.0 * PI

        clockHandPaint.strokeWidth = (radius * 0.056f).coerceAtLeast(3f)
        canvas.drawLine(
            cx - (radius * 0.08f * cos(hourAngle)).toFloat(),
            cy - (radius * 0.08f * sin(hourAngle)).toFloat(),
            cx + (radius * 0.44f * cos(hourAngle)).toFloat(),
            cy + (radius * 0.44f * sin(hourAngle)).toFloat(),
            clockHandPaint
        )

        clockHandPaint.strokeWidth = (radius * 0.038f).coerceAtLeast(2.2f)
        canvas.drawLine(
            cx - (radius * 0.10f * cos(minAngle)).toFloat(),
            cy - (radius * 0.10f * sin(minAngle)).toFloat(),
            cx + (radius * 0.66f * cos(minAngle)).toFloat(),
            cy + (radius * 0.66f * sin(minAngle)).toFloat(),
            clockHandPaint
        )

        clockSecondHandPaint.strokeWidth = (radius * 0.018f).coerceAtLeast(1.4f)
        canvas.drawLine(
            cx - (radius * 0.16f * cos(secAngle)).toFloat(),
            cy - (radius * 0.16f * sin(secAngle)).toFloat(),
            cx + (radius * 0.76f * cos(secAngle)).toFloat(),
            cy + (radius * 0.76f * sin(secAngle)).toFloat(),
            clockSecondHandPaint
        )

        canvas.drawCircle(cx, cy, radius * 0.062f, clockCenterPaint)
    }

    private fun drawTestBadge(canvas: Canvas, w: Float, h: Float) {
        val minDim = min(w, h)
        val textSize = (minDim * 0.025f).coerceIn(13f, 22f)
        testBadgeTextPaint.textSize = textSize
        val label = "ТЕСТ · Назад для выхода"
        val textW = testBadgeTextPaint.measureText(label)
        val padH = textSize * 0.9f
        val padV = textSize * 0.55f
        val left = w * 0.03f
        val top = h * 0.035f
        reusableRect.set(left, top, left + textW + padH * 2f, top + textSize + padV * 2f)
        canvas.drawRoundRect(reusableRect, textSize, textSize, testBadgeBgPaint)
        canvas.drawText(label, left + padH, top + padV + textSize * 0.82f, testBadgeTextPaint)
    }

    private fun updateAndDrawSnow(
        canvas: Canvas,
        w: Float,
        h: Float,
        dt: Float,
        isLandscape: Boolean,
        winterSceneWeight: Float
    ) {
        if (snowflakes.isEmpty()) return
        val minDim = min(w, h)
        // Gentle natural wind gusts (stronger in Blizzard mode)
        val windBoost = if (AppSettings.snowLevel == SnowLevel.BLIZZARD) 2.1f else 1.0f
        val windX = (14f + 18f * sin(elapsedSec * 0.28f)) * (minDim / 720f) * windBoost

        // Pixel-exact street lamp coordinates mapped via winterBgMatrix for warm snowflake illumination
        val lampU = if (isLandscape) 0.3916f else 0.1820f
        val lampV = if (isLandscape) 0.3657f else 0.5354f
        mapWinterImagePoint(lampU, lampV, w, h, mappedPoint)
        val lampX = mappedPoint[0]
        val lampY = mappedPoint[1]
        val lampGlowR = minDim * (if (isLandscape) 0.25f else 0.29f)
        val coneMaxDy = h * (if (isLandscape) 0.58f else 0.44f)
        val coneSlopeX = if (isLandscape) 0.28f else 0.04f

        for (i in 0 until snowflakes.size) {
            val flake = snowflakes[i]
            flake.y += flake.speedY * dt
            flake.x += windX * dt * (0.4f + flake.layer * 0.45f)
            flake.rotation = (flake.rotation + flake.spinSpeed * dt) % 360f
            if (flake.y - flake.radius > h) {
                flake.y = -flake.radius * 2f
                flake.x = random.nextFloat() * w
            }
            if (flake.x > w + flake.radius * 2f) flake.x -= (w + flake.radius * 4f)
            if (flake.x < -flake.radius * 2f) flake.x += (w + flake.radius * 4f)

            val drawX = flake.x + sin(elapsedSec * flake.driftSpeed + flake.phase) * flake.driftAmp

            // Compute warm illumination factor (0..1) when snowflake drifts through the vintage street lamp beam
            var lanternLit = 0f
            if (winterSceneWeight > 0.05f) {
                val dx = drawX - lampX
                val dy = flake.y - lampY
                val distSq = dx * dx + dy * dy
                val sphereLit = if (distSq < lampGlowR * lampGlowR) {
                    val normD = kotlin.math.sqrt(distSq) / lampGlowR
                    (1f - normD) * (1f - normD)
                } else {
                    0f
                }

                var coneLit = 0f
                if (dy > 0f && dy < coneMaxDy) {
                    val coneCenterX = lampX + dy * coneSlopeX
                    val coneHalfW = lampGlowR * 0.30f + dy * 0.62f
                    val distFromAxis = kotlin.math.abs(drawX - coneCenterX)
                    if (distFromAxis < coneHalfW) {
                        val radialFade = 1f - (distFromAxis / coneHalfW)
                        val verticalFade = 1f - (dy / coneMaxDy)
                        coneLit = radialFade * radialFade * (0.28f + 0.72f * verticalFade)
                    }
                }
                lanternLit = (max(sphereLit, coneLit) * winterSceneWeight).coerceIn(0f, 1f)
            }

            if (flake.layer == 0) {
                // Distant fine ice crystals: delicate sparkling cross-glints, glowing golden near the lantern
                val arm = flake.radius * (1.15f + 0.45f * lanternLit)
                snowPaint.color = if (lanternLit > 0.14f) {
                    Color.rgb(255, (246 - 24 * lanternLit).toInt(), (240 - 110 * lanternLit).toInt())
                } else {
                    Color.rgb(235, 246, 255)
                }
                snowPaint.alpha = (flake.alpha + (105f * lanternLit).toInt()).coerceIn(0, 250)
                snowPaint.strokeWidth = (flake.radius * 0.42f).coerceAtLeast(1.0f)
                canvas.drawLine(drawX - arm, flake.y, drawX + arm, flake.y, snowPaint)
                canvas.drawLine(drawX, flake.y - arm, drawX, flake.y + arm, snowPaint)
            } else {
                // Mid & near foreground: crisp rotating 6-pointed dendritic ice crystal bitmaps
                val coldBmp = coldCrystalSprites[flake.spriteIdx]
                val warmBmp = warmCrystalSprites[flake.spriteIdx]
                if (coldBmp != null && warmBmp != null) {
                    val halfBmp = coldBmp.width * 0.5f
                    val scaleFactor = (flake.radius * 2f) / coldBmp.width.toFloat()
                    crystalMatrix.reset()
                    crystalMatrix.postTranslate(-halfBmp, -halfBmp)
                    crystalMatrix.postRotate(flake.rotation)
                    crystalMatrix.postScale(scaleFactor, scaleFactor)
                    crystalMatrix.postTranslate(drawX, flake.y)

                    if (lanternLit <= 0.72f) {
                        val coldAlpha = (flake.alpha * (1f - lanternLit * 0.72f)).toInt().coerceIn(0, 255)
                        if (coldAlpha > 6) {
                            crystalPaint.alpha = coldAlpha
                            canvas.drawBitmap(coldBmp, crystalMatrix, crystalPaint)
                        }
                    }
                    if (lanternLit > 0.04f) {
                        val warmAlpha = ((flake.alpha * 0.85f + 135f) * lanternLit).toInt().coerceIn(0, 255)
                        crystalPaint.alpha = warmAlpha
                        canvas.drawBitmap(warmBmp, crystalMatrix, crystalPaint)
                    }
                }
            }
        }
        snowPaint.color = Color.WHITE
        crystalPaint.alpha = 255
        softGlowPaint.shader = null
    }

    private fun updateAndDrawShootingStars(canvas: Canvas, w: Float, h: Float, dt: Float) {
        val starsLvl = AppSettings.starsLevel
        if (starsLvl == StarsLevel.OFF) {
            shootingStars.clear()
            return
        }
        if (elapsedSec >= nextShootingStarSec) {
            val delaySpan = (starsLvl.maxDelaySec - starsLvl.minDelaySec).coerceAtLeast(0.5f)
            nextShootingStarSec = elapsedSec + starsLvl.minDelaySec + random.nextFloat() * delaySpan
            val scale = (min(w, h) / 720f).coerceAtLeast(0.75f)
            val fromLeft = random.nextBoolean()
            val startX = if (fromLeft) w * (0.10f + random.nextFloat() * 0.45f) else w * (0.48f + random.nextFloat() * 0.42f)
            val startY = h * (0.04f + random.nextFloat() * 0.24f)
            val speed = (320f + random.nextFloat() * 170f) * scale
            val angleDeg = if (fromLeft) (16f + random.nextFloat() * 18f) else (146f + random.nextFloat() * 18f)
            val rad = angleDeg * (PI / 180.0)
            shootingStars.add(
                ShootingStar(
                    x = startX,
                    y = startY,
                    vx = (cos(rad) * speed).toFloat(),
                    vy = (sin(rad) * speed).toFloat(),
                    life = 0f,
                    maxLife = 1.15f + random.nextFloat() * 0.50f,
                    tailLength = (190f + random.nextFloat() * 120f) * scale,
                    thickness = (3.2f + random.nextFloat() * 1.6f) * scale
                )
            )
        }

        if (shootingStars.isEmpty()) return

        for (i in shootingStars.size - 1 downTo 0) {
            val s = shootingStars[i]
            s.life += dt
            if (s.life >= s.maxLife) {
                shootingStars.removeAt(i)
                continue
            }
            s.x += s.vx * dt
            s.y += s.vy * dt

            val p = s.life / s.maxLife
            val fade = when {
                p < 0.16f -> p / 0.16f
                else -> (1f - (p - 0.16f) / 0.84f).coerceIn(0f, 1f)
            }
            val speedMag = kotlin.math.hypot(s.vx.toDouble(), s.vy.toDouble()).toFloat().coerceAtLeast(1f)
            val dirX = s.vx / speedMag
            val dirY = s.vy / speedMag
            val curTailLen = s.tailLength * (0.45f + 0.55f * fade)
            val tailX = s.x - dirX * curTailLen
            val tailY = s.y - dirY * curTailLen
            val midX = s.x - dirX * (curTailLen * 0.42f)
            val midY = s.y - dirY * (curTailLen * 0.42f)

            val headAlpha = (fade * 255f).toInt().coerceIn(0, 255)

            // Fast multi-segment luminous trail (zero per-frame LinearGradient allocations!)
            shootingStarPaint.color = Color.argb((headAlpha * 0.25f).toInt(), 180, 220, 255)
            shootingStarPaint.strokeWidth = s.thickness * 2.0f
            canvas.drawLine(s.x, s.y, tailX, tailY, shootingStarPaint)

            shootingStarPaint.color = Color.argb((headAlpha * 0.65f).toInt(), 255, 236, 175)
            shootingStarPaint.strokeWidth = s.thickness * 1.15f
            canvas.drawLine(s.x, s.y, midX, midY, shootingStarPaint)

            shootingStarPaint.color = Color.argb(headAlpha, 255, 255, 245)
            shootingStarPaint.strokeWidth = s.thickness * 0.70f
            canvas.drawLine(s.x, s.y, (s.x + midX) * 0.5f, (s.y + midY) * 0.5f, shootingStarPaint)

            // Bright star-head halo sprite + delicate 4-point sparkle cross
            drawGlowSprite(canvas, whiteGlowSprite, s.x, s.y, s.thickness * 5.8f, headAlpha)

            snowPaint.alpha = headAlpha
            canvas.drawCircle(s.x, s.y, s.thickness * 0.75f, snowPaint)
            val crossArm = s.thickness * 3.8f * fade
            snowPaint.strokeWidth = (s.thickness * 0.45f).coerceAtLeast(1.2f)
            canvas.drawLine(s.x - crossArm, s.y, s.x + crossArm, s.y, snowPaint)
            canvas.drawLine(s.x, s.y - crossArm, s.x, s.y + crossArm, snowPaint)
        }
    }

    private fun spawnFireworkRocket(w: Float, h: Float, large: Boolean = false) {
        val startX = w * (0.14f + random.nextFloat() * 0.72f)
        val targetY = h * (0.10f + random.nextFloat() * 0.28f)
        val scale = (min(w, h) / 720f).coerceAtLeast(0.65f)
        rockets.add(
            FireworkRocket(
                x = startX,
                y = h * 0.92f,
                targetY = targetY,
                vx = (random.nextFloat() - 0.5f) * 70f * scale,
                vy = -(560f + random.nextFloat() * 210f) * scale,
                color = fireworkPalette[random.nextInt(fireworkPalette.size)],
                isLarge = large
            )
        )
    }

    private fun spawnFireworkBurst(
        cx: Float,
        cy: Float,
        preferredColor: Int? = null,
        isLarge: Boolean = true,
        styleOverride: Int? = null
    ) {
        val primary = preferredColor ?: fireworkPalette[random.nextInt(fireworkPalette.size)]
        val secondary = fireworkPalette[random.nextInt(fireworkPalette.size)]
        val scale = (min(width, height) / 720f).coerceAtLeast(0.65f)
        val style = styleOverride ?: random.nextInt(4) // 0=chrysanthemum, 1=double ring, 2=golden willow, 3=festive bouquet

        // Notify Audio Engine for gentle stereo-panned distant firework SFX
        val panNorm = if (width > 0) (cx / width.toFloat()).coerceIn(0f, 1f) else 0.5f
        val isCrackle = (style == 2 || style == 0)
        onFireworkBurst?.invoke(panNorm, isCrackle, isLarge)

        // Bright atmospheric glow flash on the night sky
        skyFlashes.add(
            SkyFlash(
                x = cx,
                y = cy,
                maxR = (if (isLarge) 210f else 145f) * scale,
                color = if (style == 2) Color.parseColor("#FFD166") else primary,
                life = 0f,
                maxLife = if (isLarge) 0.48f else 0.35f
            )
        )

        val fwLvl = AppSettings.fireworksLevel
        val sizeBoost = (if (isLarge) 1.25f else 0.95f) * (0.85f + 0.15f * fwLvl.sparkMultiplier)
        val countMult = fwLvl.sparkMultiplier

        when (style) {
            1 -> {
                // Double Ring Crown: wide outer ring + bright inner gold/white ring
                val outerCount = ((if (isLarge) 64 else 48) * countMult).toInt().coerceIn(28, 96)
                val outerSpeed = (235f + random.nextFloat() * 55f) * scale * sizeBoost
                for (i in 0 until outerCount) {
                    val angle = (2.0 * PI * i / outerCount) + (random.nextDouble() - 0.5) * 0.06
                    val sp = outerSpeed * (0.94f + random.nextFloat() * 0.12f)
                    sparks.add(
                        FireworkSpark(
                            x = cx, y = cy,
                            vx = (cos(angle) * sp).toFloat(), vy = (sin(angle) * sp).toFloat(),
                            life = 0f, maxLife = 1.55f + random.nextFloat() * 0.55f,
                            color = primary, size = (2.0f + random.nextFloat() * 1.4f) * scale,
                            glitter = i % 2 == 0, trailFactor = 0.070f, dragFactor = 1.45f
                        )
                    )
                }
                val innerCount = 34
                val innerSpeed = outerSpeed * 0.54f
                for (i in 0 until innerCount) {
                    val angle = (2.0 * PI * i / innerCount) + (random.nextDouble() - 0.5) * 0.08
                    sparks.add(
                        FireworkSpark(
                            x = cx, y = cy,
                            vx = (cos(angle) * innerSpeed).toFloat(), vy = (sin(angle) * innerSpeed).toFloat(),
                            life = 0f, maxLife = 1.35f + random.nextFloat() * 0.45f,
                            color = secondary, size = (1.8f + random.nextFloat() * 1.2f) * scale,
                            glitter = true, trailFactor = 0.060f, dragFactor = 1.50f
                        )
                    )
                }
            }

            2 -> {
                // Golden Willow: lush drooping warm gold tendrils with long shimmering trails
                val count = ((if (isLarge) 76 else 56) * countMult).toInt().coerceIn(32, 110)
                val gold1 = Color.parseColor("#FFE28A")
                val gold2 = Color.parseColor("#FFB703")
                for (i in 0 until count) {
                    val angle = (2.0 * PI * i / count) + (random.nextDouble() - 0.5) * 0.16
                    val sp = (115f + random.nextFloat() * 190f) * scale * sizeBoost
                    sparks.add(
                        FireworkSpark(
                            x = cx, y = cy,
                            vx = (cos(angle) * sp).toFloat(), vy = (sin(angle) * sp).toFloat(),
                            life = 0f, maxLife = 2.05f + random.nextFloat() * 0.85f,
                            color = if (i % 3 == 0) gold2 else gold1,
                            size = (1.9f + random.nextFloat() * 1.6f) * scale,
                            glitter = true, trailFactor = 0.105f, dragFactor = 1.25f
                        )
                    )
                }
            }

            else -> {
                // Grand Chrysanthemum / Festive Bouquet: dense multi-layer burst
                val count = ((if (isLarge) 88 else 62) * countMult).toInt().coerceIn(36, 124)
                for (i in 0 until count) {
                    val angle = (2.0 * PI * i / count) + (random.nextDouble() - 0.5) * 0.14
                    val isCore = i % 3 == 0
                    val sp = (if (isCore) (95f + random.nextFloat() * 115f) else (195f + random.nextFloat() * 175f)) * scale * sizeBoost
                    val col = when {
                        style == 3 && i % 4 == 0 -> Color.WHITE
                        isCore -> secondary
                        else -> primary
                    }
                    sparks.add(
                        FireworkSpark(
                            x = cx, y = cy,
                            vx = (cos(angle) * sp).toFloat(), vy = (sin(angle) * sp).toFloat(),
                            life = 0f, maxLife = 1.45f + random.nextFloat() * 0.85f,
                            color = col, size = (1.8f + random.nextFloat() * 1.9f) * scale,
                            glitter = i % 2 == 0, trailFactor = 0.080f, dragFactor = 1.48f
                        )
                    )
                }
            }
        }
    }

    private fun updateAndDrawFireworks(
        canvas: Canvas,
        w: Float,
        h: Float,
        dt: Float,
        shouldSpawn: Boolean,
        rapid: Boolean
    ) {
        if (shouldSpawn && elapsedSec >= nextFireworkSec) {
            val isGrandOpening = rapid && elapsedSec < celebrationBurstTimerSec
            val speedFactor = AppSettings.fireworksLevel.speedFactor
            val minDelay = when {
                isGrandOpening -> 0.32f
                rapid -> 0.44f
                else -> 0.78f
            } * speedFactor
            val jitter = when {
                isGrandOpening -> 0.42f
                rapid -> 0.62f
                else -> 0.92f
            } * speedFactor
            nextFireworkSec = elapsedSec + minDelay + random.nextFloat() * jitter
            spawnFireworkRocket(w, h, large = rapid || random.nextFloat() < 0.65f)
            // Occasional twin festive launch during the anthem!
            if (rapid && random.nextFloat() < (if (AppSettings.fireworksLevel == FireworksLevel.GRAND) 0.62f else 0.38f)) {
                spawnFireworkRocket(w, h, large = true)
            }
        }

        // Update & draw rising rockets with bright golden tail (zero Iterator allocations!)
        for (i in rockets.size - 1 downTo 0) {
            val r = rockets[i]
            r.x += r.vx * dt
            r.y += r.vy * dt

            val tailX = r.x - r.vx * 0.055f
            val tailY = r.y - r.vy * 0.055f
            sparkPaint.color = Color.parseColor("#FFF0B8")
            sparkPaint.alpha = 230
            sparkPaint.strokeWidth = if (r.isLarge) 3.4f else 2.6f
            canvas.drawLine(tailX, tailY, r.x, r.y, sparkPaint)

            if (r.y <= r.targetY) {
                spawnFireworkBurst(r.x, r.y, r.color, isLarge = r.isLarge)
                rockets.removeAt(i)
            }
        }

        // Sky atmospheric flash illumination on burst (pre-rendered sprite -> zero RadialGradient allocations!)
        for (i in skyFlashes.size - 1 downTo 0) {
            val f = skyFlashes[i]
            f.life += dt
            if (f.life >= f.maxLife) {
                skyFlashes.removeAt(i)
                continue
            }
            val p = f.life / f.maxLife
            val alpha = ((1f - p) * 125f).toInt().coerceIn(0, 125)
            val rad = f.maxR * (0.35f + 0.65f * p)
            drawGlowSprite(canvas, warmGlowSprite, f.x, f.y, rad, alpha)
        }

        if (sparks.isEmpty()) return

        val gravity = min(w, h) * 0.175f
        for (i in sparks.size - 1 downTo 0) {
            val s = sparks[i]
            s.life += dt
            if (s.life >= s.maxLife) {
                val lastIdx = sparks.size - 1
                if (i != lastIdx) sparks[i] = sparks[lastIdx]
                sparks.removeAt(lastIdx)
                continue
            }
            val drag = (1f - s.dragFactor * dt).coerceAtLeast(0.80f)
            s.vx *= drag
            s.vy = s.vy * drag + gravity * dt
            s.x += s.vx * dt
            s.y += s.vy * dt

            val progress = s.life / s.maxLife
            var alpha = ((1f - progress * progress) * 255f).toInt().coerceIn(0, 255)
            if (s.glitter && progress > 0.40f) {
                val twinkle = 0.35f + 0.65f * sin(elapsedSec * 34f + s.x * 0.3f)
                alpha = (alpha * twinkle).toInt().coerceIn(0, 255)
            }

            // Long expressive glowing streak trail
            val tailX = s.x - s.vx * s.trailFactor
            val tailY = s.y - s.vy * s.trailFactor
            sparkPaint.color = s.color
            sparkPaint.alpha = (alpha * 0.85f).toInt()
            sparkPaint.strokeWidth = (s.size * (1f - progress * 0.42f)).coerceAtLeast(1.0f)
            canvas.drawLine(tailX, tailY, s.x, s.y, sparkPaint)

            // Hot bright spark tip
            if (progress < 0.78f) {
                sparkPaint.color = Color.WHITE
                sparkPaint.alpha = (alpha * 0.80f).toInt()
                canvas.drawCircle(s.x, s.y, s.size * 0.58f, sparkPaint)
            }
        }
    }
}

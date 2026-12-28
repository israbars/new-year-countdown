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
        val layer: Int // 0 = far fine snow, 1 = mid soft snow, 2 = near bokeh blur
    )

    private data class AmbientBokeh(
        val xNorm: Float,
        val yNorm: Float,
        val radiusFactor: Float,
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

    private val random = Random(2027)
    private val snowflakes = ArrayList<Snowflake>(125)
    private val ambientBokeh = ArrayList<AmbientBokeh>(28)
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

    private val bokehPalette = intArrayOf(
        Color.parseColor("#FFE299"),
        Color.parseColor("#FFD166"),
        Color.parseColor("#FFF4D2"),
        Color.parseColor("#FFAD66")
    )

    // Photorealistic background bitmaps (scaled smoothly for TV & Phone)
    private var winterBitmap: Bitmap? = null
    private var midnightBitmap: Bitmap? = null
    private var loadedIsLandscape: Boolean? = null
    private var midnightSceneBlend = 0f // 0 = winter tree scene, 1 = Jerusalem night scene

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bgMatrix = Matrix()
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)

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

    private var preloadedChimes = false
    private var preloadedAnthem = false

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
        invalidate()
    }

    init {
        initAmbientBokeh()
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
            if (phase == CountdownPhase.CELEBRATION && prev != null && width > 0 && height > 0) {
                celebrationBurstTimerSec = elapsedSec + 14f
                spawnFireworkBurst(width * 0.24f, height * 0.24f, isLarge = true, styleOverride = 0)
                spawnFireworkBurst(width * 0.54f, height * 0.16f, isLarge = true, styleOverride = 2)
                spawnFireworkBurst(width * 0.80f, height * 0.23f, isLarge = true, styleOverride = 1)
                spawnFireworkBurst(width * 0.68f, height * 0.34f, isLarge = false, styleOverride = 3)
                nextFireworkSec = elapsedSec + 0.35f
            }
            onPhaseChanged?.invoke(phase, countdownState.remainingMillis, forceResync)
        }
    }

    private fun initAmbientBokeh() {
        ambientBokeh.clear()
        // Subtle warm twinkling light glints positioned softly around the tree area
        repeat(28) { i ->
            ambientBokeh.add(
                AmbientBokeh(
                    xNorm = 0.10f + random.nextFloat() * 0.80f,
                    yNorm = 0.20f + random.nextFloat() * 0.65f,
                    radiusFactor = 0.008f + random.nextFloat() * 0.018f,
                    phase = random.nextFloat() * (2f * PI.toFloat()),
                    speed = 1.0f + random.nextFloat() * 1.9f,
                    color = bokehPalette[i % bokehPalette.size]
                )
            )
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val isLandscape = w >= h * 1.05f
        loadBackgroundBitmapsIfNeeded(w, h, isLandscape)

        vignettePaint.shader = RadialGradient(
            w * 0.5f, h * 0.5f, max(w, h) * 0.72f,
            intArrayOf(
                Color.argb(0, 0, 0, 0),
                Color.argb(40, 2, 6, 18),
                Color.argb(140, 2, 5, 15)
            ),
            floatArrayOf(0.45f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )

        scrimPaint.shader = if (isLandscape) {
            LinearGradient(
                w * 0.36f, 0f, w.toFloat(), 0f,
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
                0f, 0f, 0f, h * 0.52f,
                intArrayOf(
                    Color.argb(95, 3, 9, 24),
                    Color.argb(60, 3, 9, 24),
                    Color.argb(0, 3, 9, 24)
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }

        initSnowflakes(w.toFloat(), h.toFloat())
    }

    private fun loadBackgroundBitmapsIfNeeded(w: Int, h: Int, isLandscape: Boolean) {
        if (loadedIsLandscape == isLandscape && winterBitmap != null && midnightBitmap != null) return
        loadedIsLandscape = isLandscape

        winterBitmap?.recycle()
        midnightBitmap?.recycle()

        val winterRes = if (isLandscape) R.drawable.bg_winter_landscape else R.drawable.bg_winter_portrait
        val jerusalemRes = if (isLandscape) R.drawable.bg_jerusalem_landscape else R.drawable.bg_jerusalem_portrait

        winterBitmap = decodeSampledBitmap(winterRes, min(w, 1920), min(h, 1920))
        midnightBitmap = decodeSampledBitmap(jerusalemRes, min(w, 1920), min(h, 1920))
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

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        winterBitmap?.recycle()
        winterBitmap = null
        midnightBitmap?.recycle()
        midnightBitmap = null
        loadedIsLandscape = null
    }

    private fun initSnowflakes(w: Float, h: Float) {
        snowflakes.clear()
        val level = AppSettings.snowLevel
        lastAppliedSnowLevel = level
        val total = (125f * level.countFactor).toInt()
        if (total <= 0) return

        val scale = (min(w, h) / 720f).coerceAtLeast(0.65f)
        val farCutoff = (total * 0.52f).toInt()
        val midCutoff = (total * 0.88f).toInt()
        val speedBoost = if (level == SnowLevel.BLIZZARD) 1.32f else 1.0f

        repeat(total) { i ->
            val layer = when {
                i < farCutoff -> 0 // fine distant snow
                i < midCutoff -> 1 // mid soft snow
                else -> 2 // near cinematic bokeh flakes
            }
            val radius = when (layer) {
                0 -> (1.1f + random.nextFloat() * 1.4f) * scale
                1 -> (2.4f + random.nextFloat() * 2.2f) * scale
                else -> (6.5f + random.nextFloat() * 6.5f) * scale
            }
            val speedY = when (layer) {
                0 -> (22f + random.nextFloat() * 18f) * scale * speedBoost
                1 -> (46f + random.nextFloat() * 26f) * scale * speedBoost
                else -> (78f + random.nextFloat() * 36f) * scale * speedBoost
            }
            val alpha = when (layer) {
                0 -> 95 + random.nextInt(70)
                1 -> 145 + random.nextInt(75)
                else -> 52 + random.nextInt(55)
            }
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
                    layer = layer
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

        // Smooth crossfade to the photorealistic night Jerusalem scene during 23:59 & midnight!
        val targetBlend = if (phase == CountdownPhase.NORMAL) 0f else 1f
        midnightSceneBlend += (targetBlend - midnightSceneBlend) * min(1f, dt * 1.8f)

        // 1. Photorealistic cinematic background with subtle slow Ken Burns living motion
        drawCinematicBackground(canvas, w, h)

        // 2. Subtle warm fairy-light twinkle shimmer over the tree scene
        if (midnightSceneBlend < 0.95f) {
            drawTreeShimmer(canvas, w, h, isLandscape, 1f - midnightSceneBlend)
        }

        // 3. Realistic lush fireworks in the night sky (celebration, city midnight, or manual preview)
        val citySaluteActive = elapsedSec < cityCelebrationEndSec && phase == CountdownPhase.NORMAL
        val showFireworks = phase == CountdownPhase.CELEBRATION || fireworksPreviewEnabled || citySaluteActive
        val rapidFireworks = phase == CountdownPhase.CELEBRATION || citySaluteActive
        updateAndDrawFireworks(canvas, w, h, dt, showFireworks, rapidFireworks)

        // 4. Subtle vignette & readability scrim for typography
        canvas.drawRect(0f, 0f, w, h, scrimPaint)
        canvas.drawRect(0f, 0f, w, h, vignettePaint)

        // 4.5. Vivid shooting stars drawn ABOVE scrim & vignette so they clearly shine across the night sky!
        updateAndDrawShootingStars(canvas, w, h, dt)

        // 5. Phase-specific Countdown / Kremlin Clock / Midnight Celebration overlay
        when (phase) {
            CountdownPhase.NORMAL -> drawNormalCountdownPanel(canvas, w, h, isLandscape)
            CountdownPhase.FINAL_MINUTE -> drawFinalMinutePanel(canvas, w, h, isLandscape)
            CountdownPhase.CHIMES -> drawChimesPanel(canvas, w, h, isLandscape)
            CountdownPhase.CELEBRATION -> drawCelebrationPanel(canvas, w, h, isLandscape)
        }

        // 6. Realistic multi-depth bokeh snowfall in the foreground
        updateAndDrawSnow(canvas, w, h, dt)

        // 7. Test-mode badge
        if (countdownState.isTestMode) {
            drawTestBadge(canvas, w, h)
        }

        postInvalidateOnAnimation()
    }

    private fun drawCinematicBackground(canvas: Canvas, w: Float, h: Float) {
        canvas.drawColor(Color.parseColor("#040817"))

        // Very gentle breathing zoom (1.00 .. 1.032) & micro pan for living-video feel
        val zoom = 1.016f + 0.016f * sin(elapsedSec * 0.12f)
        val panX = w * 0.006f * sin(elapsedSec * 0.09f)
        val panY = h * 0.005f * cos(elapsedSec * 0.11f)

        winterBitmap?.let { bmp ->
            if (midnightSceneBlend < 0.995f) {
                bgPaint.alpha = 255
                drawCenterCropBitmap(canvas, bmp, w, h, zoom, panX, panY)
            }
        }

        midnightBitmap?.let { bmp ->
            if (midnightSceneBlend > 0.005f) {
                bgPaint.alpha = (midnightSceneBlend * 255f).toInt().coerceIn(0, 255)
                drawCenterCropBitmap(canvas, bmp, w, h, zoom, -panX, panY)
            }
        }
        bgPaint.alpha = 255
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

    private fun drawTreeShimmer(
        canvas: Canvas,
        w: Float,
        h: Float,
        isLandscape: Boolean,
        visibilityFactor: Float
    ) {
        val minDim = min(w, h)
        for (b in ambientBokeh) {
            // Focus subtle warm twinkle on the tree region (left in landscape, lower-center in portrait)
            val cx = if (isLandscape) {
                w * (0.12f + b.xNorm * 0.28f)
            } else {
                w * (0.20f + b.xNorm * 0.60f)
            }
            val cy = if (isLandscape) {
                h * (0.18f + b.yNorm * 0.65f)
            } else {
                h * (0.48f + b.yNorm * 0.42f)
            }

            val pulse = 0.35f + 0.65f * sin(elapsedSec * b.speed + b.phase)
            val r = minDim * b.radiusFactor * (0.85f + 0.30f * pulse)
            val alpha = (pulse * 95f * visibilityFactor).toInt().coerceIn(0, 120)
            if (alpha < 6) continue

            softGlowPaint.shader = RadialGradient(
                cx, cy, r,
                Color.argb(alpha, Color.red(b.color), Color.green(b.color), Color.blue(b.color)),
                Color.argb(0, Color.red(b.color), Color.green(b.color), Color.blue(b.color)),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, softGlowPaint)
        }
        softGlowPaint.shader = null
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

        val titleSize = (panelW * (if (isLandscape) 0.080f else 0.078f)).coerceIn(24f, 76f)
        val heTitleSize = (titleSize * 0.62f).coerceIn(18f, 48f)
        val subSize = (titleSize * 0.32f).coerceIn(12f, 25f)

        headerPaint.textSize = titleSize
        headerPaint.setShadowLayer(titleSize * 0.28f, 0f, 2f, Color.argb(190, 0, 0, 0))
        hebrewAccentPaint.textSize = heTitleSize
        hebrewAccentPaint.setShadowLayer(heTitleSize * 0.28f, 0f, 2f, Color.argb(190, 0, 0, 0))
        subHeaderPaint.textSize = subSize
        subHeaderPaint.setShadowLayer(8f, 0f, 2f, Color.argb(170, 0, 0, 0))
        hebrewSubPaint.textSize = subSize
        hebrewSubPaint.setShadowLayer(8f, 0f, 2f, Color.argb(170, 0, 0, 0))

        val cardGap = panelW * 0.026f
        val cardW = (panelW - cardGap * 3f) / 4f
        val cardH = (cardW * (if (isLandscape) 1.14f else 1.24f)).coerceAtMost(h * 0.29f)

        val titleY = if (isLandscape) h * 0.24f else h * 0.095f
        canvas.drawText("До ${state.targetYear} года", panelCenterX, titleY, headerPaint)

        val heTitleY = titleY + heTitleSize * 1.28f
        canvas.drawText("עד שנת ${state.targetYear}", panelCenterX, heTitleY, hebrewAccentPaint)

        val subRuY = heTitleY + subSize * 1.48f
        canvas.drawText("С наступающим Новым годом и Рождеством", panelCenterX, subRuY, subHeaderPaint)

        val subHeY = subRuY + subSize * 1.38f
        canvas.drawText("שנה אזרחית טובה ומאושרת!", panelCenterX, subHeY, hebrewSubPaint)

        val values = longArrayOf(state.days, state.hours, state.minutes, state.seconds)
        val labelsRu = arrayOf(
            NewYearCountdownCalculator.pluralRu(state.days, "ДЕНЬ", "ДНЯ", "ДНЕЙ"),
            NewYearCountdownCalculator.pluralRu(state.hours, "ЧАС", "ЧАСА", "ЧАСОВ"),
            NewYearCountdownCalculator.pluralRu(state.minutes, "МИНУТА", "МИНУТЫ", "МИНУТ"),
            NewYearCountdownCalculator.pluralRu(state.seconds, "СЕКУНДА", "СЕКУНДЫ", "СЕКУНД")
        )
        val labelsHe = arrayOf("ימים", "שעות", "דקות", "שניות")

        val cardsTop = subHeY + subSize * 1.05f
        val cornerR = cardW * 0.14f
        cardBorderPaint.strokeWidth = (cardW * 0.016f).coerceIn(1.2f, 3.2f)

        val digitSize = (cardW * 0.45f).coerceAtMost(cardH * 0.42f)
        val labelSize = (cardW * 0.130f).coerceIn(10f, 21f)
        val heLabelSize = (cardW * 0.135f).coerceIn(10f, 22f)
        digitPaint.textSize = digitSize
        digitPaint.setShadowLayer(digitSize * 0.18f, 0f, 2f, Color.argb(170, 0, 0, 0))
        labelPaint.textSize = labelSize
        labelPaint.setShadowLayer(6f, 0f, 1f, Color.argb(160, 0, 0, 0))
        hebrewSubPaint.textSize = heLabelSize

        for (i in 0 until 4) {
            val left = panelLeft + i * (cardW + cardGap)
            val right = left + cardW
            val bottom = cardsTop + cardH
            reusableRect.set(left, cardsTop, right, bottom)

            canvas.drawRoundRect(reusableRect, cornerR, cornerR, cardBgPaint)
            cardHighlightPaint.shader = LinearGradient(
                left, cardsTop, left, cardsTop + cardH * 0.45f,
                Color.argb(38, 255, 255, 255),
                Color.argb(0, 255, 255, 255),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(reusableRect, cornerR, cornerR, cardHighlightPaint)
            canvas.drawRoundRect(reusableRect, cornerR, cornerR, cardBorderPaint)

            val cx = (left + right) * 0.5f
            val digitStr = if (i == 0 && values[i] >= 100) {
                values[i].toString()
            } else {
                String.format(Locale.US, "%02d", values[i])
            }
            canvas.drawText(digitStr, cx, cardsTop + cardH * 0.49f, digitPaint)
            canvas.drawText(labelsRu[i], cx, cardsTop + cardH * 0.73f, labelPaint)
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
        val maxPerRow = if (isLandscape) 4 else 3
        val rowCount = (snaps.size + maxPerRow - 1) / maxPerRow
        val gap = panelW * 0.022f
        val pillH = (if (isLandscape) screenH * 0.088f else screenH * 0.056f).coerceIn(38f, 74f)
        val cornerR = pillH * 0.26f

        cityCardBorderPaint.strokeWidth = 1.5f
        val nameSize = (pillH * 0.30f).coerceIn(11f, 20f)
        val timeSize = (pillH * 0.33f).coerceIn(12f, 23f)
        cityNamePaint.textSize = nameSize
        cityTimePaint.textSize = timeSize
        cityTimePaint.setShadowLayer(6f, 0f, 1f, Color.argb(170, 0, 0, 0))

        var idx = 0
        for (row in 0 until rowCount) {
            val itemsInRow = min(maxPerRow, snaps.size - idx)
            val pillW = (panelW - gap * (itemsInRow - 1)) / itemsInRow
            val rowTop = topY + row * (pillH + gap * 0.85f)
            if (rowTop + pillH > screenH * 0.90f) break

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
                canvas.drawText(cityHeader, cx, rowTop + pillH * 0.41f, cityNamePaint)
                canvas.drawText(snap.formattedRemaining, cx, rowTop + pillH * 0.82f, cityTimePaint)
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
        val remSecFloat = state.remainingMillis / 1000f

        val titleSize = (panelW * 0.062f).coerceIn(21f, 54f)
        val heTitleSize = (titleSize * 0.62f).coerceIn(15f, 34f)
        val subSize = (titleSize * 0.42f).coerceIn(12f, 23f)

        headerPaint.textSize = titleSize
        headerPaint.setShadowLayer(titleSize * 0.28f, 0f, 2f, Color.argb(210, 0, 0, 0))
        hebrewAccentPaint.textSize = heTitleSize
        hebrewAccentPaint.setShadowLayer(heTitleSize * 0.26f, 0f, 2f, Color.argb(200, 0, 0, 0))
        subHeaderPaint.textSize = subSize
        subHeaderPaint.setShadowLayer(8f, 0f, 2f, Color.argb(190, 0, 0, 0))
        hebrewSubPaint.textSize = subSize
        hebrewSubPaint.setShadowLayer(8f, 0f, 2f, Color.argb(190, 0, 0, 0))

        val clockR: Float
        val clockCx: Float
        val clockCy: Float
        if (isLandscape) {
            clockR = min(panelW * 0.24f, h * 0.21f)
            clockCx = panelCenterX
            clockCy = h * 0.54f
            val y1 = h * 0.12f
            canvas.drawText("ПЕРЕЗВОН КУРАНТОВ", panelCenterX, y1, headerPaint)
            canvas.drawText("הדקה האחרונה של השנה", panelCenterX, y1 + heTitleSize * 1.32f, hebrewAccentPaint)
            canvas.drawText("Загадайте желание — скоро ${state.targetYear} год!", panelCenterX, y1 + heTitleSize * 1.32f + subSize * 1.48f, subHeaderPaint)
        } else {
            clockR = min(panelW * 0.25f, h * 0.125f)
            clockCx = panelCenterX
            clockCy = h * 0.30f
            val y1 = h * 0.068f
            canvas.drawText("ПЕРЕЗВОН КУРАНТОВ", panelCenterX, y1, headerPaint)
            canvas.drawText("הדקה האחרונה של השנה", panelCenterX, y1 + heTitleSize * 1.28f, hebrewAccentPaint)
            canvas.drawText("Загадайте желание — скоро ${state.targetYear} год!", panelCenterX, y1 + heTitleSize * 1.28f + subSize * 1.42f, subHeaderPaint)
        }

        val shimmer = 0.18f + 0.15f * sin(elapsedSec * 4.2f)
        drawRealisticKremlinClock(canvas, clockCx, clockCy, clockR, remSecFloat, strikePulse = shimmer)

        val bigNumSize = (clockR * 0.44f).coerceIn(24f, 56f)
        digitPaint.textSize = bigNumSize
        digitPaint.setShadowLayer(bigNumSize * 0.24f, 0f, 2f, Color.argb(200, 0, 0, 0))
        val totalRemSec = ((state.remainingMillis + 999L) / 1000L).coerceIn(1L, 60L)
        val formattedTime = if (totalRemSec >= 60L) "01:00" else String.format(Locale.US, "00:%02d", totalRemSec)
        val numY = clockCy + clockR + bigNumSize * 1.08f
        canvas.drawText(formattedTime, clockCx, numY, digitPaint)
        canvas.drawText("הביעו משאלה!", clockCx, numY + subSize * 1.45f, hebrewSubPaint)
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
        headerPaint.setShadowLayer(titleSize * 0.30f, 0f, 2f, Color.argb(220, 0, 0, 0))
        hebrewAccentPaint.textSize = heTitleSize
        hebrewAccentPaint.setShadowLayer(heTitleSize * 0.26f, 0f, 2f, Color.argb(210, 0, 0, 0))

        val titleY = if (isLandscape) h * 0.12f else h * 0.068f
        canvas.drawText("БОЙ КУРАНТОВ", panelCenterX, titleY, headerPaint)
        canvas.drawText("12 צלצולי חצות", panelCenterX, titleY + heTitleSize * 1.32f, hebrewAccentPaint)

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
        labelPaint.setShadowLayer(10f, 0f, 2f, Color.argb(210, 0, 0, 0))
        hebrewSubPaint.textSize = (strokeSize * 0.96f).coerceIn(14f, 28f)
        hebrewSubPaint.setShadowLayer(8f, 0f, 2f, Color.argb(210, 0, 0, 0))

        val strokeY = clockCy + clockR + strokeSize * 1.38f
        canvas.drawText("УДАР $strokeNumber ИЗ 12", clockCx, strokeY, labelPaint)

        val strokeHeY = strokeY + strokeSize * 1.25f
        canvas.drawText("צלצול $strokeNumber מתוך 12", clockCx, strokeHeY, hebrewSubPaint)

        val secSize = (clockR * 0.38f).coerceIn(22f, 52f)
        digitPaint.textSize = secSize
        digitPaint.setShadowLayer(secSize * 0.25f, 0f, 2f, Color.argb(220, 0, 0, 0))
        val totalRemSec = ((state.remainingMillis + 999L) / 1000L).coerceIn(1L, 60L)
        canvas.drawText(
            String.format(Locale.US, "00:%02d", totalRemSec),
            clockCx,
            strokeHeY + secSize * 1.15f,
            digitPaint
        )
    }

    /**
     * Phase 4: CELEBRATION (00:00:00 — Happy New Year in Russian & Hebrew + Israeli Anthem + Fireworks!)
     */
    private fun drawCelebrationPanel(canvas: Canvas, w: Float, h: Float, isLandscape: Boolean) {
        val panelLeft = if (isLandscape) w * 0.42f else w * 0.05f
        val panelRight = w * 0.95f
        val panelW = panelRight - panelLeft
        val panelCenterX = (panelLeft + panelRight) * 0.5f
        val panelCenterY = if (isLandscape) h * 0.46f else h * 0.23f

        val state = countdownState
        val pulse = 1f + 0.024f * sin(elapsedSec * 2.8f)

        val titleSize = (panelW * (if (isLandscape) 0.086f else 0.082f) * pulse).coerceIn(26f, 82f)
        val heTitleSize = (titleSize * 0.78f).coerceIn(22f, 64f)
        val subSize = (titleSize * 0.34f).coerceIn(13f, 27f)

        headerPaint.textSize = titleSize
        headerPaint.setShadowLayer(titleSize * 0.34f, 0f, 3f, Color.argb(235, 255, 196, 61))
        hebrewAccentPaint.textSize = heTitleSize
        hebrewAccentPaint.setShadowLayer(heTitleSize * 0.34f, 0f, 3f, Color.argb(235, 255, 196, 61))
        subHeaderPaint.textSize = subSize
        subHeaderPaint.setShadowLayer(10f, 0f, 2f, Color.argb(220, 0, 0, 0))
        hebrewSubPaint.textSize = subSize
        hebrewSubPaint.setShadowLayer(10f, 0f, 2f, Color.argb(220, 0, 0, 0))

        val ruTitleY = panelCenterY - titleSize * 0.55f
        canvas.drawText("С Новым ${state.targetYear} годом!", panelCenterX, ruTitleY, headerPaint)

        val heTitleY = ruTitleY + heTitleSize * 1.42f
        canvas.drawText("שנה אזרחית טובה ${state.targetYear}!", panelCenterX, heTitleY, hebrewAccentPaint)

        val subRuY = heTitleY + subSize * 1.95f
        canvas.drawText(
            "Пусть новый год принесёт мир, счастье и надежду!",
            panelCenterX,
            subRuY,
            subHeaderPaint
        )

        val subHeY = subRuY + subSize * 1.55f
        canvas.drawText(
            "שתהיה שנה של שלום, אושר ותקווה!",
            panelCenterX,
            subHeY,
            hebrewSubPaint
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
        // Warm golden halo behind the dial
        val glowR = radius * (1.42f + 0.18f * strikePulse)
        softGlowPaint.shader = RadialGradient(
            cx, cy, glowR,
            Color.argb((110 + (strikePulse * 95f).toInt()).coerceIn(90, 215), 255, 214, 112),
            Color.argb(0, 255, 214, 112),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, glowR, softGlowPaint)
        softGlowPaint.shader = null

        // Deep charcoal-obsidian Kremlin dial with subtle radial metallic sheen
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
        canvas.drawCircle(cx, cy, radius, clockFacePaint)

        // Metallic gold gradient bezel
        clockBezelOuterPaint.strokeWidth = (radius * 0.064f).coerceAtLeast(3f)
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

        clockHandPaint.setShadowLayer(6f, 0f, 2f, Color.argb(180, 0, 0, 0))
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

    private fun updateAndDrawSnow(canvas: Canvas, w: Float, h: Float, dt: Float) {
        if (snowflakes.isEmpty()) return
        // Gentle natural wind gusts (stronger in Blizzard mode)
        val windBoost = if (AppSettings.snowLevel == SnowLevel.BLIZZARD) 2.1f else 1.0f
        val windX = (14f + 18f * sin(elapsedSec * 0.28f)) * (min(w, h) / 720f) * windBoost
        for (flake in snowflakes) {
            flake.y += flake.speedY * dt
            flake.x += windX * dt * (0.4f + flake.layer * 0.45f)
            if (flake.y - flake.radius > h) {
                flake.y = -flake.radius * 2f
                flake.x = random.nextFloat() * w
            }
            if (flake.x > w + flake.radius * 2f) flake.x -= (w + flake.radius * 4f)
            if (flake.x < -flake.radius * 2f) flake.x += (w + flake.radius * 4f)

            val drawX = flake.x + sin(elapsedSec * flake.driftSpeed + flake.phase) * flake.driftAmp

            if (flake.layer == 2) {
                // Soft out-of-focus cinematic bokeh snowflake
                softGlowPaint.shader = RadialGradient(
                    drawX, flake.y, flake.radius,
                    Color.argb(flake.alpha, 240, 248, 255),
                    Color.argb(0, 240, 248, 255),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(drawX, flake.y, flake.radius, softGlowPaint)
            } else if (flake.layer == 1) {
                snowPaint.alpha = (flake.alpha * 0.35f).toInt()
                canvas.drawCircle(drawX, flake.y, flake.radius * 1.55f, snowPaint)
                snowPaint.alpha = flake.alpha
                canvas.drawCircle(drawX, flake.y, flake.radius * 0.72f, snowPaint)
            } else {
                snowPaint.alpha = flake.alpha
                canvas.drawCircle(drawX, flake.y, flake.radius, snowPaint)
            }
        }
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

        val iter = shootingStars.iterator()
        while (iter.hasNext()) {
            val s = iter.next()
            s.life += dt
            if (s.life >= s.maxLife) {
                iter.remove()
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

            val headAlpha = (fade * 255f).toInt().coerceIn(0, 255)

            // Soft wide luminous outer trail
            shootingStarPaint.strokeWidth = s.thickness * 2.2f
            shootingStarPaint.shader = LinearGradient(
                s.x, s.y, tailX, tailY,
                intArrayOf(
                    Color.argb((headAlpha * 0.55f).toInt(), 255, 244, 200),
                    Color.argb((headAlpha * 0.22f).toInt(), 180, 220, 255),
                    Color.argb(0, 150, 195, 255)
                ),
                floatArrayOf(0f, 0.40f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawLine(s.x, s.y, tailX, tailY, shootingStarPaint)

            // Crisp bright white-gold core streak
            shootingStarPaint.strokeWidth = s.thickness
            shootingStarPaint.shader = LinearGradient(
                s.x, s.y, tailX, tailY,
                intArrayOf(
                    Color.argb(headAlpha, 255, 255, 245),
                    Color.argb((headAlpha * 0.70f).toInt(), 255, 232, 165),
                    Color.argb(0, 190, 225, 255)
                ),
                floatArrayOf(0f, 0.30f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawLine(s.x, s.y, tailX, tailY, shootingStarPaint)
            shootingStarPaint.shader = null

            // Bright star-head halo + delicate 4-point sparkle cross
            val glowR = s.thickness * 5.8f
            softGlowPaint.shader = RadialGradient(
                s.x, s.y, glowR,
                Color.argb(headAlpha, 255, 252, 230),
                Color.argb(0, 255, 240, 190),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(s.x, s.y, glowR, softGlowPaint)

            snowPaint.alpha = headAlpha
            canvas.drawCircle(s.x, s.y, s.thickness * 0.75f, snowPaint)
            val crossArm = s.thickness * 3.8f * fade
            snowPaint.strokeWidth = (s.thickness * 0.45f).coerceAtLeast(1.2f)
            canvas.drawLine(s.x - crossArm, s.y, s.x + crossArm, s.y, snowPaint)
            canvas.drawLine(s.x, s.y - crossArm, s.x, s.y + crossArm, snowPaint)
        }
        softGlowPaint.shader = null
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

        // Update & draw rising rockets with bright golden tail
        val rIter = rockets.iterator()
        while (rIter.hasNext()) {
            val r = rIter.next()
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
                rIter.remove()
            }
        }

        // Sky atmospheric flash illumination on burst
        val fIter = skyFlashes.iterator()
        while (fIter.hasNext()) {
            val f = fIter.next()
            f.life += dt
            if (f.life >= f.maxLife) {
                fIter.remove()
                continue
            }
            val p = f.life / f.maxLife
            val alpha = ((1f - p) * 125f).toInt().coerceIn(0, 125)
            val rad = f.maxR * (0.35f + 0.65f * p)
            softGlowPaint.shader = RadialGradient(
                f.x, f.y, rad,
                Color.argb(alpha, Color.red(f.color), Color.green(f.color), Color.blue(f.color)),
                Color.argb(0, Color.red(f.color), Color.green(f.color), Color.blue(f.color)),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(f.x, f.y, rad, softGlowPaint)
        }
        softGlowPaint.shader = null

        if (sparks.isEmpty()) return

        val gravity = min(w, h) * 0.175f
        val sIter = sparks.iterator()
        while (sIter.hasNext()) {
            val s = sIter.next()
            s.life += dt
            if (s.life >= s.maxLife) {
                sIter.remove()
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

package com.newyear.countdown

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class NewYearSceneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private data class Star(
        val xNorm: Float,
        val yNorm: Float,
        val radius: Float,
        val phase: Float,
        val speed: Float,
        val isSparkle: Boolean
    )

    private data class Snowflake(
        var x: Float,
        var y: Float,
        val radius: Float,
        val speedY: Float,
        val driftAmp: Float,
        val driftSpeed: Float,
        val phase: Float,
        val alpha: Int
    )

    private data class ConfettiPiece(
        var x: Float,
        var y: Float,
        val speedY: Float,
        val swayAmp: Float,
        val swaySpeed: Float,
        var angle: Float,
        val spinSpeed: Float,
        val size: Float,
        val color: Int,
        val phase: Float
    )

    private data class TreeBulb(
        val u: Float,
        val v: Float,
        val color: Int,
        val phase: Float
    )

    private data class Ornament(
        val u: Float,
        val v: Float,
        val color: Int,
        val radiusFactor: Float
    )

    private data class FireworkParticle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var life: Float,
        val maxLife: Float,
        val color: Int,
        val size: Float
    )

    private val random = Random(2027)
    private val stars = ArrayList<Star>(60)
    private val snowflakes = ArrayList<Snowflake>(95)
    private val confetti = ArrayList<ConfettiPiece>(70)
    private val treeBulbs = ArrayList<TreeBulb>(42)
    private val ornaments = ArrayList<Ornament>(16)
    private val fireworkParticles = ArrayList<FireworkParticle>(320)

    private val bulbPalette = intArrayOf(
        Color.parseColor("#FFD166"),
        Color.parseColor("#FF595E"),
        Color.parseColor("#4CC9F0"),
        Color.parseColor("#80ED99"),
        Color.parseColor("#FF9F1C"),
        Color.parseColor("#F72585")
    )

    private val ornamentPalette = intArrayOf(
        Color.parseColor("#E63946"),
        Color.parseColor("#FFB703"),
        Color.parseColor("#219EBC"),
        Color.parseColor("#F4A261"),
        Color.parseColor("#9B5DE5")
    )

    private val fireworkPalette = intArrayOf(
        Color.parseColor("#FFD166"),
        Color.parseColor("#FF4D6D"),
        Color.parseColor("#4CC9F0"),
        Color.parseColor("#72EFDD"),
        Color.parseColor("#FF9F1C"),
        Color.parseColor("#C77DFF"),
        Color.parseColor("#FFFFFF")
    )

    private val confettiPalette = intArrayOf(
        Color.parseColor("#FFD166"),
        Color.parseColor("#FF595E"),
        Color.parseColor("#4CC9F0"),
        Color.parseColor("#80ED99"),
        Color.parseColor("#F72585"),
        Color.parseColor("#FFF3B0")
    )

    // Pre-allocated paints & paths for smooth 60 FPS drawing
    private val skyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val auroraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val moonGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFF4D2") }
    private val moonCutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#08122B") }

    private val hillBackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hillFrontPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val trunkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5C3A21") }
    private val treePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val treeSnowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8F4FF") }
    private val garlandWirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#66263A29")
    }
    private val topWirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#AA1D2D44")
    }
    private val bulbGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bulbCorePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ornamentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ornamentHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 255, 255, 255) }
    private val starTopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFE066") }

    private val giftPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val confettiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fireworkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    private val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(145, 9, 20, 48)
        style = Paint.Style.FILL
    }
    private val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(155, 255, 214, 112)
        style = Paint.Style.STROKE
    }
    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF6DC")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    private val subHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#BFD7FF")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val digitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD97D")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    // Kremlin-style clock face paints for final minute & 12-second chimes
    private val clockFacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(232, 12, 20, 42)
        style = Paint.Style.FILL
    }
    private val clockRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD166")
        style = Paint.Style.STROKE
    }
    private val clockInnerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(160, 255, 224, 130)
        style = Paint.Style.STROKE
    }
    private val clockTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFE082")
        strokeCap = Paint.Cap.ROUND
    }
    private val clockHandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF3C4")
        strokeCap = Paint.Cap.ROUND
    }
    private val clockSecondHandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF595E")
        strokeCap = Paint.Cap.ROUND
    }
    private val romanNumerals = arrayOf(
        "XII", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI"
    )
    private val clockRomanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD166")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    private val towerBrickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5D2124")
        style = Paint.Style.FILL
    }
    private val towerRoofPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1D5C43")
        style = Paint.Style.FILL
    }
    private val rubyStarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF2A42")
        style = Paint.Style.FILL
    }
    private val chimeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FFD166")
    }
    private val testBadgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 180, 40, 50)
        style = Paint.Style.FILL
    }
    private val testBadgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val reusablePath = Path()
    private val reusableRect = RectF()

    private var elapsedSec = 0f
    private var lastFrameMs = 0L
    private var lastCountdownCheckMs = 0L
    private var nextFireworkSec = 0.5f

    private var countdownState = NewYearCountdownCalculator.calculate()
    private var lastReportedPhase: CountdownPhase? = null

    var onPhaseChanged: ((CountdownPhase, Long, Boolean) -> Unit)? = null

    var fireworksPreviewEnabled: Boolean = false
        set(value) {
            field = value
            if (value && width > 0 && height > 0) {
                spawnFireworkBurst(width * 0.55f, height * 0.28f)
                nextFireworkSec = elapsedSec + 0.6f
            }
            invalidate()
        }

    init {
        initStars()
        initTreeDecorations()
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
            // Launch grand triple midnight salute right as we enter CELEBRATION!
            if (phase == CountdownPhase.CELEBRATION && prev != null && width > 0 && height > 0) {
                spawnFireworkBurst(width * 0.30f, height * 0.24f)
                spawnFireworkBurst(width * 0.55f, height * 0.18f)
                spawnFireworkBurst(width * 0.78f, height * 0.28f)
                nextFireworkSec = elapsedSec + 0.45f
            }
            onPhaseChanged?.invoke(phase, countdownState.remainingMillis, forceResync)
        }
    }

    private fun initStars() {
        stars.clear()
        repeat(55) { i ->
            stars.add(
                Star(
                    xNorm = random.nextFloat(),
                    yNorm = random.nextFloat() * 0.62f,
                    radius = 1.2f + random.nextFloat() * 2.2f,
                    phase = random.nextFloat() * (2f * PI.toFloat()),
                    speed = 1.1f + random.nextFloat() * 2.4f,
                    isSparkle = i % 6 == 0
                )
            )
        }
    }

    private fun initTreeDecorations() {
        treeBulbs.clear()
        val rows = listOf(0.22f, 0.38f, 0.54f, 0.70f, 0.85f)
        var colorIdx = 0
        rows.forEachIndexed { rowIndex, vBase ->
            val count = 5 + rowIndex * 2
            for (i in 0 until count) {
                val frac = if (count == 1) 0.5f else i.toFloat() / (count - 1)
                val u = -0.78f + frac * 1.56f
                val droop = 0.045f * sin(frac * PI.toFloat())
                treeBulbs.add(
                    TreeBulb(
                        u = u,
                        v = vBase + droop,
                        color = bulbPalette[colorIdx % bulbPalette.size],
                        phase = colorIdx * 0.55f
                    )
                )
                colorIdx++
            }
        }

        ornaments.clear()
        val ornamentPositions = listOf(
            -0.30f to 0.28f, 0.34f to 0.31f,
            -0.52f to 0.46f, 0.06f to 0.44f, 0.54f to 0.48f,
            -0.62f to 0.62f, -0.14f to 0.60f, 0.32f to 0.63f, 0.66f to 0.64f,
            -0.72f to 0.78f, -0.26f to 0.76f, 0.22f to 0.79f, 0.70f to 0.78f,
            -0.46f to 0.89f, 0.04f to 0.90f, 0.48f to 0.89f
        )
        ornamentPositions.forEachIndexed { idx, (u, v) ->
            ornaments.add(
                Ornament(
                    u = u,
                    v = v,
                    color = ornamentPalette[idx % ornamentPalette.size],
                    radiusFactor = if (idx % 3 == 0) 1.15f else 0.92f
                )
            )
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        skyPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(
                Color.parseColor("#040817"),
                Color.parseColor("#0A1738"),
                Color.parseColor("#162E5C"),
                Color.parseColor("#213F73")
            ),
            floatArrayOf(0f, 0.42f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )

        hillBackPaint.shader = LinearGradient(
            0f, h * 0.72f, 0f, h.toFloat(),
            Color.parseColor("#B8D4F2"),
            Color.parseColor("#7CA3D1"),
            Shader.TileMode.CLAMP
        )

        hillFrontPaint.shader = LinearGradient(
            0f, h * 0.80f, 0f, h.toFloat(),
            Color.parseColor("#F2F8FF"),
            Color.parseColor("#C7DFF7"),
            Shader.TileMode.CLAMP
        )

        initSnowflakes(w.toFloat(), h.toFloat())
        initConfetti(w.toFloat(), h.toFloat())
    }

    private fun initSnowflakes(w: Float, h: Float) {
        snowflakes.clear()
        val scale = min(w, h) / 720f
        repeat(95) { i ->
            val layer = i % 3
            val radius = when (layer) {
                0 -> (1.4f + random.nextFloat() * 1.4f) * scale
                1 -> (2.4f + random.nextFloat() * 2.0f) * scale
                else -> (3.8f + random.nextFloat() * 2.4f) * scale
            }.coerceAtLeast(1.2f)

            val speedY = when (layer) {
                0 -> (24f + random.nextFloat() * 18f) * scale
                1 -> (44f + random.nextFloat() * 26f) * scale
                else -> (68f + random.nextFloat() * 32f) * scale
            }

            val alpha = when (layer) {
                0 -> 115 + random.nextInt(55)
                1 -> 165 + random.nextInt(55)
                else -> 210 + random.nextInt(45)
            }

            snowflakes.add(
                Snowflake(
                    x = random.nextFloat() * w,
                    y = random.nextFloat() * h,
                    radius = radius,
                    speedY = speedY,
                    driftAmp = (12f + random.nextFloat() * 24f) * scale,
                    driftSpeed = 0.6f + random.nextFloat() * 1.1f,
                    phase = random.nextFloat() * (2f * PI.toFloat()),
                    alpha = alpha
                )
            )
        }
    }

    private fun initConfetti(w: Float, h: Float) {
        confetti.clear()
        val scale = (min(w, h) / 720f).coerceAtLeast(0.6f)
        repeat(65) { i ->
            confetti.add(
                ConfettiPiece(
                    x = random.nextFloat() * w,
                    y = random.nextFloat() * h,
                    speedY = (60f + random.nextFloat() * 85f) * scale,
                    swayAmp = (18f + random.nextFloat() * 28f) * scale,
                    swaySpeed = 1.4f + random.nextFloat() * 1.6f,
                    angle = random.nextFloat() * 360f,
                    spinSpeed = (90f + random.nextFloat() * 180f) * if (i % 2 == 0) 1f else -1f,
                    size = (5f + random.nextFloat() * 5f) * scale,
                    color = confettiPalette[i % confettiPalette.size],
                    phase = random.nextFloat() * (2f * PI.toFloat())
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

        // Update every frame during final minute / chimes / test mode for crisp synchronization
        val highPrecision = countdownState.phase != CountdownPhase.NORMAL || countdownState.isTestMode
        if (highPrecision || nowMs - lastCountdownCheckMs >= 150L) {
            lastCountdownCheckMs = nowMs
            countdownState = NewYearCountdownCalculator.calculate()
            reportPhaseIfChanged()
        }

        val isLandscape = w >= h * 1.05f
        val phase = countdownState.phase

        // 1. Night sky
        canvas.drawRect(0f, 0f, w, h, skyPaint)

        // 2. Soft aurora borealis shimmer
        drawAurora(canvas, w, h)

        // 3. Stars & crescent moon
        drawStars(canvas, w, h)
        drawMoon(canvas, w, h, isLandscape)

        // 4. Fireworks (celebration or manual preview)
        val showFireworks = phase == CountdownPhase.CELEBRATION || fireworksPreviewEnabled
        val rapidFireworks = phase == CountdownPhase.CELEBRATION
        updateAndDrawFireworks(canvas, w, h, dt, showFireworks, rapidFireworks)

        // 5. Snowy hills
        drawSnowyHills(canvas, w, h)

        // 6. Christmas tree & presents
        val excitedLights = phase == CountdownPhase.CHIMES || phase == CountdownPhase.CELEBRATION
        if (isLandscape) {
            val treeCenterX = w * 0.25f
            val treeBottomY = h * 0.87f
            val treeHeight = h * 0.64f
            drawChristmasTree(canvas, treeCenterX, treeBottomY, treeHeight, excitedLights)
        } else {
            val treeCenterX = w * 0.50f
            val treeBottomY = h * 0.89f
            val treeHeight = h * 0.43f
            drawChristmasTree(canvas, treeCenterX, treeBottomY, treeHeight, excitedLights)
        }

        // 7. Top hanging fairy-light garland
        drawTopGarland(canvas, w, h, excitedLights)

        // 8. Center/Right Countdown Panel (adapts per phase!)
        when (phase) {
            CountdownPhase.NORMAL -> drawNormalCountdownPanel(canvas, w, h, isLandscape)
            CountdownPhase.FINAL_MINUTE -> drawFinalMinutePanel(canvas, w, h, isLandscape)
            CountdownPhase.CHIMES -> drawChimesPanel(canvas, w, h, isLandscape)
            CountdownPhase.CELEBRATION -> drawCelebrationPanel(canvas, w, h, isLandscape)
        }

        // 9. Falling snow (always) + Festive confetti (in celebration)
        updateAndDrawSnow(canvas, w, h, dt)
        if (phase == CountdownPhase.CELEBRATION) {
            updateAndDrawConfetti(canvas, w, h, dt)
        }

        // 10. Subtle test-mode indicator pill in top-left corner when simulating
        if (countdownState.isTestMode) {
            drawTestBadge(canvas, w, h)
        }

        postInvalidateOnAnimation()
    }

    private fun drawAurora(canvas: Canvas, w: Float, h: Float) {
        val waveShift = sin(elapsedSec * 0.35f) * h * 0.025f
        reusablePath.reset()
        reusablePath.moveTo(0f, h * 0.24f + waveShift)
        reusablePath.cubicTo(
            w * 0.28f, h * 0.10f - waveShift,
            w * 0.62f, h * 0.30f + waveShift,
            w, h * 0.16f - waveShift
        )
        reusablePath.lineTo(w, h * 0.34f)
        reusablePath.cubicTo(
            w * 0.64f, h * 0.42f + waveShift,
            w * 0.30f, h * 0.22f - waveShift,
            0f, h * 0.36f
        )
        reusablePath.close()

        auroraPaint.shader = LinearGradient(
            0f, h * 0.10f, w, h * 0.38f,
            intArrayOf(
                Color.argb(0, 46, 204, 113),
                Color.argb(28, 72, 219, 251),
                Color.argb(34, 46, 213, 115),
                Color.argb(24, 155, 93, 229),
                Color.argb(0, 155, 93, 229)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(reusablePath, auroraPaint)
    }

    private fun drawStars(canvas: Canvas, w: Float, h: Float) {
        val scale = (min(w, h) / 720f).coerceAtLeast(0.6f)
        for (star in stars) {
            val twinkle = 0.45f + 0.55f * sin(elapsedSec * star.speed + star.phase)
            val alpha = (twinkle * 235f).toInt().coerceIn(30, 255)
            val cx = star.xNorm * w
            val cy = star.yNorm * h
            val r = star.radius * scale

            starPaint.alpha = alpha
            canvas.drawCircle(cx, cy, r, starPaint)

            if (star.isSparkle && twinkle > 0.72f) {
                val arm = r * 3.4f * twinkle
                starPaint.strokeWidth = (1.1f * scale).coerceAtLeast(1f)
                canvas.drawLine(cx - arm, cy, cx + arm, cy, starPaint)
                canvas.drawLine(cx, cy - arm, cx, cy + arm, starPaint)
            }
        }
    }

    private fun drawMoon(canvas: Canvas, w: Float, h: Float, isLandscape: Boolean) {
        val minDim = min(w, h)
        val cx = if (isLandscape) w * 0.90f else w * 0.85f
        val cy = if (isLandscape) h * 0.17f else h * 0.10f
        val r = minDim * 0.044f

        moonGlowPaint.shader = RadialGradient(
            cx, cy, r * 3.2f,
            Color.argb(90, 255, 240, 190),
            Color.argb(0, 255, 240, 190),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 3.2f, moonGlowPaint)
        canvas.drawCircle(cx, cy, r, moonPaint)
        canvas.drawCircle(cx + r * 0.36f, cy - r * 0.18f, r * 0.88f, moonCutPaint)
    }

    private fun drawSnowyHills(canvas: Canvas, w: Float, h: Float) {
        reusablePath.reset()
        reusablePath.moveTo(0f, h * 0.82f)
        reusablePath.quadTo(w * 0.30f, h * 0.73f, w * 0.62f, h * 0.81f)
        reusablePath.quadTo(w * 0.84f, h * 0.86f, w, h * 0.78f)
        reusablePath.lineTo(w, h)
        reusablePath.lineTo(0f, h)
        reusablePath.close()
        canvas.drawPath(reusablePath, hillBackPaint)

        reusablePath.reset()
        reusablePath.moveTo(0f, h * 0.87f)
        reusablePath.quadTo(w * 0.25f, h * 0.81f, w * 0.55f, h * 0.88f)
        reusablePath.quadTo(w * 0.82f, h * 0.93f, w, h * 0.86f)
        reusablePath.lineTo(w, h)
        reusablePath.lineTo(0f, h)
        reusablePath.close()
        canvas.drawPath(reusablePath, hillFrontPaint)
    }

    private fun drawChristmasTree(
        canvas: Canvas,
        centerX: Float,
        bottomY: Float,
        treeHeight: Float,
        excitedLights: Boolean
    ) {
        val treeTopY = bottomY - treeHeight
        val maxHalfWidth = treeHeight * 0.44f

        bulbGlowPaint.shader = null
        bulbGlowPaint.color = Color.argb(55, 20, 42, 78)
        reusableRect.set(
            centerX - maxHalfWidth * 0.85f,
            bottomY - treeHeight * 0.03f,
            centerX + maxHalfWidth * 0.85f,
            bottomY + treeHeight * 0.055f
        )
        canvas.drawOval(reusableRect, bulbGlowPaint)

        val trunkW = treeHeight * 0.085f
        val trunkH = treeHeight * 0.13f
        reusableRect.set(
            centerX - trunkW / 2f,
            bottomY - trunkH,
            centerX + trunkW / 2f,
            bottomY + treeHeight * 0.015f
        )
        canvas.drawRoundRect(reusableRect, trunkW * 0.18f, trunkW * 0.18f, trunkPaint)

        val tierCount = 5
        val foliageBottom = bottomY - trunkH * 0.65f
        val foliageHeight = foliageBottom - treeTopY

        for (t in tierCount - 1 downTo 0) {
            val fracTop = t.toFloat() / tierCount * 0.78f
            val fracBot = (t + 1).toFloat() / tierCount * 0.90f + 0.10f
            val yTop = treeTopY + foliageHeight * fracTop
            val yBot = treeTopY + foliageHeight * fracBot
            val halfW = maxHalfWidth * (0.30f + 0.70f * ((t + 1).toFloat() / tierCount))

            treePaint.shader = LinearGradient(
                centerX - halfW, yTop, centerX + halfW, yBot,
                intArrayOf(
                    Color.parseColor("#0D4A32"),
                    Color.parseColor("#186B46"),
                    Color.parseColor("#0B3B28")
                ),
                null,
                Shader.TileMode.CLAMP
            )

            reusablePath.reset()
            reusablePath.moveTo(centerX, yTop)
            reusablePath.quadTo(centerX + halfW * 0.45f, yTop + (yBot - yTop) * 0.55f, centerX + halfW, yBot)
            reusablePath.quadTo(centerX + halfW * 0.40f, yBot + (yBot - yTop) * 0.11f, centerX, yBot - (yBot - yTop) * 0.04f)
            reusablePath.quadTo(centerX - halfW * 0.40f, yBot + (yBot - yTop) * 0.11f, centerX - halfW, yBot)
            reusablePath.quadTo(centerX - halfW * 0.45f, yTop + (yBot - yTop) * 0.55f, centerX, yTop)
            reusablePath.close()
            canvas.drawPath(reusablePath, treePaint)

            treeSnowPaint.alpha = 185
            canvas.drawCircle(centerX - halfW * 0.92f, yBot - 2f, treeHeight * 0.014f, treeSnowPaint)
            canvas.drawCircle(centerX + halfW * 0.92f, yBot - 2f, treeHeight * 0.014f, treeSnowPaint)
        }

        garlandWirePaint.strokeWidth = (treeHeight * 0.0055f).coerceAtLeast(1.5f)
        val wireRows = listOf(0.22f, 0.38f, 0.54f, 0.70f, 0.85f)
        for (v in wireRows) {
            val y = treeTopY + foliageHeight * v
            val halfW = maxHalfWidth * (0.14f + 0.82f * v) * 0.82f
            reusablePath.reset()
            reusablePath.moveTo(centerX - halfW, y)
            reusablePath.quadTo(centerX, y + foliageHeight * 0.055f, centerX + halfW, y)
            canvas.drawPath(reusablePath, garlandWirePaint)
        }

        val baseOrnR = treeHeight * 0.022f
        for (orn in ornaments) {
            val y = treeTopY + foliageHeight * orn.v
            val halfW = maxHalfWidth * (0.12f + 0.82f * orn.v)
            val x = centerX + orn.u * halfW
            val r = baseOrnR * orn.radiusFactor

            ornamentPaint.color = orn.color
            canvas.drawCircle(x, y, r, ornamentPaint)
            canvas.drawCircle(x - r * 0.32f, y - r * 0.32f, r * 0.28f, ornamentHighlightPaint)
        }

        val bulbR = (treeHeight * 0.012f).coerceAtLeast(3f)
        val twinkleSpeed = if (excitedLights) 5.2f else 2.8f
        for (bulb in treeBulbs) {
            val y = treeTopY + foliageHeight * bulb.v
            val halfW = maxHalfWidth * (0.14f + 0.82f * bulb.v)
            val x = centerX + bulb.u * halfW

            val pulse = 0.45f + 0.55f * sin(elapsedSec * twinkleSpeed + bulb.phase)
            val glowAlpha = (pulse * (if (excitedLights) 175f else 135f)).toInt().coerceIn(30, 195)

            bulbGlowPaint.shader = null
            bulbGlowPaint.color = Color.argb(
                glowAlpha,
                Color.red(bulb.color),
                Color.green(bulb.color),
                Color.blue(bulb.color)
            )
            canvas.drawCircle(x, y, bulbR * (2.3f + 0.9f * pulse), bulbGlowPaint)

            bulbCorePaint.color = bulb.color
            bulbCorePaint.alpha = (165 + (pulse * 90f).toInt()).coerceIn(165, 255)
            canvas.drawCircle(x, y, bulbR, bulbCorePaint)

            bulbCorePaint.color = Color.argb((pulse * 220f).toInt(), 255, 255, 240)
            canvas.drawCircle(x, y, bulbR * 0.45f, bulbCorePaint)
        }

        drawTreeTopStar(canvas, centerX, treeTopY - treeHeight * 0.015f, treeHeight * 0.068f)

        val giftY = bottomY + treeHeight * 0.015f
        drawGiftBox(
            canvas,
            centerX - maxHalfWidth * 0.48f, giftY,
            treeHeight * 0.11f, treeHeight * 0.095f,
            Color.parseColor("#D62828"), Color.parseColor("#FFD166")
        )
        drawGiftBox(
            canvas,
            centerX + maxHalfWidth * 0.34f, giftY + treeHeight * 0.01f,
            treeHeight * 0.125f, treeHeight * 0.085f,
            Color.parseColor("#1D70B8"), Color.parseColor("#E0F2FE")
        )
        drawGiftBox(
            canvas,
            centerX - maxHalfWidth * 0.05f, giftY + treeHeight * 0.025f,
            treeHeight * 0.095f, treeHeight * 0.075f,
            Color.parseColor("#F4A261"), Color.parseColor("#9B2226")
        )
    }

    private fun drawTreeTopStar(canvas: Canvas, cx: Float, cy: Float, outerR: Float) {
        val pulse = 0.85f + 0.15f * sin(elapsedSec * 2.4f)
        val glowR = outerR * 2.8f * pulse

        bulbGlowPaint.shader = RadialGradient(
            cx, cy, glowR,
            Color.argb(170, 255, 224, 102),
            Color.argb(0, 255, 224, 102),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, glowR, bulbGlowPaint)
        bulbGlowPaint.shader = null

        val innerR = outerR * 0.44f
        reusablePath.reset()
        for (i in 0 until 10) {
            val angle = -PI / 2.0 + i * PI / 5.0
            val r = if (i % 2 == 0) outerR else innerR
            val px = cx + (r * cos(angle)).toFloat()
            val py = cy + (r * sin(angle)).toFloat()
            if (i == 0) reusablePath.moveTo(px, py) else reusablePath.lineTo(px, py)
        }
        reusablePath.close()
        canvas.drawPath(reusablePath, starTopPaint)
    }

    private fun drawGiftBox(
        canvas: Canvas,
        centerX: Float,
        bottomY: Float,
        boxW: Float,
        boxH: Float,
        boxColor: Int,
        ribbonColor: Int
    ) {
        val left = centerX - boxW / 2f
        val top = bottomY - boxH
        val corner = boxW * 0.10f

        giftPaint.color = boxColor
        reusableRect.set(left, top, left + boxW, bottomY)
        canvas.drawRoundRect(reusableRect, corner, corner, giftPaint)

        ribbonPaint.color = ribbonColor
        val rw = boxW * 0.16f
        canvas.drawRect(centerX - rw / 2f, top, centerX + rw / 2f, bottomY, ribbonPaint)
        canvas.drawRect(left, top + boxH * 0.40f, left + boxW, top + boxH * 0.56f, ribbonPaint)

        val bowR = boxW * 0.14f
        canvas.drawCircle(centerX - bowR * 0.7f, top - bowR * 0.25f, bowR * 0.55f, ribbonPaint)
        canvas.drawCircle(centerX + bowR * 0.7f, top - bowR * 0.25f, bowR * 0.55f, ribbonPaint)
    }

    private fun drawTopGarland(canvas: Canvas, w: Float, h: Float, excitedLights: Boolean) {
        val droop = min(w, h) * 0.065f
        val segments = 2
        val segW = w / segments
        topWirePaint.strokeWidth = (min(w, h) * 0.004f).coerceAtLeast(2f)
        val speed = if (excitedLights) 4.6f else 2.2f

        for (s in 0 until segments) {
            val x0 = s * segW
            val x1 = (s + 1) * segW
            val xm = (x0 + x1) * 0.5f

            reusablePath.reset()
            reusablePath.moveTo(x0, 0f)
            reusablePath.quadTo(xm, droop * 1.9f, x1, 0f)
            canvas.drawPath(reusablePath, topWirePaint)

            val bulbsPerSeg = 9
            val bulbR = (min(w, h) * 0.0085f).coerceAtLeast(3.5f)
            for (i in 1 until bulbsPerSeg) {
                val t = i.toFloat() / bulbsPerSeg
                val omt = 1f - t
                val bx = omt * omt * x0 + 2f * omt * t * xm + t * t * x1
                val by = 2f * omt * t * (droop * 1.9f) + bulbR * 0.9f

                val idx = s * bulbsPerSeg + i
                val color = bulbPalette[idx % bulbPalette.size]
                val pulse = 0.55f + 0.45f * sin(elapsedSec * speed + idx * 0.65f)

                bulbGlowPaint.shader = null
                bulbGlowPaint.color = Color.argb(
                    (pulse * (if (excitedLights) 165f else 120f)).toInt(),
                    Color.red(color),
                    Color.green(color),
                    Color.blue(color)
                )
                canvas.drawCircle(bx, by, bulbR * 2.9f, bulbGlowPaint)

                bulbCorePaint.color = color
                bulbCorePaint.alpha = 245
                canvas.drawCircle(bx, by, bulbR, bulbCorePaint)
            }
        }
    }

    /**
     * Phase 1: NORMAL (before 23:59:00)
     */
    private fun drawNormalCountdownPanel(canvas: Canvas, w: Float, h: Float, isLandscape: Boolean) {
        val panelLeft = if (isLandscape) w * 0.44f else w * 0.06f
        val panelRight = w * 0.94f
        val panelCenterY = if (isLandscape) h * 0.50f else h * 0.25f
        val panelW = panelRight - panelLeft
        val panelCenterX = (panelLeft + panelRight) * 0.5f

        val state = countdownState

        val titleSize = (panelW * (if (isLandscape) 0.088f else 0.082f)).coerceIn(24f, 84f)
        headerPaint.textSize = titleSize
        headerPaint.setShadowLayer(titleSize * 0.25f, 0f, 0f, Color.argb(180, 255, 204, 77))

        val cardGap = panelW * 0.030f
        val cardW = (panelW - cardGap * 3f) / 4f
        val cardH = (cardW * (if (isLandscape) 1.08f else 1.16f)).coerceAtMost(h * 0.30f)

        val titleY = panelCenterY - cardH * 0.5f - titleSize * 0.72f
        canvas.drawText("До ${state.targetYear} года", panelCenterX, titleY, headerPaint)

        val subSize = (titleSize * 0.36f).coerceIn(14f, 30f)
        subHeaderPaint.textSize = subSize
        canvas.drawText("С наступающим Новым годом и Рождеством", panelCenterX, titleY + subSize * 1.45f, subHeaderPaint)

        val values = longArrayOf(state.days, state.hours, state.minutes, state.seconds)
        val labels = arrayOf(
            NewYearCountdownCalculator.pluralRu(state.days, "ДЕНЬ", "ДНЯ", "ДНЕЙ"),
            NewYearCountdownCalculator.pluralRu(state.hours, "ЧАС", "ЧАСА", "ЧАСОВ"),
            NewYearCountdownCalculator.pluralRu(state.minutes, "МИНУТА", "МИНУТЫ", "МИНУТ"),
            NewYearCountdownCalculator.pluralRu(state.seconds, "СЕКУНДА", "СЕКУНДЫ", "СЕКУНД")
        )

        val cardsTop = panelCenterY - cardH * 0.32f
        val cornerR = cardW * 0.16f
        cardBorderPaint.strokeWidth = (cardW * 0.022f).coerceIn(1.5f, 4f)

        val digitSize = (cardW * 0.48f).coerceAtMost(cardH * 0.48f)
        val labelSize = (cardW * 0.145f).coerceIn(10f, 24f)
        digitPaint.textSize = digitSize
        digitPaint.setShadowLayer(digitSize * 0.16f, 0f, 0f, Color.argb(140, 140, 210, 255))
        labelPaint.textSize = labelSize

        for (i in 0 until 4) {
            val left = panelLeft + i * (cardW + cardGap)
            val right = left + cardW
            val bottom = cardsTop + cardH
            reusableRect.set(left, cardsTop, right, bottom)

            canvas.drawRoundRect(reusableRect, cornerR, cornerR, cardBgPaint)
            canvas.drawRoundRect(reusableRect, cornerR, cornerR, cardBorderPaint)

            val cx = (left + right) * 0.5f
            val digitStr = if (i == 0 && values[i] >= 100) {
                values[i].toString()
            } else {
                String.format(Locale.US, "%02d", values[i])
            }
            canvas.drawText(digitStr, cx, cardsTop + cardH * 0.56f, digitPaint)
            canvas.drawText(labels[i], cx, cardsTop + cardH * 0.84f, labelPaint)
        }
    }

    /**
     * Phase 2: FINAL_MINUTE (23:59:00 -> 23:59:48)
     * 23:59:00..23:59:24: Solemn clock ticking & anticipation
     * 23:59:24..23:59:48: 4-quarter Kremlin chimes melody!
     */
    private fun drawFinalMinutePanel(canvas: Canvas, w: Float, h: Float, isLandscape: Boolean) {
        val panelLeft = if (isLandscape) w * 0.44f else w * 0.06f
        val panelRight = w * 0.94f
        val panelW = panelRight - panelLeft
        val panelCenterX = (panelLeft + panelRight) * 0.5f

        val state = countdownState
        val remSecFloat = state.remainingMillis / 1000f
        val isQuarterChimes = remSecFloat <= 36f

        val titleSize = (panelW * 0.066f).coerceIn(22f, 60f)
        val subSize = (titleSize * 0.44f).coerceIn(13f, 26f)
        headerPaint.textSize = titleSize
        headerPaint.setShadowLayer(titleSize * 0.28f, 0f, 0f, Color.argb(210, 255, 209, 102))
        subHeaderPaint.textSize = subSize

        val titleText = if (isQuarterChimes) {
            "ПЕРЕЗВОН КУРАНТОВ"
        } else {
            "До ${state.targetYear} года меньше минуты!"
        }
        val subText = if (isQuarterChimes) {
            "Загадайте желание и поднимите бокалы…"
        } else {
            "Приготовьтесь к бою Кремлёвских курантов"
        }

        val clockR: Float
        val clockCx: Float
        val clockCy: Float
        if (isLandscape) {
            clockR = min(panelW * 0.23f, h * 0.20f)
            clockCx = panelCenterX
            clockCy = h * 0.52f
            canvas.drawText(titleText, panelCenterX, h * 0.13f, headerPaint)
            canvas.drawText(subText, panelCenterX, h * 0.13f + subSize * 1.55f, subHeaderPaint)
        } else {
            clockR = min(panelW * 0.23f, h * 0.11f)
            clockCx = panelCenterX
            clockCy = h * 0.29f
            canvas.drawText(titleText, panelCenterX, h * 0.085f, headerPaint)
            canvas.drawText(subText, panelCenterX, h * 0.085f + subSize * 1.45f, subHeaderPaint)
        }

        val chimeShimmer = if (isQuarterChimes) 0.22f + 0.18f * sin(elapsedSec * 5f) else 0f
        drawKremlinClockFace(canvas, clockCx, clockCy, clockR, remSecFloat, strikePulse = chimeShimmer)

        val bigNumSize = (clockR * 0.50f).coerceIn(24f, 62f)
        digitPaint.textSize = bigNumSize
        digitPaint.setShadowLayer(bigNumSize * 0.25f, 0f, 0f, Color.argb(190, 255, 209, 102))
        val secDisplay = state.seconds.coerceIn(1L, 60L)
        val timeText = String.format(Locale.US, "00:%02d", secDisplay)
        canvas.drawText(timeText, clockCx, clockCy + clockR + bigNumSize * 1.15f, digitPaint)
    }

    /**
     * Phase 3: CHIMES (23:59:48 -> 00:00:00) — Final 12 strokes of the Spasskaya Tower bell!
     */
    private fun drawChimesPanel(canvas: Canvas, w: Float, h: Float, isLandscape: Boolean) {
        val panelLeft = if (isLandscape) w * 0.44f else w * 0.06f
        val panelRight = w * 0.94f
        val panelW = panelRight - panelLeft
        val panelCenterX = (panelLeft + panelRight) * 0.5f

        val state = countdownState
        val remSecFloat = state.remainingMillis / 1000f
        val elapsedInChimes = (12f - remSecFloat).coerceIn(0f, 11.999f)
        val strokeNumber = elapsedInChimes.toInt() + 1 // 1..12
        val fracSinceStroke = elapsedInChimes - elapsedInChimes.toInt()
        val strikePulse = (1f - fracSinceStroke).coerceIn(0f, 1f)

        val clockR: Float
        val clockCx: Float
        val clockCy: Float
        if (isLandscape) {
            clockR = min(panelW * 0.25f, h * 0.22f)
            clockCx = panelCenterX
            clockCy = h * 0.51f
        } else {
            clockR = min(panelW * 0.24f, h * 0.115f)
            clockCx = panelCenterX
            clockCy = h * 0.29f
        }

        val titleSize = (panelW * 0.068f).coerceIn(22f, 60f)
        headerPaint.textSize = titleSize
        headerPaint.setShadowLayer(titleSize * 0.30f, 0f, 0f, Color.argb(235, 255, 209, 102))
        canvas.drawText("БОЙ КУРАНТОВ", panelCenterX, if (isLandscape) h * 0.13f else h * 0.085f, headerPaint)

        // Expanding golden shockwave ring on every chime stroke
        val ringR = clockR * (1.02f + fracSinceStroke * 0.58f)
        chimeRingPaint.strokeWidth = (clockR * 0.05f * strikePulse).coerceAtLeast(1.5f)
        chimeRingPaint.alpha = (strikePulse * 220f).toInt().coerceIn(0, 220)
        canvas.drawCircle(clockCx, clockCy, ringR, chimeRingPaint)

        drawKremlinClockFace(canvas, clockCx, clockCy, clockR, remSecFloat, strikePulse = strikePulse)

        // Pulsing stroke counter ("Удар X из 12") + big countdown second
        val secNum = state.seconds.coerceIn(1L, 12L)
        val baseNumSize = (clockR * 0.62f).coerceIn(30f, 84f)
        val pulsedSize = baseNumSize * (1f + 0.16f * strikePulse * strikePulse)
        digitPaint.textSize = pulsedSize
        digitPaint.setShadowLayer(pulsedSize * 0.30f, 0f, 0f, Color.argb(235, 255, 196, 61))
        val numY = clockCy + clockR + baseNumSize * 1.05f
        canvas.drawText(secNum.toString(), clockCx, numY, digitPaint)

        val strokeLabelSize = (titleSize * 0.42f).coerceIn(13f, 26f)
        labelPaint.textSize = strokeLabelSize
        canvas.drawText("УДАР $strokeNumber ИЗ 12", clockCx, numY + strokeLabelSize * 1.35f, labelPaint)
    }

    /**
     * Phase 4: CELEBRATION (00:00:00 — Happy New Year!)
     */
    private fun drawCelebrationPanel(canvas: Canvas, w: Float, h: Float, isLandscape: Boolean) {
        val panelLeft = if (isLandscape) w * 0.42f else w * 0.05f
        val panelRight = w * 0.95f
        val panelW = panelRight - panelLeft
        val panelCenterX = (panelLeft + panelRight) * 0.5f
        val panelCenterY = if (isLandscape) h * 0.48f else h * 0.25f

        val state = countdownState
        val pulse = 1f + 0.035f * sin(elapsedSec * 3.4f)

        val titleSize = (panelW * (if (isLandscape) 0.105f else 0.095f) * pulse).coerceIn(28f, 96f)
        headerPaint.textSize = titleSize
        headerPaint.setShadowLayer(titleSize * 0.35f, 0f, 0f, Color.argb(235, 255, 200, 60))

        canvas.drawText("С Новым", panelCenterX, panelCenterY - titleSize * 0.25f, headerPaint)
        canvas.drawText("${state.targetYear} годом!", panelCenterX, panelCenterY + titleSize * 0.85f, headerPaint)

        val subSize = (titleSize * 0.34f).coerceIn(15f, 32f)
        subHeaderPaint.textSize = subSize
        canvas.drawText(
            "Пусть сбудутся самые заветные мечты!",
            panelCenterX,
            panelCenterY + titleSize * 1.55f,
            subHeaderPaint
        )
    }

    private fun drawKremlinClockFace(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        remainingSeconds: Float,
        strikePulse: Float
    ) {
        // Stylized Spasskaya Tower silhouette behind & above the clock face
        val towerHalfW = radius * 1.12f
        val towerTop = cy - radius * 1.12f
        val towerBottom = cy + radius * 1.05f
        reusableRect.set(cx - towerHalfW, towerTop, cx + towerHalfW, towerBottom)
        canvas.drawRoundRect(reusableRect, radius * 0.08f, radius * 0.08f, towerBrickPaint)

        // Green Kremlin spire tent roof
        val spireTipY = towerTop - radius * 0.88f
        reusablePath.reset()
        reusablePath.moveTo(cx, spireTipY)
        reusablePath.lineTo(cx + towerHalfW * 0.88f, towerTop + radius * 0.04f)
        reusablePath.lineTo(cx - towerHalfW * 0.88f, towerTop + radius * 0.04f)
        reusablePath.close()
        canvas.drawPath(reusablePath, towerRoofPaint)

        // Glowing Kremlin ruby star at the spire tip
        val rubyR = radius * 0.17f
        val rubyGlowR = rubyR * (2.6f + 0.9f * strikePulse)
        bulbGlowPaint.shader = RadialGradient(
            cx, spireTipY, rubyGlowR,
            Color.argb((180 + (strikePulse * 65f).toInt()).coerceIn(150, 245), 255, 42, 66),
            Color.argb(0, 255, 42, 66),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, spireTipY, rubyGlowR, bulbGlowPaint)
        bulbGlowPaint.shader = null
        reusablePath.reset()
        for (i in 0 until 10) {
            val angle = -PI / 2.0 + i * PI / 5.0
            val r = if (i % 2 == 0) rubyR else rubyR * 0.44f
            val px = cx + (r * cos(angle)).toFloat()
            val py = spireTipY + (r * sin(angle)).toFloat()
            if (i == 0) reusablePath.moveTo(px, py) else reusablePath.lineTo(px, py)
        }
        reusablePath.close()
        canvas.drawPath(reusablePath, rubyStarPaint)

        // Golden ambient halo around the Kremlin clock
        val glowR = radius * (1.38f + 0.18f * strikePulse)
        bulbGlowPaint.shader = RadialGradient(
            cx, cy, glowR,
            Color.argb((110 + (strikePulse * 90f).toInt()).coerceIn(90, 210), 255, 209, 102),
            Color.argb(0, 255, 209, 102),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, glowR, bulbGlowPaint)
        bulbGlowPaint.shader = null

        // Classic black/midnight-navy Kremlin face + double gold bezel
        canvas.drawCircle(cx, cy, radius, clockFacePaint)
        clockRimPaint.strokeWidth = (radius * 0.068f).coerceAtLeast(3f)
        canvas.drawCircle(cx, cy, radius, clockRimPaint)
        clockInnerRimPaint.strokeWidth = (radius * 0.022f).coerceAtLeast(1.2f)
        canvas.drawCircle(cx, cy, radius * 0.90f, clockInnerRimPaint)

        // Golden Roman numerals I..XII around the dial
        val romanSize = (radius * 0.175f).coerceIn(10f, 30f)
        clockRomanPaint.textSize = romanSize
        val numeralR = radius * 0.74f
        for (i in 0 until 12) {
            val angle = -PI / 2.0 + i * (2.0 * PI / 12.0)
            val nx = cx + (numeralR * cos(angle)).toFloat()
            val ny = cy + (numeralR * sin(angle)).toFloat() + romanSize * 0.36f
            canvas.drawText(romanNumerals[i], nx, ny, clockRomanPaint)
        }

        // Minute ticks around outer gold ring
        for (i in 0 until 60) {
            val angle = -PI / 2.0 + i * (2.0 * PI / 60.0)
            val isHour = i % 5 == 0
            val innerF = if (isHour) 0.86f else 0.88f
            clockTickPaint.strokeWidth = (radius * (if (isHour) 0.028f else 0.014f)).coerceAtLeast(1f)
            canvas.drawLine(
                cx + (radius * innerF * cos(angle)).toFloat(),
                cy + (radius * innerF * sin(angle)).toFloat(),
                cx + (radius * 0.92f * cos(angle)).toFloat(),
                cy + (radius * 0.92f * sin(angle)).toFloat(),
                clockTickPaint
            )
        }

        // Hands approaching 12:00:00
        val secElapsedInMin = (60f - remainingSeconds).coerceIn(0f, 60f)
        val minFrac = (59f + secElapsedInMin / 60f) / 60f
        val hourFrac = (11f + minFrac) / 12f

        val hourAngle = -PI / 2.0 + hourFrac * 2.0 * PI
        val minAngle = -PI / 2.0 + minFrac * 2.0 * PI
        val secAngle = -PI / 2.0 + (secElapsedInMin / 60.0) * 2.0 * PI

        // Golden hour hand
        clockHandPaint.color = Color.parseColor("#FFD166")
        clockHandPaint.strokeWidth = (radius * 0.068f).coerceAtLeast(3f)
        canvas.drawLine(
            cx, cy,
            cx + (radius * 0.44f * cos(hourAngle)).toFloat(),
            cy + (radius * 0.44f * sin(hourAngle)).toFloat(),
            clockHandPaint
        )

        // Golden minute hand
        clockHandPaint.strokeWidth = (radius * 0.044f).coerceAtLeast(2.2f)
        canvas.drawLine(
            cx, cy,
            cx + (radius * 0.63f * cos(minAngle)).toFloat(),
            cy + (radius * 0.63f * sin(minAngle)).toFloat(),
            clockHandPaint
        )

        // Crimson-gold second hand
        clockSecondHandPaint.strokeWidth = (radius * 0.022f).coerceAtLeast(1.5f)
        canvas.drawLine(
            cx - (radius * 0.14f * cos(secAngle)).toFloat(),
            cy - (radius * 0.14f * sin(secAngle)).toFloat(),
            cx + (radius * 0.72f * cos(secAngle)).toFloat(),
            cy + (radius * 0.72f * sin(secAngle)).toFloat(),
            clockSecondHandPaint
        )

        // Golden center pin
        canvas.drawCircle(cx, cy, radius * 0.068f, starTopPaint)
    }

    private fun drawTestBadge(canvas: Canvas, w: Float, h: Float) {
        val minDim = min(w, h)
        val textSize = (minDim * 0.026f).coerceIn(13f, 22f)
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
        for (flake in snowflakes) {
            flake.y += flake.speedY * dt
            if (flake.y - flake.radius > h) {
                flake.y = -flake.radius * 2f
                flake.x = random.nextFloat() * w
            }
            val drawX = (flake.x + sin(elapsedSec * flake.driftSpeed + flake.phase) * flake.driftAmp + w) % w
            snowPaint.alpha = flake.alpha
            canvas.drawCircle(drawX, flake.y, flake.radius, snowPaint)
        }
    }

    private fun updateAndDrawConfetti(canvas: Canvas, w: Float, h: Float, dt: Float) {
        for (c in confetti) {
            c.y += c.speedY * dt
            c.angle += c.spinSpeed * dt
            if (c.y - c.size > h) {
                c.y = -c.size * 2f
                c.x = random.nextFloat() * w
            }
            val drawX = (c.x + sin(elapsedSec * c.swaySpeed + c.phase) * c.swayAmp + w) % w
            confettiPaint.color = c.color
            canvas.save()
            canvas.translate(drawX, c.y)
            canvas.rotate(c.angle)
            reusableRect.set(-c.size * 0.6f, -c.size * 0.35f, c.size * 0.6f, c.size * 0.35f)
            canvas.drawRect(reusableRect, confettiPaint)
            canvas.restore()
        }
    }

    private fun spawnFireworkBurst(cx: Float, cy: Float) {
        val baseColor = fireworkPalette[random.nextInt(fireworkPalette.size)]
        val secondaryColor = fireworkPalette[random.nextInt(fireworkPalette.size)]
        val count = 36
        val scale = (min(width, height) / 720f).coerceAtLeast(0.6f)

        for (i in 0 until count) {
            val angle = (2.0 * PI * i / count) + (random.nextDouble() - 0.5) * 0.18
            val speed = (115f + random.nextFloat() * 195f) * scale
            fireworkParticles.add(
                FireworkParticle(
                    x = cx,
                    y = cy,
                    vx = (cos(angle) * speed).toFloat(),
                    vy = (sin(angle) * speed).toFloat(),
                    life = 0f,
                    maxLife = 1.0f + random.nextFloat() * 0.75f,
                    color = if (i % 3 == 0) secondaryColor else baseColor,
                    size = (2.2f + random.nextFloat() * 2.5f) * scale
                )
            )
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
            val minDelay = if (rapid) 0.45f else 0.75f
            val jitter = if (rapid) 0.65f else 0.95f
            nextFireworkSec = elapsedSec + minDelay + random.nextFloat() * jitter
            val bx = w * (0.14f + random.nextFloat() * 0.72f)
            val by = h * (0.12f + random.nextFloat() * 0.36f)
            spawnFireworkBurst(bx, by)
        }

        if (fireworkParticles.isEmpty()) return

        val gravity = min(w, h) * 0.18f
        val iter = fireworkParticles.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            p.life += dt
            if (p.life >= p.maxLife) {
                iter.remove()
                continue
            }
            val prevX = p.x
            val prevY = p.y
            p.vx *= (1f - 1.3f * dt).coerceAtLeast(0.85f)
            p.vy = p.vy * (1f - 1.1f * dt).coerceAtLeast(0.85f) + gravity * dt
            p.x += p.vx * dt
            p.y += p.vy * dt

            val progress = p.life / p.maxLife
            val alpha = ((1f - progress) * 255f).toInt().coerceIn(0, 255)

            fireworkPaint.color = p.color
            fireworkPaint.alpha = alpha
            fireworkPaint.strokeWidth = p.size * (1f - progress * 0.4f)
            canvas.drawLine(prevX, prevY, p.x, p.y, fireworkPaint)
            canvas.drawCircle(p.x, p.y, p.size * 0.65f, fireworkPaint)
        }
    }
}

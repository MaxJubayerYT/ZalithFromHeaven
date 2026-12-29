package com.movtery.zalithlauncher.ui.view

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.TypedArray
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * Material 3 Expressive-style morphing loading indicator.
 *
 * Continuously morphs between a circle, a rounded square and a four-point
 * sparkle while rotating. Drawn with a single [Path] on the UI thread; the
 * animator only runs while the view is attached, keeping it cheap on
 * low-end devices.
 */
class MorphingLoadingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val points = FloatArray(POINT_COUNT * 2)
    private var progress: Float = 0f
    private var animator: ValueAnimator? = null

    init {
        val typedValue = TypedValue()
        val resolved = context.theme.resolveAttribute(
            com.google.android.material.R.attr.colorPrimary, typedValue, true
        )
        paint.color = if (resolved) typedValue.data else 0xFF006877.toInt()
        if (attrs != null) {
            val typedArray: TypedArray = context.obtainStyledAttributes(
                attrs, intArrayOf(android.R.attr.colorPrimary)
            )
            runCatching {
                if (typedArray.hasValue(0)) {
                    paint.color = typedArray.getColor(0, paint.color)
                }
            }
            typedArray.recycle()
        }
        isFocusable = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startAnimating()
    }

    override fun onDetachedFromWindow() {
        stopAnimating()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) {
            startAnimating()
        } else {
            stopAnimating()
        }
    }

    private fun startAnimating() {
        if (animator == null) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = LOOP_DURATION_MS
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { animation ->
                    progress = animation.animatedValue as Float
                    invalidate()
                }
            }
        }
        if (!animator!!.isRunning) animator!!.start()
    }

    private fun stopAnimating() {
        animator?.cancel()
        animator = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = suggestedMinimumWidth.takeIf { it > 0 } ?: DEFAULT_SIZE_PX
        val width = resolveSize(desired, widthMeasureSpec)
        val height = resolveSize(desired, heightMeasureSpec)
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val radius = size * 0.36f

        val segment = (progress * SHAPE_COUNT) % SHAPE_COUNT
        val fromShape = segment.toInt()
        val toShape = (fromShape + 1) % SHAPE_COUNT
        val localT = smoothStep(segment - fromShape)
        val rotation = progress * (2f * PI.toFloat())

        computeMorphPoints(fromShape, toShape, localT, radius, points)

        path.reset()
        for (i in 0 until POINT_COUNT) {
            val rawX = points[i * 2]
            val rawY = points[i * 2 + 1]
            val cosR = cos(rotation)
            val sinR = sin(rotation)
            val x = cx + rawX * cosR - rawY * sinR
            val y = cy + rawX * sinR + rawY * cosR
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun smoothStep(t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        return clamped * clamped * (3f - 2f * clamped)
    }

    private fun computeMorphPoints(
        fromShape: Int,
        toShape: Int,
        localT: Float,
        radius: Float,
        out: FloatArray
    ) {
        for (i in 0 until POINT_COUNT) {
            val theta = (i.toDouble() / POINT_COUNT) * 2.0 * PI
            val (fromX, fromY) = shapePoint(fromShape, theta, radius.toDouble())
            val (toX, toY) = shapePoint(toShape, theta, radius.toDouble())
            out[i * 2] = (fromX + (toX - fromX) * localT).toFloat()
            out[i * 2 + 1] = (fromY + (toY - fromY) * localT).toFloat()
        }
    }

    private fun shapePoint(shape: Int, theta: Double, radius: Double): Pair<Double, Double> {
        val cosT = cos(theta)
        val sinT = sin(theta)
        return when (shape) {
            SHAPE_CIRCLE -> radius * cosT to radius * sinT
            SHAPE_ROUNDED_SQUARE -> {
                // Superellipse with exponent 4: circle -> squircle.
                val exponent = 2.0 / 4.0
                val x = radius * sign(cosT) * abs(cosT).pow(exponent)
                val y = radius * sign(sinT) * abs(sinT).pow(exponent)
                x to y
            }
            else -> {
                // Four-point sparkle: long points on the axes, pinched diagonals.
                val sparkle = 0.58 + 0.42 * abs(cos(2.0 * theta)).pow(0.7)
                (radius * sparkle * cosT) to (radius * sparkle * sinT)
            }
        }
    }

    companion object {
        private const val POINT_COUNT = 28
        private const val SHAPE_COUNT = 3
        private const val SHAPE_CIRCLE = 0
        private const val SHAPE_ROUNDED_SQUARE = 1
        private const val SHAPE_SPARKLE = 2
        private const val LOOP_DURATION_MS = 1600L
        private const val DEFAULT_SIZE_PX = 48
    }
}

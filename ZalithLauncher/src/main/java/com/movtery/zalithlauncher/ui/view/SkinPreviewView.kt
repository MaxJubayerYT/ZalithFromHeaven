package com.movtery.zalithlauncher.ui.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Flat front-facing Minecraft skin preview.
 *
 * Draws the classic/slim player model (head, torso, arms, legs, hat and body
 * overlay layers) from a 64x64 (or legacy 64x32 / proportionally scaled) skin
 * texture, with the cape (when available) behind the torso.
 */
class SkinPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var skinBitmap: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    var capeBitmap: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    var slimModel: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint().apply { isFilterBitmap = false }
    private val srcRect = Rect()
    private val dstRect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = (16 * densityScale()).toInt()
        val desiredHeight = (32 * densityScale()).toInt()
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    private fun densityScale(): Float = resources.displayMetrics.density * 4f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bitmap = skinBitmap ?: return
        val unit = minOf(width / 16f, height / 32f)
        if (unit <= 0f) return
        val originX = (width - 16 * unit) / 2f
        val originY = (height - 32 * unit) / 2f

        val legacy = isLegacy(bitmap)
        val slim = slimModel && !legacy

        // Cape behind the body.
        capeBitmap?.let { cape ->
            val capeSrc = capeSourceRect(cape)
            drawPart(canvas, cape, capeSrc, originX + 3 * unit, originY + 8 * unit, 10 * unit, 17 * unit)
        }

        // Legs
        drawPart(canvas, bitmap, scaleRect(8, 20, 12, 32, bitmap), originX + 4 * unit, originY + 20 * unit, 4 * unit, 12 * unit)
        val leftLegSrc = if (legacy) scaleRect(8, 20, 12, 32, bitmap) else scaleRect(20, 52, 24, 64, bitmap)
        drawPart(canvas, bitmap, leftLegSrc, originX + 8 * unit, originY + 20 * unit, 4 * unit, 12 * unit)

        // Torso
        drawPart(canvas, bitmap, scaleRect(20, 20, 28, 32, bitmap), originX + 4 * unit, originY + 8 * unit, 8 * unit, 12 * unit)

        // Arms
        if (slim) {
            drawPart(canvas, bitmap, scaleRect(46, 20, 49, 32, bitmap), originX + 1 * unit, originY + 8 * unit, 3 * unit, 12 * unit)
            val leftSlimSrc = if (legacy) scaleRect(46, 20, 49, 32, bitmap) else scaleRect(38, 52, 41, 64, bitmap)
            drawPart(canvas, bitmap, leftSlimSrc, originX + 12 * unit, originY + 8 * unit, 3 * unit, 12 * unit)
        } else {
            drawPart(canvas, bitmap, scaleRect(44, 20, 48, 32, bitmap), originX, originY + 8 * unit, 4 * unit, 12 * unit)
            val leftArmSrc = if (legacy) scaleRect(44, 20, 48, 32, bitmap) else scaleRect(36, 52, 40, 64, bitmap)
            drawPart(canvas, bitmap, leftArmSrc, originX + 12 * unit, originY + 8 * unit, 4 * unit, 12 * unit)
        }

        // Head
        drawPart(canvas, bitmap, scaleRect(8, 8, 16, 16, bitmap), originX + 4 * unit, originY, 8 * unit, 8 * unit)

        // Overlay layers (modern skins only)
        if (!legacy) {
            drawPart(canvas, bitmap, scaleRect(8, 32, 12, 44, bitmap), originX + 4 * unit, originY + 20 * unit, 4 * unit, 12 * unit)
            drawPart(canvas, bitmap, scaleRect(20, 32, 28, 44, bitmap), originX + 4 * unit, originY + 8 * unit, 8 * unit, 12 * unit)
            if (!slim) {
                drawPart(canvas, bitmap, scaleRect(44, 32, 48, 44, bitmap), originX, originY + 8 * unit, 4 * unit, 12 * unit)
            }
            drawPart(canvas, bitmap, scaleRect(40, 8, 48, 16, bitmap), originX + 4 * unit, originY, 8 * unit, 8 * unit)
        }
    }

    private fun drawPart(canvas: Canvas, bitmap: Bitmap, src: Rect, dstLeft: Float, dstTop: Float, dstWidth: Float, dstHeight: Float) {
        srcRect.set(src)
        dstRect.set(dstLeft, dstTop, dstLeft + dstWidth, dstTop + dstHeight)
        canvas.drawBitmap(bitmap, srcRect, dstRect, paint)
    }

    private fun capeSourceRect(cape: Bitmap): Rect {
        val cw = cape.width
        val ch = cape.height
        // Cape front face sits at x=10..20 of a 64-wide texture; modern capes
        // are 64x32, legacy ones 64x16. Fall back to the full width otherwise.
        val (left, right) = if (cw >= 64) {
            (10 * cw / 64) to (20 * cw / 64)
        } else {
            0 to cw
        }
        val bottom = if (ch >= 32) ch / 2 else ch
        return Rect(left, 0, right, bottom)
    }

    private fun isLegacy(bitmap: Bitmap): Boolean {
        // Legacy skins are proportionally 64x32 (height == width / 2).
        return bitmap.height * 2 <= bitmap.width + 2
    }

    private fun scaleRect(left: Int, top: Int, right: Int, bottom: Int, bitmap: Bitmap): Rect {
        val scaleX = bitmap.width / 64f
        val scaleY = bitmap.height / 64f
        return Rect(
            (left * scaleX).toInt(),
            (top * scaleY).toInt(),
            (right * scaleX).toInt().coerceAtMost(bitmap.width),
            (bottom * scaleY).toInt().coerceAtMost(bitmap.height)
        )
    }

    companion object {
        /**
         * Heuristic classic/slim detection used by several launchers: in a
         * slim (Alex) texture the outer columns of the arm regions are fully
         * transparent, while a classic (Steve) texture is opaque there.
         */
        fun detectSlimModel(bitmap: Bitmap): Boolean {
            if (bitmap.height * 2 <= bitmap.width + 2) return false // legacy
            val scaleX = bitmap.width / 64f
            val scaleY = bitmap.height / 64f
            fun isTransparent(x: Int, y: Int): Boolean {
                val px = (x * scaleX).toInt().coerceIn(0, bitmap.width - 1)
                val py = (y * scaleY).toInt().coerceIn(0, bitmap.height - 1)
                return (bitmap.getPixel(px, py) ushr 24) == 0
            }
            return isTransparent(40, 20) || isTransparent(54, 20) ||
                isTransparent(40, 52) || isTransparent(54, 52)
        }
    }
}

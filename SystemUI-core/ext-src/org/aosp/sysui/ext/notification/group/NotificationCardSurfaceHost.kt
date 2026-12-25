/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.aosp.sysui.ext.notification.group

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.TypedValue
import org.aosp.sysui.ext.features.notification.NotificationCardStyle

/**
 * Non-mirror companion renderer for OPPO ColorOS frosted-glass notification card surfaces and
 * 1dp luminous gradient rim borders. Used by `NotificationBackgroundView` and morphing group
 * overlays so all notification cards share one cohesive ColorOS liquid-glass aesthetic.
 */
class NotificationCardSurfaceHost(
    private val context: Context,
) {
    var cardStyle: NotificationCardStyle = NotificationCardStyle.ORIGINAL
    var stackedMaskColor: Int = 0

    private val fillPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

    private val maskPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

    private val borderPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpToPxF(BORDER_WIDTH_DP)
        }

    private val rectF = RectF()
    private val path = Path()
    private var cachedTop: Float = Float.NaN
    private var cachedBottom: Float = Float.NaN
    private var cachedIsDark: Boolean? = null

    fun isGlassSurfaceEnabled(): Boolean = cardStyle.enabled && cardStyle.drawGlassBorder

    /**
     * Draws the ColorOS frosted glass fill, optional OPPO covered stacking mask, and 1dp
     * top-to-bottom luminous rim border inside [bounds] using [cornerRadii]. Returns `true` if
     * the host handled drawing the card surface.
     */
    fun drawGlassCard(
        canvas: Canvas,
        bounds: Rect?,
        cornerRadii: FloatArray?,
        isDarkSurface: Boolean,
        hasBlurBehind: Boolean,
        tintColor: Int,
    ): Boolean {
        if (!isGlassSurfaceEnabled() || bounds == null || bounds.isEmpty) {
            return false
        }
        val strokeHalf = borderPaint.strokeWidth * 0.5f
        val left = bounds.left + strokeHalf
        val top = bounds.top + strokeHalf
        val right = bounds.right - strokeHalf
        val bottom = bounds.bottom - strokeHalf
        if (right <= left || bottom <= top) {
            return false
        }

        val radii = resolveRadii(cornerRadii)
        rectF.set(left, top, right, bottom)
        path.reset()
        path.addRoundRect(rectF, radii, Path.Direction.CW)

        fillPaint.color = resolveFillColor(isDarkSurface, hasBlurBehind, tintColor)
        canvas.drawPath(path, fillPaint)

        if (stackedMaskColor != 0) {
            maskPaint.color = stackedMaskColor
            canvas.drawPath(path, maskPaint)
        }

        ensureBorderShader(top, bottom, isDarkSurface)
        canvas.drawPath(path, borderPaint)
        return true
    }

    /** Convenience helper for drawing a uniform-radius glass card (e.g. morphing overlay). */
    fun drawUniformGlassCard(
        canvas: Canvas,
        width: Int,
        height: Int,
        cornerRadiusPx: Float,
        isDarkSurface: Boolean,
        opaqueForMorph: Boolean,
    ) {
        if (width <= 0 || height <= 0) return
        val strokeHalf = borderPaint.strokeWidth * 0.5f
        rectF.set(strokeHalf, strokeHalf, width - strokeHalf, height - strokeHalf)
        val r = cornerRadiusPx.coerceAtLeast(dpToPxF(cardStyle.cardCornerRadiusDp.toFloat()))
        path.reset()
        path.addRoundRect(rectF, r, r, Path.Direction.CW)

        fillPaint.color =
            if (isDarkSurface) {
                if (opaqueForMorph) Color.argb(232, 92, 96, 104)
                else Color.argb(148, 122, 126, 134)
            } else {
                if (opaqueForMorph) Color.argb(244, 244, 245, 249)
                else Color.argb(214, 245, 246, 250)
            }
        canvas.drawPath(path, fillPaint)

        ensureBorderShader(rectF.top, rectF.bottom, isDarkSurface)
        canvas.drawPath(path, borderPaint)
    }

    private fun resolveRadii(cornerRadii: FloatArray?): FloatArray {
        val defaultRadius = dpToPxF(cardStyle.cardCornerRadiusDp.toFloat())
        if (cornerRadii != null && cornerRadii.size == 8) {
            var anyPositive = false
            for (v in cornerRadii) {
                if (v > 1f) {
                    anyPositive = true
                    break
                }
            }
            if (anyPositive) {
                return cornerRadii
            }
        }
        return floatArrayOf(
            defaultRadius,
            defaultRadius,
            defaultRadius,
            defaultRadius,
            defaultRadius,
            defaultRadius,
            defaultRadius,
            defaultRadius,
        )
    }

    private fun resolveFillColor(
        isDarkSurface: Boolean,
        hasBlurBehind: Boolean,
        tintColor: Int,
    ): Int {
        // Respect explicit notification color tint (e.g. call / colorized media) softly if set.
        val hasCustomTint = tintColor != 0 && Color.alpha(tintColor) > 0
        if (isDarkSurface) {
            val alpha = if (hasBlurBehind) 118 else 156
            return if (hasCustomTint) {
                Color.argb(
                    alpha,
                    ((Color.red(tintColor) + 124) / 2).coerceIn(0, 255),
                    ((Color.green(tintColor) + 128) / 2).coerceIn(0, 255),
                    ((Color.blue(tintColor) + 136) / 2).coerceIn(0, 255),
                )
            } else {
                Color.argb(alpha, 126, 130, 138)
            }
        }
        val alpha = if (hasBlurBehind) 196 else 224
        return Color.argb(alpha, 246, 247, 251)
    }

    private fun ensureBorderShader(top: Float, bottom: Float, isDarkSurface: Boolean) {
        if (cachedTop == top && cachedBottom == bottom && cachedIsDark == isDarkSurface) {
            return
        }
        cachedTop = top
        cachedBottom = bottom
        cachedIsDark = isDarkSurface
        val colors =
            if (isDarkSurface) {
                intArrayOf(
                    Color.argb(122, 255, 255, 255),
                    Color.argb(46, 255, 255, 255),
                    Color.argb(82, 255, 255, 255),
                )
            } else {
                intArrayOf(
                    Color.argb(210, 255, 255, 255),
                    Color.argb(60, 255, 255, 255),
                    Color.argb(38, 0, 0, 0),
                )
            }
        borderPaint.shader =
            LinearGradient(
                0f,
                top,
                0f,
                bottom,
                colors,
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
    }

    private fun dpToPxF(dp: Float): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            context.resources.displayMetrics,
        )

    companion object {
        private const val BORDER_WIDTH_DP = 1.0f
    }
}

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
package org.aosp.sysui.ext.features.notification.impl

import org.aosp.sysui.ext.features.notification.DynamicStackCardInput
import org.aosp.sysui.ext.features.notification.DynamicStackCardOutput
import org.aosp.sysui.ext.features.notification.NotificationStackingEx
import org.aosp.sysui.ext.features.notification.NotificationStackingSpec
import org.aosp.sysui.ext.features.notification.StaticStackCardInput
import org.aosp.sysui.ext.features.notification.StaticStackCardOutput
import org.aosp.sysui.ext.runtime.ExtLifecycleController
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure-JVM implementation of OPPO ColorOS notification stacking extracted from `chenpeigen2/oppo`:
 * - Shade dynamic damping stack (`DynamicStackAlgorithm`): smooth translation damping over 40dp,
 *   scale damping (`1.0 -> 0.8`) over `1.5 * (30dp + h)`, bottom fade-out over 12dp, and large
 *   notification height capping (`> 134dp` -> `98dp`).
 * - Lockscreen static stack (`StaticStackAlgorithm`): up to 2 peeking stacked cards (`0.90x` @ 29dp
 *   and `0.80x` @ 26dp) with center-pivot Y compensation; cards beyond 2 peeking layers are hidden.
 * - Covered mask color (`NotificationStackedProgressTransformer`): two-phase ARGB interpolation
 *   with cubic-bezier ease-out `(0, 1, 0.5, 1)` on `[0, 0.5]` and linear on `(0.5, 1.0]`.
 */
class OplusNotificationStackingExImpl @Inject constructor() : NotificationStackingEx {
    private val lifecycle = ExtLifecycleController()

    override fun start() {
        lifecycle.start()
    }

    override fun close() {
        lifecycle.close()
    }

    override fun spec(): NotificationStackingSpec = COLOROS_STACKING_SPEC

    override fun evaluateDynamicCard(input: DynamicStackCardInput): DynamicStackCardOutput {
        val s = COLOROS_STACKING_SPEC
        val d = input.density.coerceAtLeast(0.5f)
        val translationDampingPx = s.translationDampingHeightDp * d
        val scaleDampingBasePx = s.scaleDampingBaseHeightDp * d
        val fadeOutRangePx = s.fadeOutRangeDp * d
        val largeNotifPx = s.largeNotificationHeightDp * d
        val limitedLargePx = s.stackedLargeNotificationLimitedHeightDp * d

        // stackViewHeight: cap tall shade cards (>134dp) to 98dp so they don't blow up the stack.
        val effectiveHeight =
            if (!input.isKeyguard && input.heightPx > largeNotifPx && input.heightPx > limitedLargePx) {
                limitedLargePx
            } else {
                input.heightPx.coerceAtLeast(1f)
            }

        val y = input.yTranslationPx
        val bottomBorder = input.bottomBorderPx

        // 1. Translation damping (DynamicStackAlgorithm.computeDampedTranslationY)
        val translationStart =
            if (input.restartStack) bottomBorder - effectiveHeight
            else bottomBorder - (translationDampingPx + effectiveHeight)
        val rawDampedY =
            if (y <= translationStart) {
                y
            } else {
                val denom = (translationDampingPx + effectiveHeight).coerceAtLeast(1f)
                val t = ((y - translationStart) / denom).coerceIn(0f, 1f)
                lerp(translationStart, bottomBorder - effectiveHeight, t)
            }

        // 2. Scale damping (DynamicStackAlgorithm.computeDampedStackLayout)
        val scaleStart =
            if (input.restartStack) bottomBorder - effectiveHeight
            else bottomBorder - (scaleDampingBasePx + effectiveHeight)
        val scaleFraction =
            if (y <= scaleStart) {
                0f
            } else {
                val denom = ((scaleDampingBasePx + effectiveHeight) * 1.5f).coerceAtLeast(1f)
                ((y - scaleStart) / denom).coerceIn(0f, 1f)
            }
        val startScale = if (input.isKeyguard) s.keyguardStartScale else s.shadeStartScale
        val scale =
            if (scaleFraction > 0f) {
                lerp(startScale, s.minScale, scaleFraction)
            } else {
                1.0f
            }

        // Compensate for center-pivot Y shrinkage so visual bottom aligns cleanly with bottomBorder.
        val pivotComp = if (scale < 1.0f) (1.0f - scale) * effectiveHeight * 0.5f else 0f
        val dampedY = rawDampedY + pivotComp

        // 3. Covered stacked progress (DynamicStackAlgorithm.updateStackedProgress)
        val prevBottom = input.prevCardBottomPx
        val stackedProgress =
            if (prevBottom != null && prevBottom > dampedY) {
                ((prevBottom - dampedY) / effectiveHeight).coerceIn(0f, 1f)
            } else if (scaleFraction > 0f) {
                scaleFraction.coerceIn(0f, 1f)
            } else {
                0f
            }

        // 4. Bottom fade-out & hiding once pushed past ~2 stacked layers below bottomBorder
        val fadeStart = bottomBorder + effectiveHeight + translationDampingPx
        val overflowPastBorder = (y + effectiveHeight) - fadeStart
        val alpha =
            if (overflowPastBorder <= 0f) {
                1.0f
            } else {
                (1.0f - overflowPastBorder / max(fadeOutRangePx, 1f)).coerceIn(0f, 1f)
            }
        val hidden = alpha <= 0.01f

        return DynamicStackCardOutput(
            translationYPx = dampedY,
            scale = scale,
            scaleFraction = scaleFraction,
            alpha = alpha,
            stackedProgress = stackedProgress,
            hidden = hidden,
        )
    }

    override fun evaluateStaticKeyguardStack(
        cards: List<StaticStackCardInput>,
        bottomBorderPx: Float,
        density: Float,
    ): List<StaticStackCardOutput> {
        if (cards.size <= 1) {
            return cards.map { StaticStackCardOutput(translationYPx = it.yTranslationPx) }
        }
        val s = COLOROS_STACKING_SPEC
        val d = density.coerceAtLeast(0.5f)
        val firstVisiblePx = s.firstKeyguardVisibleHeightDp * d
        val secondVisiblePx = s.secondKeyguardVisibleHeightDp * d

        // Find first card overflowing bottomBorder (StaticStackAlgorithm.apply TOP_STACK)
        val firstOverflowIdx =
            cards.indexOfFirst { it.yTranslationPx + it.heightPx > bottomBorderPx }
        if (firstOverflowIdx < 0) {
            return cards.map { StaticStackCardOutput(translationYPx = it.yTranslationPx) }
        }

        val prevIdx = (firstOverflowIdx - 1).coerceAtLeast(0)
        val prevCard = cards[prevIdx]
        val remainingSpace = bottomBorderPx - (prevCard.yTranslationPx + prevCard.heightPx)
        val requiredPeeking =
            if (firstOverflowIdx != cards.lastIndex) firstVisiblePx + secondVisiblePx
            else firstVisiblePx
        val startStackedIdx =
            (if (remainingSpace <= requiredPeeking) firstOverflowIdx - 1 else firstOverflowIdx)
                .coerceAtLeast(1)
        val maxVisibleExclusive = startStackedIdx + 2

        val results = ArrayList<StaticStackCardOutput>(cards.size)
        var currentBottom = 0f
        for (i in cards.indices) {
            val card = cards[i]
            if (i < startStackedIdx) {
                val cardBottom = (card.yTranslationPx + card.heightPx).coerceAtMost(bottomBorderPx)
                currentBottom = cardBottom
                results.add(
                    StaticStackCardOutput(
                        translationYPx = card.yTranslationPx,
                        scale = 1.0f,
                        stackedProgress = 0f,
                        hidden = false,
                    )
                )
            } else {
                val visible = i < maxVisibleExclusive
                val isFirstStacked = i == startStackedIdx
                if (visible) {
                    currentBottom += if (isFirstStacked) firstVisiblePx else secondVisiblePx
                }
                val scale = (0.9f - (i - startStackedIdx) * 0.1f).coerceAtLeast(0.1f)
                val progress = if (isFirstStacked) 0.5f else 1.0f
                val h = card.heightPx.coerceAtLeast(1f)
                val scaledH = h * scale
                val pivotComp = (h - scaledH) * 0.5f
                val y = currentBottom - scaledH - pivotComp
                results.add(
                    StaticStackCardOutput(
                        translationYPx = y,
                        scale = scale,
                        stackedProgress = progress,
                        hidden = !visible,
                    )
                )
            }
        }
        return results
    }

    override fun evaluateMaskColor(stackedProgress: Float, isDarkSurface: Boolean): Int {
        val p = stackedProgress.coerceIn(0f, 1f)
        if (p <= 0.001f) return 0
        val s = COLOROS_STACKING_SPEC
        val halfColor = if (isDarkSurface) s.darkHalfMaskColor else s.lightHalfMaskColor
        val fullColor = if (isDarkSurface) s.darkFullMaskColor else s.lightFullMaskColor
        return if (p <= 0.5f) {
            val localT = (p / 0.5f).coerceIn(0f, 1f)
            val curved = evalHalfMaskBezier(localT)
            lerpArgb(0, halfColor, curved)
        } else {
            val localT = ((p - 0.5f) / 0.5f).coerceIn(0f, 1f)
            lerpArgb(halfColor, fullColor, localT)
        }
    }

    /**
     * Pure-JVM evaluator for OPPO `PathInterpolator(0f, 1f, 0.5f, 1f)` (fast ease-out curve on
     * `[0, 0.5]` half-stack mask ramp).
     */
    private fun evalHalfMaskBezier(x: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        // Solve cubic Bezier X(u) = 3*(1-u)^2*u*0 + 3*(1-u)*u^2*0.5 + u^3 = 1.5*u^2 - 0.5*u^3 = x
        var lo = 0f
        var hi = 1f
        for (iter in 0 until 12) {
            val mid = (lo + hi) * 0.5f
            val bx = 1.5f * mid * mid - 0.5f * mid * mid * mid
            if (bx < x) lo = mid else hi = mid
        }
        val u = (lo + hi) * 0.5f
        val inv = 1f - u
        // Y(u) = 3*inv^2*u*1 + 3*inv*u^2*1 + u^3 = 1 - (1 - u)^3
        return (1f - inv * inv * inv).coerceIn(0f, 1f)
    }

    private fun lerp(start: Float, end: Float, t: Float): Float = start + (end - start) * t

    private fun lerpArgb(startColor: Int, endColor: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        val a0 = (startColor ushr 24) and 0xFF
        val r0 = (startColor ushr 16) and 0xFF
        val g0 = (startColor ushr 8) and 0xFF
        val b0 = startColor and 0xFF

        val a1 = (endColor ushr 24) and 0xFF
        val r1 = (endColor ushr 16) and 0xFF
        val g1 = (endColor ushr 8) and 0xFF
        val b1 = endColor and 0xFF

        val a = (a0 + (a1 - a0) * f).roundToInt().coerceIn(0, 255)
        val r = (r0 + (r1 - r0) * f).roundToInt().coerceIn(0, 255)
        val g = (g0 + (g1 - g0) * f).roundToInt().coerceIn(0, 255)
        val b = (b0 + (b1 - b0) * f).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    companion object {
        private val COLOROS_STACKING_SPEC =
            NotificationStackingSpec(
                enabled = true,
                hideNativeShelf = true,
                minWindowHeightDp = 480,
                translationDampingHeightDp = 40,
                scaleDampingBaseHeightDp = 30,
                fadeOutRangeDp = 12,
                largeNotificationHeightDp = 134,
                stackedLargeNotificationLimitedHeightDp = 98,
                firstKeyguardVisibleHeightDp = 29,
                secondKeyguardVisibleHeightDp = 26,
                shadeStartScale = 1.0f,
                keyguardStartScale = 0.95f,
                minScale = 0.8f,
                darkHalfMaskColor = 0x0AFFFFFF,
                darkFullMaskColor = 0x14FFFFFF,
                lightHalfMaskColor = 0x0A000000,
                lightFullMaskColor = 0x14000000,
            )
    }
}

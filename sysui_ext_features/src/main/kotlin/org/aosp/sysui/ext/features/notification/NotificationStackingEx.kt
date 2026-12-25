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
package org.aosp.sysui.ext.features.notification

import org.aosp.sysui.ext.api.ExtLifecycle

/**
 * Strongly-typed specification for OPPO ColorOS notification stacking (shade dynamic damping
 * stack + keyguard static 2-card peeking stack + two-phase covered mask colors).
 * Default [ORIGINAL] preserves native AOSP `NotificationShelf` behavior.
 */
data class NotificationStackingSpec(
    val enabled: Boolean = false,
    val hideNativeShelf: Boolean = false,
    val minWindowHeightDp: Int = 480,
    val translationDampingHeightDp: Int = 40,
    val scaleDampingBaseHeightDp: Int = 30,
    val fadeOutRangeDp: Int = 12,
    val largeNotificationHeightDp: Int = 134,
    val stackedLargeNotificationLimitedHeightDp: Int = 98,
    val firstKeyguardVisibleHeightDp: Int = 29,
    val secondKeyguardVisibleHeightDp: Int = 26,
    val shadeStartScale: Float = 1.0f,
    val keyguardStartScale: Float = 0.95f,
    val minScale: Float = 0.8f,
    val darkHalfMaskColor: Int = 0x0AFFFFFF,
    val darkFullMaskColor: Int = 0x14FFFFFF,
    val lightHalfMaskColor: Int = 0x0A000000,
    val lightFullMaskColor: Int = 0x14000000,
) {
    companion object {
        @JvmField val ORIGINAL: NotificationStackingSpec = NotificationStackingSpec()
    }
}

/** Input for evaluating one card in the shade dynamic stacking zone (values in px). */
data class DynamicStackCardInput(
    val yTranslationPx: Float,
    val heightPx: Float,
    val bottomBorderPx: Float,
    val prevCardBottomPx: Float?,
    val restartStack: Boolean,
    val isKeyguard: Boolean,
    val density: Float,
)

/** Computed visual transform for one card in the dynamic stacking zone. */
data class DynamicStackCardOutput(
    val translationYPx: Float,
    val scale: Float = 1.0f,
    val scaleFraction: Float = 0.0f,
    val alpha: Float = 1.0f,
    val stackedProgress: Float = 0.0f,
    val hidden: Boolean = false,
)

/** Input for one card in the lockscreen static stacking pass (values in px). */
data class StaticStackCardInput(
    val yTranslationPx: Float,
    val heightPx: Float,
)

/** Computed visual transform for one card in the lockscreen static stacking pass. */
data class StaticStackCardOutput(
    val translationYPx: Float,
    val scale: Float = 1.0f,
    val stackedProgress: Float = 0.0f,
    val hidden: Boolean = false,
)

/**
 * Extension contract for OPPO ColorOS notification stacking (`DynamicStackAlgorithm`,
 * `StaticStackAlgorithm`, and `NotificationStackedProgressTransformer` two-phase mask color).
 * Default methods preserve native AOSP behavior.
 */
interface NotificationStackingEx : ExtLifecycle {
    fun spec(): NotificationStackingSpec = NotificationStackingSpec.ORIGINAL

    fun isEnabledForScreenHeight(screenHeightDp: Int): Boolean =
        spec().enabled && screenHeightDp > spec().minWindowHeightDp

    fun evaluateDynamicCard(input: DynamicStackCardInput): DynamicStackCardOutput =
        DynamicStackCardOutput(translationYPx = input.yTranslationPx)

    fun evaluateStaticKeyguardStack(
        cards: List<StaticStackCardInput>,
        bottomBorderPx: Float,
        density: Float,
    ): List<StaticStackCardOutput> =
        cards.map { StaticStackCardOutput(translationYPx = it.yTranslationPx) }

    fun evaluateMaskColor(stackedProgress: Float, isDarkSurface: Boolean): Int = 0

    companion object {
        @JvmField val EMPTY: NotificationStackingEx = object : NotificationStackingEx {}
    }
}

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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/** Strongly-typed spacing and typography metrics for grouped notifications (in dp). */
data class NotificationGroupSpacing(
    val dividerHeightDp: Int,
    val childPaddingDp: Int,
    val collapsedBottomPaddingDp: Int,
    val collapsedTopPaddingDp: Int,
    val expandHeaderPaddingTopDp: Int,
    val headerTitleTextSizeDp: Int,
    val collapseButtonSizeDp: Int,
    val countPillHeightDp: Int,
    val countPillTextSizeDp: Int,
)

/** Header and card chrome policy for grouped notifications. */
data class NotificationGroupHeaderStyle(
    val useCustomExpandedHeader: Boolean = false,
    val hideDefaultHeaderChromeWhenExpanded: Boolean = false,
    val useCollapsedCardOverlay: Boolean = false,
    val roundAllExpandedChildren: Boolean = false,
    val showIndependentChildCardsDuringTransition: Boolean = false,
) {
    companion object {
        @JvmField val ORIGINAL: NotificationGroupHeaderStyle = NotificationGroupHeaderStyle()
    }
}

/** Spring curve specification parameterized by response (seconds) and bounce (`1 - dampingRatio`). */
data class NotificationGroupSpringSpec(
    val response: Float,
    val bounce: Float,
)

/**
 * Per-channel spring animation choreography for grouped notification expand/collapse transitions,
 * mirroring ColorOS `GroupExpansionAnimParams`.
 */
data class NotificationGroupAnimSpec(
    val durationMs: Long,
    val splitPoint: Float,
    val progressSpring: NotificationGroupSpringSpec,
    val headerAlphaSpring: NotificationGroupSpringSpec,
    val contentAlphaSpring: NotificationGroupSpringSpec,
    val childScaleSpring: NotificationGroupSpringSpec,
    val childTranslationSpring: NotificationGroupSpringSpec,
    val groupHeightSpring: NotificationGroupSpringSpec,
    val headerCollapsedOffsetDp: Int,
    val maxHeaderBlurRadiusPx: Float,
)

/**
 * Pure analytical spring curve evaluator matching ColorOS `COUISpringInterpolator(response, bounce)`
 * (`stiffness = (2π / response)^2`, `dampingRatio = 1 - bounce`, normalized by `f(1.0)`).
 */
object OplusSpringCurve {
    fun evaluate(response: Double, bounce: Double, fraction: Float): Float {
        if (fraction <= 0f) return 0f
        if (fraction >= 1f) return 1f
        val safeResponse = if (response == 0.0) 1.0 else response
        val stiffness = (2.0 * PI / safeResponse).pow(2.0)
        val omega = sqrt(if (stiffness <= 0.0) 40.0 else stiffness)
        val rawDamping = 1.0 - bounce
        val damping = if (rawDamping <= 0.0) 1.15 else rawDamping
        val finalVal = rawValue(omega, damping, 1.0)
        val norm = if (finalVal == 0.0 || finalVal.isNaN()) 1.0 else finalVal
        return (rawValue(omega, damping, fraction.toDouble()) / norm).toFloat()
    }

    private fun rawValue(omega: Double, damping: Double, t: Double): Double {
        val decay = exp(-damping * omega * t)
        val remainder =
            when {
                damping < 1.0 -> {
                    val omegaD = omega * sqrt(1.0 - damping * damping)
                    val impulse = (damping * omega) / omegaD
                    (cos(omegaD * t) + impulse * sin(omegaD * t)) * decay
                }
                damping == 1.0 -> (1.0 + omega * t) * decay
                else -> {
                    val s = omega * sqrt(damping * damping - 1.0)
                    val u = t * s
                    ((cosh(u) * s) + (sinh(u) * (damping * omega))) * (decay / s)
                }
            }
        return 1.0 - remainder
    }
}

/** Input describing one child row inside a notification group container. */
data class NotificationGroupStyleRequest(
    val childIndex: Int,
    val childCount: Int,
    val isExpanded: Boolean,
    val isExpanding: Boolean,
    val expandFraction: Float,
)

/** Visual transform computed for one child row inside a notification group container. */
data class NotificationGroupChildTransform(
    val scale: Float = 1f,
    val alphaMultiplier: Float = 1f,
) {
    companion object {
        @JvmField val IDENTITY: NotificationGroupChildTransform = NotificationGroupChildTransform()
    }
}

/**
 * Card surface, corner radius, inter-card spacing, and collapsed single-card styling policy for
 * ColorOS notification alignment. Default `ORIGINAL` preserves native AOSP behavior.
 */
data class NotificationCardStyle(
    val enabled: Boolean = false,
    val cardCornerRadiusDp: Int = 24,
    val cardGapDp: Int = 10,
    val roundAllCards: Boolean = false,
    val useColorOsSingleCardOverlay: Boolean = false,
    val drawGlassBorder: Boolean = false,
    val appIconSizeDp: Int = 38,
    val appIconCornerRadiusDp: Int = 10,
    val countBadgeHeightDp: Int = 18,
    val lineAvatarSizeDp: Int = 16,
    val lineGapDp: Int = 6,
    val horizontalPaddingStartDp: Int = 14,
    val horizontalPaddingEndDp: Int = 16,
    val verticalPaddingDp: Int = 14,
) {
    companion object {
        @JvmField val ORIGINAL: NotificationCardStyle = NotificationCardStyle()
    }
}

/**
 * Extension contract for grouped notification styling (expanded header, collapsed summary card
 * overlay, icon count pill, spacing, spring transition choreography, and child card transforms)
 * as well as ColorOS card surface and collapsed single-card presentation.
 * Default methods preserve native AOSP behavior.
 */
interface NotificationGroupStyleEx : ExtLifecycle {
    /** Spacing metrics in dp, or null to preserve AOSP resource dimens. */
    fun spacing(): NotificationGroupSpacing? = null

    /** Header and card presentation policy for expanded/collapsed groups. */
    fun headerStyle(): NotificationGroupHeaderStyle = NotificationGroupHeaderStyle.ORIGINAL

    /** Card surface, corner radius, gap, and single-card presentation policy. */
    fun cardStyle(): NotificationCardStyle = NotificationCardStyle.ORIGINAL

    /** Per-channel spring choreography for expand/collapse, or null for native AOSP animation. */
    fun expandAnimSpec(expanding: Boolean): NotificationGroupAnimSpec? = null

    /** Number of peeking card layers rendered behind the collapsed top card. */
    fun collapsedStackLayerCount(): Int = 0

    /** Per-child transform for stacked card depth during expansion transitions. */
    fun childTransform(request: NotificationGroupStyleRequest): NotificationGroupChildTransform =
        NotificationGroupChildTransform.IDENTITY

    /** Two-phase overlay height-clip progress (`0f -> 1f` across `0 .. splitPoint`). */
    fun overlayClipProgress(progress: Float, expanding: Boolean): Float = 1f

    /** Two-phase overlay fade alpha (`1f` until `splitPoint`, then `1f -> 0f` to `1f`). */
    fun overlayFadeAlpha(progress: Float, expanding: Boolean): Float = 0f

    /** Alpha for the custom expanded group header (`0f` collapsed -> `1f` expanded). */
    fun expandedHeaderAlpha(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 1f else 0f

    /** Alpha for the collapsed summary card overlay (`1f` collapsed -> `0f` expanded). */
    fun collapsedOverlayAlpha(expandFraction: Float, isExpanded: Boolean): Float = 0f

    /** Scale for the collapsed group count pill badge (`1f` collapsed -> `0f` expanded). */
    fun collapsedBadgeScale(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 0f else 1f

    /** Optional transition blur radius (in px) for the custom expanded group header. */
    fun expandedHeaderBlurRadius(expandFraction: Float, isExpanded: Boolean): Float = 0f

    companion object {
        @JvmField val EMPTY: NotificationGroupStyleEx = object : NotificationGroupStyleEx {}
    }
}

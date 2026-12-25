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

import org.aosp.sysui.ext.features.notification.NotificationGroupAnimSpec
import org.aosp.sysui.ext.features.notification.NotificationGroupChildTransform
import org.aosp.sysui.ext.features.notification.NotificationGroupHeaderStyle
import org.aosp.sysui.ext.features.notification.NotificationGroupSpacing
import org.aosp.sysui.ext.features.notification.NotificationGroupSpringSpec
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleEx
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleRequest
import org.aosp.sysui.ext.runtime.ExtLifecycleController
import javax.inject.Inject
import kotlin.math.max

/**
 * OPPO ColorOS 17 grouped notification presentation & spring choreography:
 * - Collapsed state: single clean flat preview card (rounded app icon + corner count pill badge +
 *   up to 3 stacked single-line message previews + right-aligned timestamp, no chevron).
 * - Expanded state: clean `20dp` semibold group title + `26dp` oval collapse chevron button,
 *   independent full-rounded child cards, restored child icons, `8dp` card gap, and `1.0f` scale.
 * - Transition (`GroupExpansionAnimParams` + `OplusNotificationChildrenContainerOverlayExImpl`):
 *   - Independent child cards from frame 1 (no giant stretching parent background box).
 *   - Two-phase split choreography (`splitPoint = 0.30f` expand / `0.40f` collapse): phase 1 keeps
 *     collapsed card opaque while morphing/clipping its rounded outline height toward child 0 as
 *     it glides down with child 0; phase 2 cross-fades the collapsed card out into child 0.
 *   - Expanded header glides up `24dp -> 0dp`, unblurs (`30px -> 0px` RenderEffect), and fades in
 *     while the count pill badge scales smoothly `1f -> 0f`.
 *   - Children fan out with per-channel ColorOS spring physics (`COUISpringInterpolator` math)
 *     and depth scale `max(0.1f, 1.0f - index * 0.05f) -> 1.0f`.
 */
class OplusNotificationGroupStyleExImpl @Inject constructor() : NotificationGroupStyleEx {
    private val lifecycle = ExtLifecycleController()

    override fun start() {
        lifecycle.start()
    }

    override fun close() {
        lifecycle.close()
    }

    override fun spacing(): NotificationGroupSpacing = COLOROS_SPACING

    override fun headerStyle(): NotificationGroupHeaderStyle = COLOROS_HEADER_STYLE

    override fun expandAnimSpec(expanding: Boolean): NotificationGroupAnimSpec =
        if (expanding) EXPAND_ANIM_SPEC else COLLAPSE_ANIM_SPEC

    override fun collapsedStackLayerCount(): Int = 0

    override fun childTransform(
        request: NotificationGroupStyleRequest
    ): NotificationGroupChildTransform {
        return when {
            request.isExpanding -> {
                val f = request.expandFraction.coerceIn(0f, 1f)
                val baseScale =
                    if (request.childIndex <= 0) 1f
                    else max(MIN_STACK_SCALE, 1f - request.childIndex * STACK_SCALE_STEP)
                NotificationGroupChildTransform(
                    scale = baseScale + (1f - baseScale) * f,
                    alphaMultiplier = f,
                )
            }
            request.isExpanded -> NotificationGroupChildTransform.IDENTITY
            else ->
                NotificationGroupChildTransform(
                    scale = 1f,
                    alphaMultiplier = 0f,
                )
        }
    }

    override fun overlayClipProgress(progress: Float, expanding: Boolean): Float {
        val p = progress.coerceIn(0f, 1f)
        val split = expandAnimSpec(expanding).splitPoint
        return if (p <= split) (p / split).coerceIn(0f, 1f) else 1f
    }

    override fun overlayFadeAlpha(progress: Float, expanding: Boolean): Float {
        val p = progress.coerceIn(0f, 1f)
        val split = expandAnimSpec(expanding).splitPoint
        return if (p <= split) {
            1f
        } else {
            (1f - (p - split) / (1f - split)).coerceIn(0f, 1f)
        }
    }

    override fun expandedHeaderAlpha(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 1f else expandFraction.coerceIn(0f, 1f)

    override fun collapsedOverlayAlpha(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 0f else (1f - expandFraction.coerceIn(0f, 1f)).coerceIn(0f, 1f)

    override fun collapsedBadgeScale(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 0f else (1f - expandFraction.coerceIn(0f, 1f)).coerceIn(0f, 1f)

    override fun expandedHeaderBlurRadius(expandFraction: Float, isExpanded: Boolean): Float {
        if (isExpanded) return 0f
        val f = expandFraction.coerceIn(0f, 1f)
        if (f <= 0f || f >= 1f) return 0f
        return (1f - f) * MAX_HEADER_BLUR_RADIUS_PX
    }

    companion object {
        private const val STACK_SCALE_STEP = 0.05f
        private const val MIN_STACK_SCALE = 0.1f
        private const val MAX_HEADER_BLUR_RADIUS_PX = 30f
        private const val HEADER_COLLAPSED_OFFSET_DP = 24

        private val COLOROS_SPACING =
            NotificationGroupSpacing(
                dividerHeightDp = 8,
                childPaddingDp = 3,
                collapsedBottomPaddingDp = 10,
                collapsedTopPaddingDp = 10,
                expandHeaderPaddingTopDp = 12,
                headerTitleTextSizeDp = 20,
                collapseButtonSizeDp = 26,
                countPillHeightDp = 14,
                countPillTextSizeDp = 11,
            )

        private val COLOROS_HEADER_STYLE =
            NotificationGroupHeaderStyle(
                useCustomExpandedHeader = true,
                hideDefaultHeaderChromeWhenExpanded = true,
                useCollapsedCardOverlay = true,
                roundAllExpandedChildren = true,
                showIndependentChildCardsDuringTransition = true,
            )

        // Exact ColorOS 17 GroupExpansionAnimParams.GroupExpandParams values.
        private val EXPAND_ANIM_SPEC =
            NotificationGroupAnimSpec(
                durationMs = 800L,
                splitPoint = 0.30f,
                progressSpring = NotificationGroupSpringSpec(response = 0.50f, bounce = 0.01f),
                headerAlphaSpring = NotificationGroupSpringSpec(response = 0.30f, bounce = 0.01f),
                contentAlphaSpring = NotificationGroupSpringSpec(response = 0.30f, bounce = 0.01f),
                childScaleSpring = NotificationGroupSpringSpec(response = 0.99f, bounce = 0.20f),
                childTranslationSpring =
                    NotificationGroupSpringSpec(response = 0.40f, bounce = 0.30f),
                groupHeightSpring = NotificationGroupSpringSpec(response = 0.45f, bounce = 0.20f),
                headerCollapsedOffsetDp = HEADER_COLLAPSED_OFFSET_DP,
                maxHeaderBlurRadiusPx = MAX_HEADER_BLUR_RADIUS_PX,
            )

        // Exact ColorOS 17 GroupExpansionAnimParams.GroupCollapseParams values.
        private val COLLAPSE_ANIM_SPEC =
            NotificationGroupAnimSpec(
                durationMs = 900L,
                splitPoint = 0.40f,
                progressSpring = NotificationGroupSpringSpec(response = 0.40f, bounce = 0.01f),
                headerAlphaSpring = NotificationGroupSpringSpec(response = 0.36f, bounce = 0.01f),
                contentAlphaSpring = NotificationGroupSpringSpec(response = 0.30f, bounce = 0.01f),
                childScaleSpring = NotificationGroupSpringSpec(response = 0.99f, bounce = 0.01f),
                childTranslationSpring =
                    NotificationGroupSpringSpec(response = 0.35f, bounce = 0.01f),
                groupHeightSpring = NotificationGroupSpringSpec(response = 0.38f, bounce = 0.01f),
                headerCollapsedOffsetDp = HEADER_COLLAPSED_OFFSET_DP,
                maxHeaderBlurRadiusPx = MAX_HEADER_BLUR_RADIUS_PX,
            )
    }
}

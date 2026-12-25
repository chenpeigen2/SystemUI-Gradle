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
package org.aosp.sysui.ext.product

import org.aosp.sysui.ext.features.notification.NotificationCardStyle
import org.aosp.sysui.ext.features.notification.NotificationGroupHeaderStyle
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleEx
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleRequest
import org.aosp.sysui.ext.features.notification.OplusSpringCurve
import org.aosp.sysui.ext.features.notification.impl.OplusNotificationGroupStyleExImpl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationGroupStyleExTest {
    @Test
    fun emptyPreservesNativeAospBehavior() {
        val ex = NotificationGroupStyleEx.EMPTY
        assertNull(ex.spacing())
        assertNull(ex.expandAnimSpec(expanding = true))
        assertNull(ex.expandAnimSpec(expanding = false))
        assertEquals(NotificationGroupHeaderStyle.ORIGINAL, ex.headerStyle())
        assertEquals(NotificationCardStyle.ORIGINAL, ex.cardStyle())
        assertFalse(ex.cardStyle().enabled)
        assertFalse(ex.cardStyle().useColorOsSingleCardOverlay)
        assertFalse(ex.cardStyle().drawGlassBorder)
        assertFalse(ex.headerStyle().showIndependentChildCardsDuringTransition)
        assertEquals(0, ex.collapsedStackLayerCount())
        val t =
            ex.childTransform(
                NotificationGroupStyleRequest(
                    childIndex = 2,
                    childCount = 4,
                    isExpanded = false,
                    isExpanding = false,
                    expandFraction = 0f,
                )
            )
        assertEquals(1f, t.scale, 0.0001f)
        assertEquals(1f, t.alphaMultiplier, 0.0001f)
        assertEquals(1f, ex.overlayClipProgress(0.15f, expanding = true), 0.0001f)
        assertEquals(0f, ex.overlayFadeAlpha(0.15f, expanding = true), 0.0001f)
        assertEquals(0f, ex.expandedHeaderAlpha(0.5f, isExpanded = false), 0.0001f)
        assertEquals(0f, ex.collapsedOverlayAlpha(0f, isExpanded = false), 0.0001f)
        assertEquals(1f, ex.collapsedBadgeScale(0.5f, isExpanded = false), 0.0001f)
        assertEquals(0f, ex.expandedHeaderBlurRadius(0.5f, isExpanded = false), 0.0001f)
    }

    @Test
    fun oplusSpacingAndHeaderStyleMatchColorOsValuesWithoutStacking() {
        val impl = OplusNotificationGroupStyleExImpl()
        val spacing = impl.spacing()
        assertEquals(10, spacing.dividerHeightDp)
        assertEquals(6, spacing.childPaddingDp)
        assertEquals(14, spacing.collapsedBottomPaddingDp)
        assertEquals(14, spacing.collapsedTopPaddingDp)
        assertEquals(12, spacing.expandHeaderPaddingTopDp)
        assertEquals(20, spacing.headerTitleTextSizeDp)
        assertEquals(26, spacing.collapseButtonSizeDp)
        assertEquals(18, spacing.countPillHeightDp)
        assertEquals(11, spacing.countPillTextSizeDp)
        assertEquals(0, impl.collapsedStackLayerCount())
        assertTrue(impl.headerStyle().useCustomExpandedHeader)
        assertTrue(impl.headerStyle().hideDefaultHeaderChromeWhenExpanded)
        assertTrue(impl.headerStyle().useCollapsedCardOverlay)
        assertTrue(impl.headerStyle().roundAllExpandedChildren)
        assertTrue(impl.headerStyle().showIndependentChildCardsDuringTransition)

        val card = impl.cardStyle()
        assertTrue(card.enabled)
        assertEquals(24, card.cardCornerRadiusDp)
        assertEquals(10, card.cardGapDp)
        assertTrue(card.roundAllCards)
        assertTrue(card.useColorOsSingleCardOverlay)
        assertTrue(card.drawGlassBorder)
        assertEquals(38, card.appIconSizeDp)
        assertEquals(10, card.appIconCornerRadiusDp)
        assertEquals(18, card.countBadgeHeightDp)
        assertEquals(16, card.lineAvatarSizeDp)
        assertEquals(6, card.lineGapDp)
    }

    @Test
    fun oplusExpandAndCollapseAnimSpecsMatchColorOs17Params() {
        val impl = OplusNotificationGroupStyleExImpl()

        val expand = assertNotNull(impl.expandAnimSpec(expanding = true))
        assertEquals(800L, expand.durationMs)
        assertEquals(0.30f, expand.splitPoint, 0.0001f)
        assertEquals(0.50f, expand.progressSpring.response, 0.0001f)
        assertEquals(0.01f, expand.progressSpring.bounce, 0.0001f)
        assertEquals(0.30f, expand.headerAlphaSpring.response, 0.0001f)
        assertEquals(0.30f, expand.contentAlphaSpring.response, 0.0001f)
        assertEquals(0.99f, expand.childScaleSpring.response, 0.0001f)
        assertEquals(0.20f, expand.childScaleSpring.bounce, 0.0001f)
        assertEquals(0.40f, expand.childTranslationSpring.response, 0.0001f)
        assertEquals(0.30f, expand.childTranslationSpring.bounce, 0.0001f)
        assertEquals(24, expand.headerCollapsedOffsetDp)
        assertEquals(30f, expand.maxHeaderBlurRadiusPx, 0.0001f)

        val collapse = assertNotNull(impl.expandAnimSpec(expanding = false))
        assertEquals(900L, collapse.durationMs)
        assertEquals(0.40f, collapse.splitPoint, 0.0001f)
        assertEquals(0.40f, collapse.progressSpring.response, 0.0001f)
        assertEquals(0.36f, collapse.headerAlphaSpring.response, 0.0001f)
        assertEquals(0.30f, collapse.contentAlphaSpring.response, 0.0001f)
        assertEquals(0.99f, collapse.childScaleSpring.response, 0.0001f)
        assertEquals(0.01f, collapse.childScaleSpring.bounce, 0.0001f)
    }

    @Test
    fun oplusTwoPhaseOverlayClipAndFadeFollowSplitPoint() {
        val impl = OplusNotificationGroupStyleExImpl()

        // Expand splitPoint = 0.30
        assertEquals(0f, impl.overlayClipProgress(0f, expanding = true), 0.0001f)
        assertEquals(0.5f, impl.overlayClipProgress(0.15f, expanding = true), 0.0001f)
        assertEquals(1f, impl.overlayClipProgress(0.30f, expanding = true), 0.0001f)
        assertEquals(1f, impl.overlayClipProgress(0.80f, expanding = true), 0.0001f)

        assertEquals(1f, impl.overlayFadeAlpha(0f, expanding = true), 0.0001f)
        assertEquals(1f, impl.overlayFadeAlpha(0.30f, expanding = true), 0.0001f)
        assertEquals(0.5f, impl.overlayFadeAlpha(0.65f, expanding = true), 0.001f)
        assertEquals(0f, impl.overlayFadeAlpha(1f, expanding = true), 0.0001f)

        // Collapse splitPoint = 0.40
        assertEquals(0.5f, impl.overlayClipProgress(0.20f, expanding = false), 0.0001f)
        assertEquals(1f, impl.overlayFadeAlpha(0.40f, expanding = false), 0.0001f)
        assertEquals(0.5f, impl.overlayFadeAlpha(0.70f, expanding = false), 0.001f)
    }

    @Test
    fun oplusSpringCurveMatchesCouiSpringBoundariesAndOvershoot() {
        assertEquals(0f, OplusSpringCurve.evaluate(0.40, 0.01, 0f), 0.0001f)
        assertEquals(1f, OplusSpringCurve.evaluate(0.40, 0.01, 1f), 0.0001f)

        // Near-critically damped spring progresses smoothly without large overshoot.
        val midCrit = OplusSpringCurve.evaluate(0.40, 0.01, 0.5f)
        assertTrue(midCrit > 0.7f && midCrit <= 1.01f, "midCrit=$midCrit")

        // Bouncy expand translation spring (response=0.40, bounce=0.30) exhibits subtle overshoot.
        var maxVal = 0f
        for (i in 1..99) {
            val v = OplusSpringCurve.evaluate(0.40, 0.30, i / 100f)
            if (v > maxVal) maxVal = v
        }
        assertTrue(maxVal > 1.01f && maxVal < 1.15f, "maxVal=$maxVal")
    }

    @Test
    fun oplusCollapsedRowsDoNotStairStepAndExpandingInterpolates() {
        val impl = OplusNotificationGroupStyleExImpl()
        val collapsed = impl.childTransform(NotificationGroupStyleRequest(2, 4, false, false, 0f))
        assertEquals(1f, collapsed.scale, 0.0001f)
        assertEquals(0f, collapsed.alphaMultiplier, 0.0001f)

        val expanding = impl.childTransform(NotificationGroupStyleRequest(2, 4, false, true, 0.5f))
        assertEquals(0.95f, expanding.scale, 0.0001f)
        assertEquals(0.5f, expanding.alphaMultiplier, 0.0001f)

        val deep = impl.childTransform(NotificationGroupStyleRequest(30, 31, false, true, 0f))
        assertEquals(0.1f, deep.scale, 0.0001f)

        val expanded = impl.childTransform(NotificationGroupStyleRequest(2, 4, true, false, 1f))
        assertEquals(1f, expanded.scale, 0.0001f)
        assertEquals(1f, expanded.alphaMultiplier, 0.0001f)
    }

    @Test
    fun oplusTransitionOverlayHeaderBadgeAndBlurCrossFade() {
        val impl = OplusNotificationGroupStyleExImpl()
        assertEquals(1f, impl.collapsedOverlayAlpha(0f, isExpanded = false), 0.0001f)
        assertEquals(0.6f, impl.collapsedOverlayAlpha(0.4f, isExpanded = false), 0.0001f)
        assertEquals(0f, impl.collapsedOverlayAlpha(0f, isExpanded = true), 0.0001f)

        assertEquals(0f, impl.expandedHeaderAlpha(0f, isExpanded = false), 0.0001f)
        assertEquals(0.4f, impl.expandedHeaderAlpha(0.4f, isExpanded = false), 0.0001f)
        assertEquals(1f, impl.expandedHeaderAlpha(0.2f, isExpanded = true), 0.0001f)

        assertEquals(1f, impl.collapsedBadgeScale(0f, isExpanded = false), 0.0001f)
        assertEquals(0.6f, impl.collapsedBadgeScale(0.4f, isExpanded = false), 0.0001f)
        assertEquals(0f, impl.collapsedBadgeScale(0.2f, isExpanded = true), 0.0001f)

        assertEquals(0f, impl.expandedHeaderBlurRadius(0f, isExpanded = false), 0.0001f)
        assertEquals(15f, impl.expandedHeaderBlurRadius(0.5f, isExpanded = false), 0.0001f)
        assertEquals(0f, impl.expandedHeaderBlurRadius(1f, isExpanded = false), 0.0001f)
        assertEquals(0f, impl.expandedHeaderBlurRadius(0.5f, isExpanded = true), 0.0001f)
    }
}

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

import org.aosp.sysui.ext.features.notification.NotificationGroupHeaderStyle
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleEx
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleRequest
import org.aosp.sysui.ext.features.notification.impl.OplusNotificationGroupStyleExImpl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationGroupStyleExTest {
    @Test
    fun emptyPreservesNativeAospBehavior() {
        val ex = NotificationGroupStyleEx.EMPTY
        assertNull(ex.spacing())
        assertEquals(NotificationGroupHeaderStyle.ORIGINAL, ex.headerStyle())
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
        assertEquals(0f, ex.expandedHeaderAlpha(0.5f, isExpanded = false), 0.0001f)
        assertEquals(0f, ex.collapsedOverlayAlpha(0f, isExpanded = false), 0.0001f)
        assertEquals(1f, ex.collapsedBadgeScale(0.5f, isExpanded = false), 0.0001f)
        assertEquals(0f, ex.expandedHeaderBlurRadius(0.5f, isExpanded = false), 0.0001f)
    }

    @Test
    fun oplusSpacingAndHeaderStyleMatchColorOsValuesWithoutStacking() {
        val impl = OplusNotificationGroupStyleExImpl()
        val spacing = impl.spacing()
        assertEquals(8, spacing.dividerHeightDp)
        assertEquals(3, spacing.childPaddingDp)
        assertEquals(10, spacing.collapsedBottomPaddingDp)
        assertEquals(10, spacing.collapsedTopPaddingDp)
        assertEquals(12, spacing.expandHeaderPaddingTopDp)
        assertEquals(20, spacing.headerTitleTextSizeDp)
        assertEquals(26, spacing.collapseButtonSizeDp)
        assertEquals(14, spacing.countPillHeightDp)
        assertEquals(11, spacing.countPillTextSizeDp)
        assertEquals(0, impl.collapsedStackLayerCount())
        assertTrue(impl.headerStyle().useCustomExpandedHeader)
        assertTrue(impl.headerStyle().hideDefaultHeaderChromeWhenExpanded)
        assertTrue(impl.headerStyle().useCollapsedCardOverlay)
        assertTrue(impl.headerStyle().roundAllExpandedChildren)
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

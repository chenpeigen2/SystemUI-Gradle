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
        assertEquals(0f, ex.expandedHeaderAlpha(0.5f, isExpanded = false), 0.0001f)
        assertEquals(1f, ex.collapsedBadgeScale(0.5f, isExpanded = false), 0.0001f)
        assertEquals(0f, ex.expandedHeaderBlurRadius(0.5f, isExpanded = false), 0.0001f)
    }

    @Test
    fun oplusSpacingAndHeaderStyleMatchColorOsValues() {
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
        assertTrue(impl.headerStyle().useCustomExpandedHeader)
        assertTrue(impl.headerStyle().hideDefaultHeaderChromeWhenExpanded)
    }

    @Test
    fun oplusStackedChildScaleInterpolatesAndClamps() {
        val impl = OplusNotificationGroupStyleExImpl()
        assertEquals(
            1f,
            impl.childTransform(NotificationGroupStyleRequest(0, 3, false, false, 0f)).scale,
            0.0001f,
        )
        assertEquals(
            0.95f,
            impl.childTransform(NotificationGroupStyleRequest(1, 3, false, false, 0f)).scale,
            0.0001f,
        )
        assertEquals(
            0.90f,
            impl.childTransform(NotificationGroupStyleRequest(2, 3, false, false, 0f)).scale,
            0.0001f,
        )
        assertEquals(
            0.95f,
            impl.childTransform(NotificationGroupStyleRequest(2, 3, false, true, 0.5f)).scale,
            0.0001f,
        )
        assertEquals(
            1f,
            impl.childTransform(NotificationGroupStyleRequest(2, 3, true, false, 1f)).scale,
            0.0001f,
        )
        assertEquals(
            0.1f,
            impl.childTransform(NotificationGroupStyleRequest(30, 31, false, false, 0f)).scale,
            0.0001f,
        )
    }

    @Test
    fun oplusTransitionAlphaBadgeAndBlurBehaveSmoothly() {
        val impl = OplusNotificationGroupStyleExImpl()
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

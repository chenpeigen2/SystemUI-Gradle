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

import org.aosp.sysui.ext.features.notification.NotificationLongPressAction
import org.aosp.sysui.ext.features.notification.NotificationLongPressCheckRequest
import org.aosp.sysui.ext.features.notification.NotificationLongPressEx
import org.aosp.sysui.ext.features.notification.NotificationLongPressMenuSpec
import org.aosp.sysui.ext.features.notification.impl.OplusNotificationLongPressExImpl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationLongPressExTest {
    private fun baseRequest() =
        NotificationLongPressCheckRequest(
            isAlreadyShowing = false,
            isChildInCollapsedGroup = false,
            isExpandAnimationRunning = false,
            isExpandedMultiChildSummary = false,
            rowAlpha = 1.0f,
            isBundle = false,
            isBlockable = true,
            isCurrentlySilent = false,
        )

    @Test
    fun emptyPreservesNativeAospInlineGuts() {
        val ex = NotificationLongPressEx.EMPTY
        assertEquals(NotificationLongPressMenuSpec.ORIGINAL, ex.spec())
        assertFalse(ex.spec().enabled)
        assertFalse(ex.canShowMenu(baseRequest()))
        assertFalse(ex.shouldShowAbove(1500, 2400, isSplitShade = false))
        assertTrue(ex.buildMenuItems(baseRequest()).isEmpty())
    }

    @Test
    fun oplusGuardRulesMatchOplusNotificationPopupMenuImpl() {
        val impl = OplusNotificationLongPressExImpl()
        assertEquals(206, impl.spec().menuWidthDp)
        assertTrue(impl.canShowMenu(baseRequest()))

        assertFalse(impl.canShowMenu(baseRequest().copy(isAlreadyShowing = true)))
        assertFalse(impl.canShowMenu(baseRequest().copy(isBundle = true)))
        assertFalse(impl.canShowMenu(baseRequest().copy(isChildInCollapsedGroup = true)))
        assertFalse(impl.canShowMenu(baseRequest().copy(isExpandAnimationRunning = true)))
        assertFalse(impl.canShowMenu(baseRequest().copy(isExpandedMultiChildSummary = true)))
        assertFalse(impl.canShowMenu(baseRequest().copy(rowAlpha = 0.85f)))
    }

    @Test
    fun oplusPlacementShowsAboveWhenAnchorInBottomHalfOfScreen() {
        val impl = OplusNotificationLongPressExImpl()
        assertFalse(impl.shouldShowAbove(anchorTopPx = 400, screenHeightPx = 2400, isSplitShade = false))
        assertTrue(impl.shouldShowAbove(anchorTopPx = 1200, screenHeightPx = 2400, isSplitShade = false))
        assertTrue(impl.shouldShowAbove(anchorTopPx = 1800, screenHeightPx = 2400, isSplitShade = false))
        assertFalse(impl.shouldShowAbove(anchorTopPx = 1800, screenHeightPx = 2400, isSplitShade = true))
    }

    @Test
    fun oplusMenuItemsAdaptToSilentAndBlockableState() {
        val impl = OplusNotificationLongPressExImpl()

        val alertingItems = impl.buildMenuItems(baseRequest())
        assertEquals(
            listOf(
                NotificationLongPressAction.SILENT,
                NotificationLongPressAction.MORE_SETTINGS,
                NotificationLongPressAction.CLOSE_NOTIFICATION,
            ),
            alertingItems.map { it.action },
        )
        assertTrue(alertingItems.last().isDestructive)

        val silentItems = impl.buildMenuItems(baseRequest().copy(isCurrentlySilent = true))
        assertEquals(NotificationLongPressAction.CANCEL_SILENT, silentItems.first().action)

        val nonBlockableItems = impl.buildMenuItems(baseRequest().copy(isBlockable = false))
        assertEquals(listOf(NotificationLongPressAction.MORE_SETTINGS), nonBlockableItems.map { it.action })
    }
}

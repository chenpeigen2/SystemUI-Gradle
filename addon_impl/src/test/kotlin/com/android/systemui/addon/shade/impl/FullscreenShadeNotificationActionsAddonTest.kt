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
package com.android.systemui.addon.shade.impl

import com.android.systemui.addon.shade.ClearAllButtonPlacement
import com.android.systemui.addon.shade.ShadeLayoutMode
import com.android.systemui.addon.shade.ShadeNotificationActionsRequest
import com.android.systemui.addon.shade.ShadeNotificationActionsSpec
import kotlin.test.Test
import kotlin.test.assertEquals

class FullscreenShadeNotificationActionsAddonTest {
    private val addon = FullscreenShadeNotificationActionsAddon()

    @Test
    fun `unlocked dual portrait hides native footer and places X button bottom center`() {
        val spec =
            addon.actionsFor(
                ShadeNotificationActionsRequest(
                    mode = ShadeLayoutMode.DUAL,
                    isUnlocked = true,
                    isLandscape = false,
                )
            )

        assertEquals(
            ShadeNotificationActionsSpec(
                hideNativeFooter = true,
                showClearAllButton = true,
                clearAllPlacement = ClearAllButtonPlacement.BOTTOM_CENTER,
                showSettingsButton = true,
                clearButtonWidthDp = 88,
                clearButtonHeightDp = 44,
                clearButtonBottomMarginDp = 32,
                clearButtonEndMarginDp = 38,
            ),
            spec,
        )
    }

    @Test
    fun `unlocked dual landscape moves X button to right edge`() {
        val spec =
            addon.actionsFor(
                ShadeNotificationActionsRequest(
                    mode = ShadeLayoutMode.DUAL,
                    isUnlocked = true,
                    isLandscape = true,
                    isFullWidthMode = false,
                )
            )

        assertEquals(ClearAllButtonPlacement.END_CENTER, spec.clearAllPlacement)
        assertEquals(38, spec.clearButtonEndMarginDp)
        assertEquals(true, spec.hideNativeFooter)
        assertEquals(true, spec.showSettingsButton)
    }

    @Test
    fun `locked dual shade preserves native footer and buttons`() {
        val spec =
            addon.actionsFor(
                ShadeNotificationActionsRequest(
                    mode = ShadeLayoutMode.DUAL,
                    isUnlocked = false,
                    isLandscape = false,
                )
            )

        assertEquals(ShadeNotificationActionsSpec.DEFAULT, spec)
    }

    @Test
    fun `single and split modes preserve native footer`() {
        for (mode in listOf(ShadeLayoutMode.SINGLE, ShadeLayoutMode.SPLIT)) {
            val spec =
                addon.actionsFor(
                    ShadeNotificationActionsRequest(
                        mode = mode,
                        isUnlocked = true,
                        isLandscape = false,
                    )
                )
            assertEquals(ShadeNotificationActionsSpec.DEFAULT, spec)
        }
    }
}

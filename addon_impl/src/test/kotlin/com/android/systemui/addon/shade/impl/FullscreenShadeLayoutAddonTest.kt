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

import com.android.systemui.addon.shade.ShadeDimension.FILL_AVAILABLE
import com.android.systemui.addon.shade.ShadeDimension.ORIGINAL
import com.android.systemui.addon.shade.ShadeHorizontalPosition.CENTER_AVAILABLE
import com.android.systemui.addon.shade.ShadeLayoutAddon
import com.android.systemui.addon.shade.ShadeLayoutMode.DUAL
import com.android.systemui.addon.shade.ShadeLayoutMode.SINGLE
import com.android.systemui.addon.shade.ShadeLayoutMode.SPLIT
import com.android.systemui.addon.shade.ShadeLayoutPolicy
import com.android.systemui.addon.shade.ShadeLayoutRequest
import com.android.systemui.addon.shade.ShadeSurface.NOTIFICATIONS
import com.android.systemui.addon.shade.ShadeSurface.QUICK_SETTINGS
import kotlin.test.Test
import kotlin.test.assertEquals

class FullscreenShadeLayoutAddonTest {
    private val addon = FullscreenShadeLayoutAddon()

    @Test
    fun `narrow dual notifications fills available width and height without re-centering`() {
        assertEquals(
            ShadeLayoutPolicy(width = FILL_AVAILABLE, height = FILL_AVAILABLE),
            addon.layoutFor(
                ShadeLayoutRequest(NOTIFICATIONS, DUAL, isFullWidthMode = true),
            ),
        )
    }

    @Test
    fun `wide dual notifications centers stack while keeping full panel size`() {
        val realObject = object { val marker = "sysui-object" }
        var seenContainer: Any? = null
        val inspectingAddon = ShadeLayoutAddon { request ->
            seenContainer = request.container
            addon.layoutFor(request)
        }

        val policy =
            inspectingAddon.layoutFor(
                ShadeLayoutRequest(
                    surface = NOTIFICATIONS,
                    mode = DUAL,
                    container = realObject,
                    availableWidthPx = 2424,
                    isFullWidthMode = false,
                )
            )

        assertEquals(
            ShadeLayoutPolicy(
                width = FILL_AVAILABLE,
                height = FILL_AVAILABLE,
                horizontalPosition = CENTER_AVAILABLE,
            ),
            policy,
        )
        assertEquals(realObject, seenContainer)
    }

    @Test
    fun `dual quick settings fills available width and height`() {
        assertEquals(
            ShadeLayoutPolicy(width = FILL_AVAILABLE, height = FILL_AVAILABLE),
            addon.layoutFor(ShadeLayoutRequest(QUICK_SETTINGS, DUAL)),
        )
    }

    @Test
    fun `split notifications preserves column width and fills available height`() {
        assertEquals(
            ShadeLayoutPolicy(width = ORIGINAL, height = FILL_AVAILABLE),
            addon.layoutFor(ShadeLayoutRequest(NOTIFICATIONS, SPLIT)),
        )
    }

    @Test
    fun `split quick settings preserves column width and fills available height`() {
        assertEquals(
            ShadeLayoutPolicy(width = ORIGINAL, height = FILL_AVAILABLE),
            addon.layoutFor(ShadeLayoutRequest(QUICK_SETTINGS, SPLIT)),
        )
    }

    @Test
    fun `single notifications preserves original layout`() {
        assertEquals(
            ShadeLayoutPolicy.ORIGINAL,
            addon.layoutFor(ShadeLayoutRequest(NOTIFICATIONS, SINGLE)),
        )
    }

    @Test
    fun `single quick settings preserves original layout`() {
        assertEquals(
            ShadeLayoutPolicy.ORIGINAL,
            addon.layoutFor(ShadeLayoutRequest(QUICK_SETTINGS, SINGLE)),
        )
    }
}

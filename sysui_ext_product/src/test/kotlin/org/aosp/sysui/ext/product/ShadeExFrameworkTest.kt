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

import dagger.Binds
import dagger.Component
import dagger.Module
import org.aosp.sysui.ext.features.shade.ClearAllButtonPlacement
import org.aosp.sysui.ext.features.shade.ShadeDimension.FILL_AVAILABLE
import org.aosp.sysui.ext.features.shade.ShadeDimension.ORIGINAL
import org.aosp.sysui.ext.features.shade.ShadeHorizontalPosition.CENTER_AVAILABLE
import org.aosp.sysui.ext.features.shade.ShadeLayoutEx
import org.aosp.sysui.ext.features.shade.ShadeLayoutMode
import org.aosp.sysui.ext.features.shade.ShadeLayoutMode.DUAL
import org.aosp.sysui.ext.features.shade.ShadeLayoutMode.SINGLE
import org.aosp.sysui.ext.features.shade.ShadeLayoutMode.SPLIT
import org.aosp.sysui.ext.features.shade.ShadeLayoutPolicy
import org.aosp.sysui.ext.features.shade.ShadeLayoutRequest
import org.aosp.sysui.ext.features.shade.ShadeNotificationActionsEx
import org.aosp.sysui.ext.features.shade.ShadeNotificationActionsRequest
import org.aosp.sysui.ext.features.shade.ShadeNotificationActionsSpec
import org.aosp.sysui.ext.features.shade.ShadeSurface.NOTIFICATIONS
import org.aosp.sysui.ext.features.shade.ShadeSurface.QUICK_SETTINGS
import org.aosp.sysui.ext.features.shade.impl.ShadeLayoutExImpl
import org.aosp.sysui.ext.features.shade.impl.ShadeNotificationActionsExImpl
import javax.inject.Singleton
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@Module
abstract class TestShadeExtModule {
    @Binds
    @Singleton
    abstract fun bindShadeLayoutEx(impl: ShadeLayoutExImpl): ShadeLayoutEx

    @Binds
    @Singleton
    abstract fun bindShadeNotificationActionsEx(
        impl: ShadeNotificationActionsExImpl
    ): ShadeNotificationActionsEx
}

@Singleton
@Component(modules = [TestShadeExtModule::class])
interface TestShadeExtComponent {
    fun shadeLayoutEx(): ShadeLayoutEx
    fun shadeNotificationActionsEx(): ShadeNotificationActionsEx
}

class ShadeExFrameworkTest {
    private val layoutEx: ShadeLayoutEx = ShadeLayoutExImpl()
    private val actionsEx: ShadeNotificationActionsEx = ShadeNotificationActionsExImpl()

    @Test
    fun `empty contracts preserve native AOSP behavior`() {
        assertEquals(
            ShadeLayoutPolicy.ORIGINAL,
            ShadeLayoutEx.EMPTY.layoutFor(
                ShadeLayoutRequest(NOTIFICATIONS, DUAL, isFullWidthMode = false)
            ),
        )
        assertEquals(
            ShadeNotificationActionsSpec.DEFAULT,
            ShadeNotificationActionsEx.EMPTY.actionsFor(
                ShadeNotificationActionsRequest(
                    mode = DUAL,
                    isUnlocked = true,
                    isLandscape = false,
                )
            ),
        )
    }

    @Test
    fun `dagger binds singletons for both shade extensions`() {
        val component = DaggerTestShadeExtComponent.create()
        assertSame(component.shadeLayoutEx(), component.shadeLayoutEx())
        assertSame(
            component.shadeNotificationActionsEx(),
            component.shadeNotificationActionsEx(),
        )
    }

    @Test
    fun `narrow dual notifications fills available width and height without re-centering`() {
        assertEquals(
            ShadeLayoutPolicy(width = FILL_AVAILABLE, height = FILL_AVAILABLE),
            layoutEx.layoutFor(
                ShadeLayoutRequest(NOTIFICATIONS, DUAL, isFullWidthMode = true)
            ),
        )
    }

    @Test
    fun `wide dual notifications centers stack while keeping full panel size`() {
        assertEquals(
            ShadeLayoutPolicy(
                width = FILL_AVAILABLE,
                height = FILL_AVAILABLE,
                horizontalPosition = CENTER_AVAILABLE,
            ),
            layoutEx.layoutFor(
                ShadeLayoutRequest(
                    surface = NOTIFICATIONS,
                    mode = DUAL,
                    availableWidthPx = 2424,
                    isFullWidthMode = false,
                )
            ),
        )
    }

    @Test
    fun `dual quick settings fills available width and height`() {
        assertEquals(
            ShadeLayoutPolicy(width = FILL_AVAILABLE, height = FILL_AVAILABLE),
            layoutEx.layoutFor(ShadeLayoutRequest(QUICK_SETTINGS, DUAL)),
        )
    }

    @Test
    fun `split notifications and quick settings preserve column width and fill height`() {
        assertEquals(
            ShadeLayoutPolicy(width = ORIGINAL, height = FILL_AVAILABLE),
            layoutEx.layoutFor(ShadeLayoutRequest(NOTIFICATIONS, SPLIT)),
        )
        assertEquals(
            ShadeLayoutPolicy(width = ORIGINAL, height = FILL_AVAILABLE),
            layoutEx.layoutFor(ShadeLayoutRequest(QUICK_SETTINGS, SPLIT)),
        )
    }

    @Test
    fun `single shade preserves original layout`() {
        assertEquals(
            ShadeLayoutPolicy.ORIGINAL,
            layoutEx.layoutFor(ShadeLayoutRequest(NOTIFICATIONS, SINGLE)),
        )
        assertEquals(
            ShadeLayoutPolicy.ORIGINAL,
            layoutEx.layoutFor(ShadeLayoutRequest(QUICK_SETTINGS, SINGLE)),
        )
    }

    @Test
    fun `unlocked dual portrait hides native footer and places X button bottom center`() {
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
            actionsEx.actionsFor(
                ShadeNotificationActionsRequest(
                    mode = ShadeLayoutMode.DUAL,
                    isUnlocked = true,
                    isLandscape = false,
                )
            ),
        )
    }

    @Test
    fun `unlocked dual landscape moves X button to right edge`() {
        val spec =
            actionsEx.actionsFor(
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
    fun `locked dual and single or split modes preserve native footer`() {
        assertEquals(
            ShadeNotificationActionsSpec.DEFAULT,
            actionsEx.actionsFor(
                ShadeNotificationActionsRequest(
                    mode = DUAL,
                    isUnlocked = false,
                    isLandscape = false,
                )
            ),
        )
        for (mode in listOf(SINGLE, SPLIT)) {
            assertEquals(
                ShadeNotificationActionsSpec.DEFAULT,
                actionsEx.actionsFor(
                    ShadeNotificationActionsRequest(
                        mode = mode,
                        isUnlocked = true,
                        isLandscape = false,
                    )
                ),
            )
        }
    }

    @Test
    fun `lifecycle start and close are idempotent and safe`() {
        layoutEx.start()
        layoutEx.close()
        layoutEx.close()
        actionsEx.start()
        actionsEx.close()
        actionsEx.close()
    }
}

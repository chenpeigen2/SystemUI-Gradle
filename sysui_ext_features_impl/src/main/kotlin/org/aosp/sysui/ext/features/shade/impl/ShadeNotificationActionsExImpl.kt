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
package org.aosp.sysui.ext.features.shade.impl

import org.aosp.sysui.ext.features.shade.ClearAllButtonPlacement
import org.aosp.sysui.ext.features.shade.ShadeLayoutMode
import org.aosp.sysui.ext.features.shade.ShadeNotificationActionsEx
import org.aosp.sysui.ext.features.shade.ShadeNotificationActionsRequest
import org.aosp.sysui.ext.features.shade.ShadeNotificationActionsSpec
import org.aosp.sysui.ext.runtime.ExtLifecycleController
import javax.inject.Inject

/**
 * OPPO-inspired notification action layout for unlocked Dual Shade: replaces the native footer
 * (history / clear-all text / settings) with a single X clear-all button (bottom center in portrait,
 * right-center in landscape) and moves the settings entry to the top-right header area.
 */
class ShadeNotificationActionsExImpl @Inject constructor() : ShadeNotificationActionsEx {
    private val lifecycle = ExtLifecycleController()

    override fun start() {
        lifecycle.start()
    }

    override fun close() {
        lifecycle.close()
    }

    override fun actionsFor(
        request: ShadeNotificationActionsRequest
    ): ShadeNotificationActionsSpec {
        // Scope stays strictly unlocked Dual notification shade so lockscreen privacy hints
        // and Single/Split layouts remain untouched.
        if (request.mode != ShadeLayoutMode.DUAL || !request.isUnlocked) {
            return ShadeNotificationActionsSpec.DEFAULT
        }

        return ShadeNotificationActionsSpec(
            hideNativeFooter = true,
            showClearAllButton = true,
            clearAllPlacement =
                if (request.isLandscape) {
                    ClearAllButtonPlacement.END_CENTER
                } else {
                    ClearAllButtonPlacement.BOTTOM_CENTER
                },
            showSettingsButton = true,
            clearButtonWidthDp = 88,
            clearButtonHeightDp = 44,
            clearButtonBottomMarginDp = 32,
            clearButtonEndMarginDp = 38,
        )
    }
}

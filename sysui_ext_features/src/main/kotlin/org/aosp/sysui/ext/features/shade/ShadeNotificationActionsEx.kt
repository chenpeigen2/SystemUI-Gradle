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
package org.aosp.sysui.ext.features.shade

import org.aosp.sysui.ext.api.ExtLifecycle

/** Placement of the OPPO-style X clear-all button. */
enum class ClearAllButtonPlacement {
    /** Keep native footer buttons and do not draw the extension X button. */
    ORIGINAL,

    /** Portrait placement: bottom center above the navigation bar. */
    BOTTOM_CENTER,

    /** Landscape placement: right edge, vertically centered. */
    END_CENTER,
}

/** Notification action-bar customization policy, independent of View/Compose types. */
data class ShadeNotificationActionsSpec(
    val hideNativeFooter: Boolean = false,
    val showClearAllButton: Boolean = false,
    val clearAllPlacement: ClearAllButtonPlacement = ClearAllButtonPlacement.ORIGINAL,
    val showSettingsButton: Boolean = false,
    val clearButtonWidthDp: Int = 88,
    val clearButtonHeightDp: Int = 44,
    val clearButtonBottomMarginDp: Int = 32,
    val clearButtonEndMarginDp: Int = 38,
) {
    companion object {
        @JvmField val DEFAULT: ShadeNotificationActionsSpec = ShadeNotificationActionsSpec()
    }
}

/** Strongly-typed request passed to [ShadeNotificationActionsEx] without untyped host containers. */
data class ShadeNotificationActionsRequest(
    val mode: ShadeLayoutMode,
    val isUnlocked: Boolean,
    val isLandscape: Boolean,
    val isFullWidthMode: Boolean = true,
)

/**
 * Extension contract for notification-center clear-all and settings entry actions.
 * Default implementation preserves native AOSP footer behavior.
 */
interface ShadeNotificationActionsEx : ExtLifecycle {
    fun actionsFor(request: ShadeNotificationActionsRequest): ShadeNotificationActionsSpec =
        ShadeNotificationActionsSpec.DEFAULT

    companion object {
        @JvmField val EMPTY: ShadeNotificationActionsEx = object : ShadeNotificationActionsEx {}
    }
}

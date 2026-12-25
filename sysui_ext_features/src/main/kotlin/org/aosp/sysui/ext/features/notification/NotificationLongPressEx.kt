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
package org.aosp.sysui.ext.features.notification

import org.aosp.sysui.ext.api.ExtLifecycle

/** Operations supported by the ColorOS notification long-press floating popup menu. */
enum class NotificationLongPressAction {
    SILENT,
    CANCEL_SILENT,
    MORE_SETTINGS,
    CLOSE_NOTIFICATION,
}

/** One menu item rendered inside the ColorOS notification long-press popup menu. */
data class NotificationLongPressMenuItem(
    val action: NotificationLongPressAction,
    val labelZh: String,
    val labelEn: String,
    val isDestructive: Boolean = false,
)

/** Visual and timing specification for the ColorOS long-press popup menu. */
data class NotificationLongPressMenuSpec(
    val enabled: Boolean = false,
    val menuWidthDp: Int = 206,
    val cornerRadiusDp: Int = 20,
    val anchorGapDp: Int = 8,
    val scrimAlpha: Float = 0.36f,
    val showDurationMs: Long = 260L,
    val dismissDurationMs: Long = 180L,
) {
    companion object {
        @JvmField val ORIGINAL: NotificationLongPressMenuSpec = NotificationLongPressMenuSpec()
    }
}

/** Strongly-typed snapshot of a notification row when long-pressed. */
data class NotificationLongPressCheckRequest(
    val isAlreadyShowing: Boolean,
    val isChildInCollapsedGroup: Boolean,
    val isExpandAnimationRunning: Boolean,
    val isExpandedMultiChildSummary: Boolean,
    val rowAlpha: Float,
    val isBundle: Boolean,
    val isBlockable: Boolean,
    val isCurrentlySilent: Boolean,
)

/**
 * Extension contract for OPPO ColorOS notification long-press floating popup menu
 * (`OplusNotificationPopupMenuImpl`, `OverlayMenuAnchorHelper`, `NotificationPopupMenuOperation`).
 * Default methods preserve native AOSP inline `NotificationGuts` behavior.
 */
interface NotificationLongPressEx : ExtLifecycle {
    fun spec(): NotificationLongPressMenuSpec = NotificationLongPressMenuSpec.ORIGINAL

    fun canShowMenu(request: NotificationLongPressCheckRequest): Boolean = false

    fun shouldShowAbove(
        anchorTopPx: Int,
        screenHeightPx: Int,
        isSplitShade: Boolean,
    ): Boolean = false

    fun buildMenuItems(request: NotificationLongPressCheckRequest): List<NotificationLongPressMenuItem> =
        emptyList()

    companion object {
        @JvmField val EMPTY: NotificationLongPressEx = object : NotificationLongPressEx {}
    }
}

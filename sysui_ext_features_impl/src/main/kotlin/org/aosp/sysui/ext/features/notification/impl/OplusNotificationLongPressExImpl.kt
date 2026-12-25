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
package org.aosp.sysui.ext.features.notification.impl

import org.aosp.sysui.ext.features.notification.NotificationLongPressAction
import org.aosp.sysui.ext.features.notification.NotificationLongPressCheckRequest
import org.aosp.sysui.ext.features.notification.NotificationLongPressEx
import org.aosp.sysui.ext.features.notification.NotificationLongPressMenuItem
import org.aosp.sysui.ext.features.notification.NotificationLongPressMenuSpec
import org.aosp.sysui.ext.runtime.ExtLifecycleController
import javax.inject.Inject

/**
 * Pure-JVM OPPO ColorOS notification long-press policy extracted from `chenpeigen2/oppo`:
 * - Guard rules (`OplusNotificationPopupMenuImpl.tryShowPopupMenu`): ignore when menu is already
 *   showing, row is a hidden child of a collapsed group, row is mid-expand animation, row is an
 *   expanded multi-child group summary header, row is a bundle, or row alpha < 1.0f.
 * - Placement (`OverlayMenuAnchorHelper.showAtAbove`): in portrait/non-split shade, place above
 *   the anchor card whenever `anchorTopPx >= screenHeightPx / 2`, otherwise below.
 * - Menu actions (`NotificationPopupMenuOperation`): Silent / Cancel Silent, More Settings, and
 *   Close Notifications (destructive, hidden for non-blockable system notifications).
 */
class OplusNotificationLongPressExImpl @Inject constructor() : NotificationLongPressEx {
    private val lifecycle = ExtLifecycleController()

    override fun start() {
        lifecycle.start()
    }

    override fun close() {
        lifecycle.close()
    }

    override fun spec(): NotificationLongPressMenuSpec = COLOROS_MENU_SPEC

    override fun canShowMenu(request: NotificationLongPressCheckRequest): Boolean {
        if (!COLOROS_MENU_SPEC.enabled) return false
        if (request.isAlreadyShowing) return false
        if (request.isBundle) return false
        if (request.isChildInCollapsedGroup) return false
        if (request.isExpandAnimationRunning) return false
        if (request.isExpandedMultiChildSummary) return false
        if (request.rowAlpha < 1.0f) return false
        return true
    }

    override fun shouldShowAbove(
        anchorTopPx: Int,
        screenHeightPx: Int,
        isSplitShade: Boolean,
    ): Boolean = !isSplitShade && screenHeightPx > 0 && anchorTopPx >= screenHeightPx / 2

    override fun buildMenuItems(
        request: NotificationLongPressCheckRequest
    ): List<NotificationLongPressMenuItem> {
        val items = ArrayList<NotificationLongPressMenuItem>(3)
        if (request.isBlockable) {
            items.add(
                if (request.isCurrentlySilent) {
                    NotificationLongPressMenuItem(
                        action = NotificationLongPressAction.CANCEL_SILENT,
                        labelZh = "取消静默",
                        labelEn = "Unmute notifications",
                    )
                } else {
                    NotificationLongPressMenuItem(
                        action = NotificationLongPressAction.SILENT,
                        labelZh = "静默通知",
                        labelEn = "Silent notifications",
                    )
                }
            )
        }
        items.add(
            NotificationLongPressMenuItem(
                action = NotificationLongPressAction.MORE_SETTINGS,
                labelZh = "更多设置",
                labelEn = "More settings",
            )
        )
        if (request.isBlockable) {
            items.add(
                NotificationLongPressMenuItem(
                    action = NotificationLongPressAction.CLOSE_NOTIFICATION,
                    labelZh = "关闭通知",
                    labelEn = "Turn off notifications",
                    isDestructive = true,
                )
            )
        }
        return items
    }

    companion object {
        private val COLOROS_MENU_SPEC =
            NotificationLongPressMenuSpec(
                enabled = true,
                menuWidthDp = 206,
                cornerRadiusDp = 20,
                anchorGapDp = 8,
                scrimAlpha = 0.36f,
                showDurationMs = 260L,
                dismissDurationMs = 180L,
            )
    }
}

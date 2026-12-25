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
package org.aosp.sysui.ext.notification.group

import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.row.ExpandableView
import com.android.systemui.statusbar.notification.stack.AmbientState
import org.aosp.sysui.ext.features.notification.DynamicStackCardInput
import org.aosp.sysui.ext.features.notification.NotificationStackingEx
import org.aosp.sysui.ext.features.notification.StaticStackCardInput

/**
 * Non-mirror companion host bridging AOSP `StackScrollAlgorithm` / `NotificationShelf` to
 * [NotificationStackingEx] (OPPO ColorOS dynamic shade bottom-stacking + lockscreen static 2-card
 * peeking stack + covered mask shading + hiding the native AOSP icon shelf).
 */
class NotificationStackingHost {
    var stackingEx: NotificationStackingEx = NotificationStackingEx.EMPTY

    fun isStackingActive(hostView: ViewGroup?): Boolean {
        if (hostView == null) return false
        val screenHeightDp = hostView.resources.configuration.screenHeightDp
        return stackingEx.isEnabledForScreenHeight(screenHeightDp)
    }

    fun shouldHideNativeShelf(hostView: ViewGroup?): Boolean =
        isStackingActive(hostView) && stackingEx.spec().hideNativeShelf

    fun applyStackedLayout(
        visibleChildren: List<ExpandableView>,
        ambientState: AmbientState,
        hostView: ViewGroup?,
    ) {
        if (hostView == null) return
        val active = isStackingActive(hostView)
        if (!active) {
            clearMaskColors(visibleChildren)
            return
        }

        val res = hostView.resources
        val density = res.displayMetrics.density
        val isDark =
            (res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

        // Hide native AOSP icon shelf when ColorOS bottom card stacking is active.
        if (stackingEx.spec().hideNativeShelf) {
            ambientState.shelf?.let { shelf ->
                shelf.viewState?.let { shelfState ->
                    shelfState.hidden = true
                    shelfState.setAlpha(0f, STACK_REASON)
                }
                if (shelf.visibility != View.INVISIBLE) {
                    shelf.visibility = View.INVISIBLE
                }
            }
        }

        val rows = ArrayList<ExpandableNotificationRow>(visibleChildren.size)
        for (i in visibleChildren.indices) {
            val child = visibleChildren[i]
            if (child is ExpandableNotificationRow && !child.isPinned) {
                rows.add(child)
            }
        }
        if (rows.isEmpty()) return

        val layoutMaxHeight = ambientState.layoutMaxHeight.toFloat()
        val rawBottom = if (layoutMaxHeight > 0f) layoutMaxHeight else hostView.height.toFloat()
        if (rawBottom <= 0f) return

        val isKeyguard = ambientState.isOnKeyguard
        // Leave room above the floating Clear-All X pill in shade so peeking cards tuck behind it.
        val bottomInsetPx = (if (isKeyguard) KEYGUARD_BOTTOM_INSET_DP else SHADE_BOTTOM_INSET_DP) * density
        val bottomBorderPx = (rawBottom - bottomInsetPx).coerceAtLeast(rawBottom * 0.5f)

        if (isKeyguard && !ambientState.isExpansionChanging) {
            applyKeyguardStaticStack(rows, bottomBorderPx, density, isDark)
        } else {
            applyShadeDynamicStack(rows, bottomBorderPx, density, isKeyguard, isDark)
        }
    }

    private fun applyShadeDynamicStack(
        rows: List<ExpandableNotificationRow>,
        bottomBorderPx: Float,
        density: Float,
        isKeyguard: Boolean,
        isDark: Boolean,
    ) {
        val largeNotifPx = stackingEx.spec().largeNotificationHeightDp * density
        var prevBottomPx: Float? = null
        val lastIdx = rows.lastIndex

        for (i in rows.indices) {
            val row = rows[i]
            val state = row.viewState ?: continue
            val h = resolveStableHeight(row, state.height)
            val restartStack =
                i == lastIdx ||
                    h > largeNotifPx ||
                    (row.isSummaryWithChildren && row.isGroupExpanded)

            val output =
                stackingEx.evaluateDynamicCard(
                    DynamicStackCardInput(
                        yTranslationPx = state.yTranslation,
                        heightPx = h,
                        bottomBorderPx = bottomBorderPx,
                        prevCardBottomPx = prevBottomPx,
                        restartStack = restartStack,
                        isKeyguard = isKeyguard,
                        density = density,
                    )
                )

            state.setYTranslation(output.translationYPx, STACK_REASON)
            state.scaleX = output.scale
            state.scaleY = output.scale
            if (output.alpha < 1.0f) {
                state.setAlpha(output.alpha, STACK_REASON)
            }
            if (output.hidden) {
                state.hidden = true
            }
            // Keep upper cards cleanly in front of deeper stacked cards via descending Z offset.
            if (output.scaleFraction > 0.001f) {
                val zDrop = output.scaleFraction * STACK_Z_DROP_PX * density
                state.zTranslation = (state.zTranslation - zDrop).coerceAtLeast(0f)
            }

            val maskColor = stackingEx.evaluateMaskColor(output.stackedProgress, isDark)
            applyMaskColorToRow(row, maskColor)

            prevBottomPx = output.translationYPx + h
        }
    }

    private fun applyKeyguardStaticStack(
        rows: List<ExpandableNotificationRow>,
        bottomBorderPx: Float,
        density: Float,
        isDark: Boolean,
    ) {
        val inputs =
            rows.map { row ->
                val state = row.viewState
                StaticStackCardInput(
                    yTranslationPx = state?.yTranslation ?: row.translationY,
                    heightPx = resolveStableHeight(row, state?.height ?: 0),
                )
            }
        val outputs = stackingEx.evaluateStaticKeyguardStack(inputs, bottomBorderPx, density)
        for (i in rows.indices) {
            val row = rows[i]
            val state = row.viewState ?: continue
            val out = outputs[i]
            state.setYTranslation(out.translationYPx, STACK_REASON)
            state.scaleX = out.scale
            state.scaleY = out.scale
            state.hidden = out.hidden
            if (!out.hidden) {
                state.setAlpha(1.0f, STACK_REASON)
            }
            if (out.stackedProgress > 0.001f) {
                val zDrop = out.stackedProgress * STACK_Z_DROP_PX * density
                state.zTranslation = (state.zTranslation - zDrop).coerceAtLeast(0f)
            }
            val maskColor = stackingEx.evaluateMaskColor(out.stackedProgress, isDark)
            applyMaskColorToRow(row, maskColor)
        }
    }

    private fun resolveStableHeight(row: ExpandableNotificationRow, stateHeight: Int): Float {
        if (stateHeight > 0) return stateHeight.toFloat()
        val intrinsic = row.intrinsicHeight
        if (intrinsic > 0) return intrinsic.toFloat()
        val actual = row.actualHeight
        if (actual > 0) return actual.toFloat()
        val measured = row.measuredHeight
        if (measured > 0) return measured.toFloat()
        return row.minHeight.coerceAtLeast(1).toFloat()
    }

    private fun applyMaskColorToRow(row: ExpandableNotificationRow, maskColor: Int) {
        row.setStackedNotificationMaskColor(maskColor)
        val children = row.attachedChildren
        if (children != null && children.isNotEmpty()) {
            for (i in children.indices) {
                children[i].setStackedNotificationMaskColor(maskColor)
            }
        }
    }

    private fun clearMaskColors(visibleChildren: List<ExpandableView>) {
        for (i in visibleChildren.indices) {
            val child = visibleChildren[i]
            if (child is ExpandableNotificationRow) {
                applyMaskColorToRow(child, 0)
            }
        }
    }

    companion object {
        private const val STACK_REASON = "OplusNotificationStacking"
        private const val SHADE_BOTTOM_INSET_DP = 76f
        private const val KEYGUARD_BOTTOM_INSET_DP = 96f
        private const val STACK_Z_DROP_PX = 2.0f
    }
}

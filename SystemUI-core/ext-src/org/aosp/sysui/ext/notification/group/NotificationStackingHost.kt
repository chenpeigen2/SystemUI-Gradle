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

        // Hide native AOSP icon shelf and native FooterView when ColorOS bottom stacking +
        // floating Clear-All pill are active.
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
            for (i in visibleChildren.indices) {
                val child = visibleChildren[i]
                if (child is com.android.systemui.statusbar.notification.footer.ui.view.FooterView) {
                    child.viewState?.let { footerState ->
                        footerState.hidden = true
                        footerState.setAlpha(0f, STACK_REASON)
                    }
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

        val stackCutoff =
            if (com.android.systemui.scene.shared.flag.SceneContainerFlag.isEnabled) {
                ambientState.stackCutoff
            } else {
                0f
            }
        val layoutMaxHeight = ambientState.layoutMaxHeight.toFloat()
        val rawBottom = if (layoutMaxHeight > 0f) layoutMaxHeight else hostView.height.toFloat()
        val isKeyguard = ambientState.isOnKeyguard
        val bottomBorderPx =
            when {
                stackCutoff > 0f -> stackCutoff
                rawBottom > 0f -> {
                    val insetDp =
                        if (isKeyguard) KEYGUARD_BOTTOM_INSET_DP else LEGACY_SHADE_BOTTOM_INSET_DP
                    (rawBottom - insetDp * density).coerceAtLeast(rawBottom * 0.5f)
                }
                else -> return
            }

        if (isKeyguard && !ambientState.isExpansionChanging) {
            applyKeyguardStaticStack(rows, bottomBorderPx, density, isDark)
        } else {
            applyShadeDynamicStack(rows, bottomBorderPx, density, isKeyguard, isDark)
        }
    }

    private data class StackCardTarget(
        val row: ExpandableNotificationRow,
        val parentY: Float?,
    )

    private fun applyShadeDynamicStack(
        rows: List<ExpandableNotificationRow>,
        bottomBorderPx: Float,
        density: Float,
        isKeyguard: Boolean,
        isDark: Boolean,
    ) {
        val largeNotifPx = stackingEx.spec().largeNotificationHeightDp * density
        // Flatten expanded groups into their visible child rows (matching OPPO
        // DynamicStackAlgorithm.java:388,415) so child cards stack individually with full rounded
        // corners while the expanded group container itself stays unscaled.
        val targets = ArrayList<StackCardTarget>(rows.size * 2)
        for (i in rows.indices) {
            val row = rows[i]
            val state = row.viewState ?: continue
            state.clipBottomAmount = 0
            state.inShelf = false
            val children = row.attachedChildren
            if (row.isSummaryWithChildren && row.isGroupExpanded && !children.isNullOrEmpty()) {
                state.scaleX = 1.0f
                state.scaleY = 1.0f
                state.hidden = false
                state.setAlpha(1.0f, STACK_REASON)
                row.setStackedNotificationMaskColor(0)
                val parentY = state.yTranslation
                for (c in children.indices) {
                    val child = children[c]
                    if (child.visibility != View.GONE) {
                        targets.add(StackCardTarget(child, parentY))
                    }
                }
            } else {
                targets.add(StackCardTarget(row, parentY = null))
            }
        }

        var prevBottomPx: Float? = null
        var stackedRank = 0

        for (i in targets.indices) {
            val target = targets[i]
            val row = target.row
            val state = row.viewState ?: continue
            // Never let AOSP native shelf clipping chop stacked cards at the bottom.
            state.clipBottomAmount = 0
            state.inShelf = false
            val h = resolveStableHeight(row, state.height)
            val absY =
                if (target.parentY != null) target.parentY + state.yTranslation
                else state.yTranslation
            val restartStack = h > largeNotifPx

            val output =
                stackingEx.evaluateDynamicCard(
                    DynamicStackCardInput(
                        yTranslationPx = absY,
                        heightPx = h,
                        bottomBorderPx = bottomBorderPx,
                        prevCardBottomPx = prevBottomPx,
                        restartStack = restartStack,
                        isKeyguard = isKeyguard,
                        density = density,
                    )
                )

            val finalY =
                if (target.parentY != null) {
                    (output.translationYPx - target.parentY).coerceAtLeast(0f)
                } else {
                    output.translationYPx
                }
            state.setYTranslation(finalY, STACK_REASON)
            state.scaleX = output.scale
            state.scaleY = output.scale
            state.hidden = output.hidden
            state.setAlpha(output.alpha, STACK_REASON)

            // Keep upper cards cleanly in front of deeper stacked cards via descending negative Z.
            if (output.scaleFraction > 0.001f || output.stackedProgress > 0.001f) {
                stackedRank++
                val zDrop =
                    (output.scaleFraction * STACK_Z_DROP_PX + stackedRank * STACK_Z_STEP_PX) *
                        density
                state.zTranslation = state.zTranslation - zDrop
            }

            val maskColor = stackingEx.evaluateMaskColor(output.stackedProgress, isDark)
            if (target.parentY != null) {
                row.setStackedNotificationMaskColor(maskColor)
            } else {
                applyMaskColorToRow(row, maskColor)
            }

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
        var stackedRank = 0
        for (i in rows.indices) {
            val row = rows[i]
            val state = row.viewState ?: continue
            val out = outputs[i]
            state.clipBottomAmount = 0
            state.inShelf = false
            state.setYTranslation(out.translationYPx, STACK_REASON)
            state.scaleX = out.scale
            state.scaleY = out.scale
            state.hidden = out.hidden
            if (!out.hidden) {
                state.setAlpha(1.0f, STACK_REASON)
            }
            if (out.stackedProgress > 0.001f) {
                stackedRank++
                val zDrop =
                    (out.stackedProgress * STACK_Z_DROP_PX + stackedRank * STACK_Z_STEP_PX) * density
                state.zTranslation = state.zTranslation - zDrop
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
        private const val LEGACY_SHADE_BOTTOM_INSET_DP = 20f
        private const val KEYGUARD_BOTTOM_INSET_DP = 72f
        private const val STACK_Z_DROP_PX = 2.0f
        private const val STACK_Z_STEP_PX = 0.75f
    }
}

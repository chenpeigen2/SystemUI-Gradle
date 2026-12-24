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

import org.aosp.sysui.ext.features.notification.NotificationGroupChildTransform
import org.aosp.sysui.ext.features.notification.NotificationGroupHeaderStyle
import org.aosp.sysui.ext.features.notification.NotificationGroupSpacing
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleEx
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleRequest
import org.aosp.sysui.ext.runtime.ExtLifecycleController
import javax.inject.Inject
import kotlin.math.max

/**
 * OPPO ColorOS-inspired grouped notification styling:
 * - Clean expanded group header (`20dp` semibold title + `26dp` rounded collapse button).
 * - Compact card gap and collapsed padding (`8dp` divider, `3dp` child padding, `10dp` top/bottom).
 * - Stacked peeking card depth scaling (`scale = max(0.1f, 1.0f - index * 0.05f)`), interpolating
 *   smoothly to `1.0f` as the group expands.
 * - Cross-faded expanded header with subtle blur transition and shrinking collapsed count pill.
 *
 * Values mirror ColorOS `OplusNotificationGroupExtImpl`,
 * `OplusNotificationChildrenContainerOverlayExImpl`, and `oplus_notification_expand_group_header`.
 */
class OplusNotificationGroupStyleExImpl @Inject constructor() : NotificationGroupStyleEx {
    private val lifecycle = ExtLifecycleController()

    override fun start() {
        lifecycle.start()
    }

    override fun close() {
        lifecycle.close()
    }

    override fun spacing(): NotificationGroupSpacing = COLOROS_SPACING

    override fun headerStyle(): NotificationGroupHeaderStyle = COLOROS_HEADER_STYLE

    override fun childTransform(
        request: NotificationGroupStyleRequest
    ): NotificationGroupChildTransform {
        if (request.childIndex <= 0) {
            return NotificationGroupChildTransform.IDENTITY
        }
        val baseScale = max(MIN_STACK_SCALE, 1f - request.childIndex * STACK_SCALE_STEP)
        val scale =
            when {
                request.isExpanding -> {
                    val f = request.expandFraction.coerceIn(0f, 1f)
                    baseScale + (1f - baseScale) * f
                }
                request.isExpanded -> 1f
                else -> baseScale
            }
        return NotificationGroupChildTransform(scale = scale, alphaMultiplier = 1f)
    }

    override fun expandedHeaderAlpha(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 1f else expandFraction.coerceIn(0f, 1f)

    override fun collapsedBadgeScale(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 0f else (1f - expandFraction.coerceIn(0f, 1f)).coerceIn(0f, 1f)

    override fun expandedHeaderBlurRadius(expandFraction: Float, isExpanded: Boolean): Float {
        if (isExpanded) return 0f
        val f = expandFraction.coerceIn(0f, 1f)
        if (f <= 0f || f >= 1f) return 0f
        return (1f - f) * MAX_HEADER_BLUR_RADIUS_PX
    }

    companion object {
        private const val STACK_SCALE_STEP = 0.05f
        private const val MIN_STACK_SCALE = 0.1f
        private const val MAX_HEADER_BLUR_RADIUS_PX = 30f

        private val COLOROS_SPACING =
            NotificationGroupSpacing(
                dividerHeightDp = 8,
                childPaddingDp = 3,
                collapsedBottomPaddingDp = 10,
                collapsedTopPaddingDp = 10,
                expandHeaderPaddingTopDp = 12,
                headerTitleTextSizeDp = 20,
                collapseButtonSizeDp = 26,
                countPillHeightDp = 14,
                countPillTextSizeDp = 11,
            )

        private val COLOROS_HEADER_STYLE =
            NotificationGroupHeaderStyle(
                useCustomExpandedHeader = true,
                hideDefaultHeaderChromeWhenExpanded = true,
            )
    }
}

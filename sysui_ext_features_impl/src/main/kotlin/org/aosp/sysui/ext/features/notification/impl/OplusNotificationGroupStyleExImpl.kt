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
 * OPPO ColorOS-style grouped notification presentation WITHOUT peeking card stacking:
 * - Collapsed state: single clean flat preview card (app icon + corner count pill badge +
 *   latest title/time/message + down chevron), keeping underlying AOSP single-line rows hidden.
 * - Expanded state: clean `20dp` semibold group title + `26dp` oval collapse chevron button,
 *   full rounded corners on every child card, restored child icons, `8dp` card gap, and `1.0f` scale.
 * - Transition: cross-fade collapsed card -> expanded header (+ blur transition on API 31+),
 *   scaling children smoothly from `max(0.1f, 1.0f - index * 0.05f)` -> `1.0f`.
 *
 * Values mirror ColorOS `OplusNotificationGroupExtImpl`,
 * `oplus_notification_collapsed_group_header`, `oplus_notification_expand_group_header`,
 * and `oplus_notification_collapsed_expand_button_number`.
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

    override fun collapsedStackLayerCount(): Int = 0

    override fun childTransform(
        request: NotificationGroupStyleRequest
    ): NotificationGroupChildTransform {
        return when {
            request.isExpanding -> {
                val f = request.expandFraction.coerceIn(0f, 1f)
                val baseScale =
                    if (request.childIndex <= 0) 1f
                    else max(MIN_STACK_SCALE, 1f - request.childIndex * STACK_SCALE_STEP)
                NotificationGroupChildTransform(
                    scale = baseScale + (1f - baseScale) * f,
                    alphaMultiplier = f,
                )
            }
            request.isExpanded -> NotificationGroupChildTransform.IDENTITY
            else ->
                NotificationGroupChildTransform(
                    scale = 1f,
                    alphaMultiplier = 0f,
                )
        }
    }

    override fun expandedHeaderAlpha(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 1f else expandFraction.coerceIn(0f, 1f)

    override fun collapsedOverlayAlpha(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 0f else (1f - expandFraction.coerceIn(0f, 1f)).coerceIn(0f, 1f)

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
                useCollapsedCardOverlay = true,
                roundAllExpandedChildren = true,
            )
    }
}

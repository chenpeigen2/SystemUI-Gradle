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

/** Strongly-typed spacing and typography metrics for grouped notifications (in dp). */
data class NotificationGroupSpacing(
    val dividerHeightDp: Int,
    val childPaddingDp: Int,
    val collapsedBottomPaddingDp: Int,
    val collapsedTopPaddingDp: Int,
    val expandHeaderPaddingTopDp: Int,
    val headerTitleTextSizeDp: Int,
    val collapseButtonSizeDp: Int,
    val countPillHeightDp: Int,
    val countPillTextSizeDp: Int,
)

/** Header and card chrome policy for grouped notifications. */
data class NotificationGroupHeaderStyle(
    val useCustomExpandedHeader: Boolean = false,
    val hideDefaultHeaderChromeWhenExpanded: Boolean = false,
    val useCollapsedCardOverlay: Boolean = false,
    val roundAllExpandedChildren: Boolean = false,
) {
    companion object {
        @JvmField val ORIGINAL: NotificationGroupHeaderStyle = NotificationGroupHeaderStyle()
    }
}

/** Input describing one child row inside a notification group container. */
data class NotificationGroupStyleRequest(
    val childIndex: Int,
    val childCount: Int,
    val isExpanded: Boolean,
    val isExpanding: Boolean,
    val expandFraction: Float,
)

/** Visual transform computed for one child row inside a notification group container. */
data class NotificationGroupChildTransform(
    val scale: Float = 1f,
    val alphaMultiplier: Float = 1f,
) {
    companion object {
        @JvmField val IDENTITY: NotificationGroupChildTransform = NotificationGroupChildTransform()
    }
}

/**
 * Extension contract for grouped notification styling (expanded header, collapsed stacked card
 * overlay, icon count pill, spacing, and child card transforms).
 * Default methods preserve native AOSP behavior.
 */
interface NotificationGroupStyleEx : ExtLifecycle {
    /** Spacing metrics in dp, or null to preserve AOSP resource dimens. */
    fun spacing(): NotificationGroupSpacing? = null

    /** Header and card presentation policy for expanded/collapsed groups. */
    fun headerStyle(): NotificationGroupHeaderStyle = NotificationGroupHeaderStyle.ORIGINAL

    /** Number of peeking card layers rendered behind the collapsed top card. */
    fun collapsedStackLayerCount(): Int = 0

    /** Per-child transform for stacked card depth during expansion transitions. */
    fun childTransform(request: NotificationGroupStyleRequest): NotificationGroupChildTransform =
        NotificationGroupChildTransform.IDENTITY

    /** Alpha for the custom expanded group header (`0f` collapsed -> `1f` expanded). */
    fun expandedHeaderAlpha(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 1f else 0f

    /** Alpha for the collapsed stacked card overlay (`1f` collapsed -> `0f` expanded). */
    fun collapsedOverlayAlpha(expandFraction: Float, isExpanded: Boolean): Float = 0f

    /** Scale for the collapsed group count pill badge (`1f` collapsed -> `0f` expanded). */
    fun collapsedBadgeScale(expandFraction: Float, isExpanded: Boolean): Float =
        if (isExpanded) 0f else 1f

    /** Optional transition blur radius (in px) for the custom expanded group header. */
    fun expandedHeaderBlurRadius(expandFraction: Float, isExpanded: Boolean): Float = 0f

    companion object {
        @JvmField val EMPTY: NotificationGroupStyleEx = object : NotificationGroupStyleEx {}
    }
}

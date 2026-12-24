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

/** The independently rendered shade surface whose container size is being resolved. */
enum class ShadeSurface {
    NOTIFICATIONS,
    QUICK_SETTINGS,
}

/** Neutral mirror of SystemUI's shade modes, kept independent of SystemUI implementation types. */
enum class ShadeLayoutMode {
    SINGLE,
    DUAL,
    SPLIT,
}

/** Sizing instruction for one axis of a shade container. */
enum class ShadeDimension {
    /** Preserve the original SystemUI sizing behavior for this axis. */
    ORIGINAL,

    /** Use all space available to the container while preserving system insets. */
    FILL_AVAILABLE,
}

/** Horizontal positioning of a shade's content stack within its container. */
enum class ShadeHorizontalPosition {
    /** Preserve the original SystemUI horizontal placement. */
    ORIGINAL,

    /** Center the content stack horizontally within the available width. */
    CENTER_AVAILABLE,
}

/** Container sizing policy. Content sizes, spacing and columns are deliberately not part of it. */
data class ShadeLayoutPolicy(
    val width: ShadeDimension = ShadeDimension.ORIGINAL,
    val height: ShadeDimension = ShadeDimension.ORIGINAL,
    val horizontalPosition: ShadeHorizontalPosition = ShadeHorizontalPosition.ORIGINAL,
) {
    companion object {
        @JvmField val ORIGINAL: ShadeLayoutPolicy = ShadeLayoutPolicy()
    }
}

/** Strongly-typed input passed to [ShadeLayoutEx] without untyped host containers. */
data class ShadeLayoutRequest(
    val surface: ShadeSurface,
    val mode: ShadeLayoutMode,
    /** Current available width in pixels for this shade surface, if known. */
    val availableWidthPx: Int = 0,
    /** Whether the active shade mode is already full-width by SystemUI's own configuration. */
    val isFullWidthMode: Boolean = true,
)

/**
 * Extension contract for resolving shade container sizing without exposing Compose or View types.
 * Default implementation preserves native AOSP behavior.
 */
interface ShadeLayoutEx : ExtLifecycle {
    fun layoutFor(request: ShadeLayoutRequest): ShadeLayoutPolicy = ShadeLayoutPolicy.ORIGINAL

    companion object {
        @JvmField val EMPTY: ShadeLayoutEx = object : ShadeLayoutEx {}
    }
}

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
package com.android.systemui.addon.shade.impl

import com.android.systemui.addon.shade.ShadeDimension
import com.android.systemui.addon.shade.ShadeHorizontalPosition
import com.android.systemui.addon.shade.ShadeLayoutAddon
import com.android.systemui.addon.shade.ShadeLayoutMode
import com.android.systemui.addon.shade.ShadeLayoutPolicy
import com.android.systemui.addon.shade.ShadeLayoutRequest
import com.android.systemui.addon.shade.ShadeSurface.NOTIFICATIONS
import javax.inject.Inject

/** Full-screen container policy for Dual and Split shade, with no change to legacy Single shade. */
class FullscreenShadeLayoutAddon @Inject constructor() : ShadeLayoutAddon {
    override fun layoutFor(request: ShadeLayoutRequest): ShadeLayoutPolicy {
        // Implementations can inspect request.container (the real SystemUI object passed by the
        // caller), request.availableWidthPx and request.isFullWidthMode.
        return when (request.mode) {
            ShadeLayoutMode.DUAL ->
                ShadeLayoutPolicy(
                    width = ShadeDimension.FILL_AVAILABLE,
                    height = ShadeDimension.FILL_AVAILABLE,
                    horizontalPosition =
                        if (
                            request.surface == NOTIFICATIONS &&
                                !request.isFullWidthMode
                        ) {
                            // On wide/landscape Dual screens the panel now spans the full width,
                            // so center the notification stack instead of leaving it on one half.
                            ShadeHorizontalPosition.CENTER_AVAILABLE
                        } else {
                            ShadeHorizontalPosition.ORIGINAL
                        },
                )
            ShadeLayoutMode.SPLIT ->
                ShadeLayoutPolicy(
                    width = ShadeDimension.ORIGINAL,
                    height = ShadeDimension.FILL_AVAILABLE,
                )
            ShadeLayoutMode.SINGLE -> ShadeLayoutPolicy.ORIGINAL
        }
    }
}

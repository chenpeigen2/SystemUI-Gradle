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
package org.aosp.sysui.ext.features.shade.impl

import org.aosp.sysui.ext.features.shade.ShadeDimension
import org.aosp.sysui.ext.features.shade.ShadeHorizontalPosition
import org.aosp.sysui.ext.features.shade.ShadeLayoutEx
import org.aosp.sysui.ext.features.shade.ShadeLayoutMode
import org.aosp.sysui.ext.features.shade.ShadeLayoutPolicy
import org.aosp.sysui.ext.features.shade.ShadeLayoutRequest
import org.aosp.sysui.ext.features.shade.ShadeSurface.NOTIFICATIONS
import org.aosp.sysui.ext.runtime.ExtLifecycleController
import javax.inject.Inject

/** Full-screen container policy for Dual and Split shade, with no change to legacy Single shade. */
class ShadeLayoutExImpl @Inject constructor() : ShadeLayoutEx {
    private val lifecycle = ExtLifecycleController()

    override fun start() {
        lifecycle.start()
    }

    override fun close() {
        lifecycle.close()
    }

    override fun layoutFor(request: ShadeLayoutRequest): ShadeLayoutPolicy {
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

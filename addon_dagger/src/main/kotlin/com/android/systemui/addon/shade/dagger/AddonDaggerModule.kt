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
package com.android.systemui.addon.shade.dagger

import com.android.systemui.addon.shade.ShadeLayoutAddon
import com.android.systemui.addon.shade.ShadeNotificationActionsAddon
import com.android.systemui.addon.shade.impl.FullscreenShadeLayoutAddon
import com.android.systemui.addon.shade.impl.FullscreenShadeNotificationActionsAddon
import dagger.Binds
import dagger.Module

/** Installs the product's required shade layout addon into SystemUI's existing Dagger graph. */
@Module
abstract class AddonDaggerModule {
    @Binds abstract fun bindShadeLayoutAddon(impl: FullscreenShadeLayoutAddon): ShadeLayoutAddon

    @Binds
    abstract fun bindShadeNotificationActionsAddon(
        impl: FullscreenShadeNotificationActionsAddon
    ): ShadeNotificationActionsAddon
}

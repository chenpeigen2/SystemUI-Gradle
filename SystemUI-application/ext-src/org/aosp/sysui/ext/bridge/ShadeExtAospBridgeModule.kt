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
package org.aosp.sysui.ext.bridge

import com.android.systemui.dagger.SysUISingleton
import dagger.Binds
import dagger.Module
import org.aosp.sysui.ext.features.shade.ShadeLayoutEx
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleEx
import org.aosp.sysui.ext.features.notification.NotificationLongPressEx
import org.aosp.sysui.ext.features.notification.NotificationStackingEx
import org.aosp.sysui.ext.features.notification.impl.OplusNotificationGroupStyleExImpl
import org.aosp.sysui.ext.features.notification.impl.OplusNotificationLongPressExImpl
import org.aosp.sysui.ext.features.notification.impl.OplusNotificationStackingExImpl
import org.aosp.sysui.ext.features.shade.ShadeNotificationActionsEx
import org.aosp.sysui.ext.features.shade.impl.ShadeLayoutExImpl
import org.aosp.sysui.ext.features.shade.impl.ShadeNotificationActionsExImpl

/**
 * Single-graph AOSP Dagger bridge module installing the shade `*Ex` implementations into
 * [com.android.systemui.dagger.ReferenceSysUIComponent].
 */
@Module
abstract class ShadeExtAospBridgeModule {
    @Binds
    @SysUISingleton
    abstract fun bindShadeLayoutEx(impl: ShadeLayoutExImpl): ShadeLayoutEx

    @Binds
    @SysUISingleton
    abstract fun bindShadeNotificationActionsEx(
        impl: ShadeNotificationActionsExImpl
    ): ShadeNotificationActionsEx

    @Binds
    @SysUISingleton
    abstract fun bindNotificationGroupStyleEx(
        impl: OplusNotificationGroupStyleExImpl
    ): NotificationGroupStyleEx

    @Binds
    @SysUISingleton
    abstract fun bindNotificationStackingEx(
        impl: OplusNotificationStackingExImpl
    ): NotificationStackingEx

    @Binds
    @SysUISingleton
    abstract fun bindNotificationLongPressEx(
        impl: OplusNotificationLongPressExImpl
    ): NotificationLongPressEx
}

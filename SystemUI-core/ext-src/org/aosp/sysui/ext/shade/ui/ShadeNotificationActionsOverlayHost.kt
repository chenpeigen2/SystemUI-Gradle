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
package org.aosp.sysui.ext.shade.ui

import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.statusbar.notification.domain.interactor.ActiveNotificationsInteractor
import com.android.systemui.statusbar.notification.footer.ui.viewmodel.FooterViewModel
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout
import com.android.systemui.statusbar.notification.stack.ui.view.NotificationScrollView
import com.android.systemui.util.ui.AnimatedValue
import com.android.systemui.util.ui.value
import dagger.Lazy
import javax.inject.Inject
import org.aosp.sysui.ext.features.shade.ClearAllButtonPlacement
import org.aosp.sysui.ext.features.shade.ShadeLayoutMode
import org.aosp.sysui.ext.features.shade.ShadeNotificationActionsEx
import org.aosp.sysui.ext.features.shade.ShadeNotificationActionsRequest
import org.aosp.sysui.ext.features.shade.ShadeNotificationActionsSpec

/**
 * Non-mirror Compose host for OPPO-style Dual Shade notification actions.
 * Keeps UI, click handlers, and AOSP action dependencies out of `NotificationsShadeOverlay.kt`
 * so the AOSP mirror file stays a minimal hook.
 */
@SysUISingleton
class ShadeNotificationActionsOverlayHost
@Inject
constructor(
    private val shadeNotificationActionsEx: ShadeNotificationActionsEx,
    private val footerViewModelFactory: FooterViewModel.Factory,
    private val activityStarter: ActivityStarter,
    private val activeNotificationsInteractor: ActiveNotificationsInteractor,
    private val stackScrollView: Lazy<NotificationScrollView>,
) {
    @Composable
    fun resolveSpec(isFullWidth: Boolean): ShadeNotificationActionsSpec {
        val isLandscape =
            LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        return shadeNotificationActionsEx.actionsFor(
            ShadeNotificationActionsRequest(
                mode = ShadeLayoutMode.DUAL,
                isUnlocked = true,
                isLandscape = isLandscape,
                isFullWidthMode = isFullWidth,
            )
        )
    }

    fun extraBottomPaddingDp(spec: ShadeNotificationActionsSpec): Int {
        return if (
            spec.showClearAllButton &&
                spec.clearAllPlacement == ClearAllButtonPlacement.BOTTOM_CENTER
        ) {
            spec.clearButtonBottomMarginDp + spec.clearButtonHeightDp + 12
        } else {
            0
        }
    }

    @Composable
    fun SettingsButton(spec: ShadeNotificationActionsSpec) {
        if (!spec.showSettingsButton) return
        val footerViewModel = remember { footerViewModelFactory.create() }
        val settingsVisible =
            footerViewModel.settingsButtonVisible.collectAsState(initial = true).value
        if (!settingsVisible) return
        NotificationSettingsButton(onClick = ::openNotificationSettings)
    }

    @Composable
    fun BoxScope.ClearAllButton(spec: ShadeNotificationActionsSpec) {
        if (!spec.showClearAllButton) return
        val footerViewModel = remember { footerViewModelFactory.create() }
        val clearAllVisible =
            footerViewModel.clearAllButton.isVisible
                .collectAsState(initial = AnimatedValue.NotAnimating(false))
                .value
                .value
        if (!clearAllVisible) return
        val hasNonClearableSilent =
            activeNotificationsInteractor.hasNonClearableSilentNotifications
                .collectAsState(initial = false)
                .value
        val placementModifier =
            when (spec.clearAllPlacement) {
                ClearAllButtonPlacement.BOTTOM_CENTER ->
                    Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = spec.clearButtonBottomMarginDp.dp)
                        .navigationBarsPadding()
                ClearAllButtonPlacement.END_CENTER ->
                    Modifier.align(Alignment.CenterEnd)
                        .padding(end = spec.clearButtonEndMarginDp.dp)
                ClearAllButtonPlacement.ORIGINAL -> Modifier
            }
        Box(modifier = placementModifier) {
            ClearAllPillButton(
                widthDp = spec.clearButtonWidthDp,
                heightDp = spec.clearButtonHeightDp,
                onClick = { clearAllNotifications(hasNonClearableSilent) },
            )
        }
    }

    private fun clearAllNotifications(hasNonClearableSilent: Boolean) {
        (stackScrollView.get() as? NotificationStackScrollLayout)?.clearAllNotifications(
            !hasNonClearableSilent
        )
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_SETTINGS)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        activityStarter.startActivity(intent, /* dismissShade = */ true)
    }
}

@Composable
private fun ClearAllPillButton(
    widthDp: Int,
    heightDp: Int,
    onClick: () -> Unit,
) {
    val description = stringResource(R.string.accessibility_clear_all)
    Surface(
        modifier = Modifier.width(widthDp.dp).height(heightDp.dp),
        shape = RoundedCornerShape((heightDp / 2).dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .clickable(onClick = onClick)
                    .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_close),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun NotificationSettingsButton(onClick: () -> Unit) {
    val description = stringResource(R.string.notification_settings_button_description)
    Box(
        modifier =
            Modifier.height(24.dp)
                .padding(horizontal = 8.dp)
                .semantics { contentDescription = description }
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_qs_footer_settings),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

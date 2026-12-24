/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.notifications.ui.composable

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
// CONV_ADD BEGIN: shade-layout-addon
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
// CONV_ADD END: shade-layout-addon
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
// CONV_ADD BEGIN: shade-layout-addon
import androidx.compose.foundation.layout.navigationBarsPadding
// CONV_ADD END: shade-layout-addon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.compose.lifecycle.DisposableEffectWithLifecycle
import com.android.compose.lifecycle.LaunchedEffectWithLifecycle
import com.android.compose.modifiers.animateContentSizeNoClip
import com.android.compose.modifiers.thenIf
import com.android.compose.ui.graphics.ContainerState
import com.android.compose.ui.graphics.container
import com.android.compose.ui.graphics.drawInContainer
import com.android.internal.jank.InteractionJankMonitor
// CONV_ADD BEGIN: shade-layout-addon
import com.android.systemui.addon.shade.ClearAllButtonPlacement
import com.android.systemui.addon.shade.ShadeLayoutMode
import com.android.systemui.addon.shade.ShadeNotificationActionsAddon
import com.android.systemui.addon.shade.ShadeNotificationActionsRequest
import com.android.systemui.addon.shade.ShadeNotificationActionsSpec
// CONV_ADD END: shade-layout-addon
// CONV_ADD BEGIN: shade-layout-addon
import com.android.systemui.addon.shade.ShadeDimension
import com.android.systemui.addon.shade.ShadeLayoutAddon
import com.android.systemui.addon.shade.ShadeLayoutMode.DUAL
import com.android.systemui.addon.shade.ShadeLayoutPolicy
import com.android.systemui.addon.shade.ShadeLayoutRequest
import com.android.systemui.addon.shade.ShadeSurface.NOTIFICATIONS
// CONV_ADD END: shade-layout-addon
import com.android.systemui.Flags
import com.android.systemui.blur.ui.composable.blur
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.keyguard.ui.composable.elements.LockscreenElements
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.remedia.ui.compose.Media
import com.android.systemui.media.remedia.ui.compose.MediaPresentationStyle
import com.android.systemui.notifications.intelligence.rules.shared.NotificationRulesUi
import com.android.systemui.notifications.intelligence.rules.ui.viewmodel.NotificationRulesParentViewModel
import com.android.systemui.notifications.ui.viewmodel.NotificationsShadeOverlayActionsViewModel
// CONV_ADD BEGIN: shade-layout-addon
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.statusbar.notification.domain.interactor.ActiveNotificationsInteractor
import com.android.systemui.statusbar.notification.footer.ui.viewmodel.FooterViewModel
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout
import com.android.systemui.util.ui.AnimatedValue
import com.android.systemui.util.ui.value
// CONV_ADD END: shade-layout-addon
import com.android.systemui.notifications.ui.viewmodel.NotificationsShadeOverlayContentViewModel
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenMovableParentKeys
import com.android.systemui.res.R
import com.android.systemui.scene.session.ui.composable.SaveableSession
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.ui.composable.Overlay
import com.android.systemui.scene.ui.composable.OverlayPanel
import com.android.systemui.scene.ui.composable.ShadeDimens
import com.android.systemui.shade.shared.flag.DualShadeFlag
import com.android.systemui.shade.ui.composable.ChipHighlightModel
import com.android.systemui.shade.ui.composable.OverlayShadeHeader
import com.android.systemui.statusbar.notification.shared.EmptyShadeInCompose
import com.android.systemui.statusbar.notification.stack.ui.view.NotificationScrollView
import dagger.Lazy
// CONV_ADD BEGIN: shade-layout-addon
import java.util.Optional
// CONV_ADD END: shade-layout-addon
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

@SysUISingleton
class NotificationsShadeOverlay
@Inject
constructor(
    private val actionsViewModelFactory: NotificationsShadeOverlayActionsViewModel.Factory,
    private val contentViewModelFactory: NotificationsShadeOverlayContentViewModel.Factory,
    private val notificationRulesParentViewModelFactory: NotificationRulesParentViewModel.Factory,
    private val shadeSession: SaveableSession,
    private val stackScrollView: Lazy<NotificationScrollView>,
    private val jankMonitor: InteractionJankMonitor,
    private val lockscreenElements: LockscreenElements,
    // CONV_ADD BEGIN: shade-layout-addon
    private val shadeLayoutAddon: Optional<ShadeLayoutAddon>,
    private val shadeNotificationActionsAddon: Optional<ShadeNotificationActionsAddon>,
    private val footerViewModelFactory: FooterViewModel.Factory,
    private val activityStarter: ActivityStarter,
    private val activeNotificationsInteractor: ActiveNotificationsInteractor,
    // CONV_ADD END: shade-layout-addon
) : Overlay {
    override val key = Overlays.NotificationsShade

    private val actionsViewModel: NotificationsShadeOverlayActionsViewModel by lazy {
        actionsViewModelFactory.create()
    }

    override val userActions: Flow<Map<UserAction, UserActionResult>> = actionsViewModel.actions

    override val alwaysCompose: Boolean = DualShadeFlag.isEnabled

    override suspend fun activate(): Nothing {
        actionsViewModel.activate()
    }

    @Composable
    override fun ContentScope.Content(modifier: Modifier) {
        val isFullWidth = ShadeDimens.IsFullWidth
        val shadeDimensions =
            if (Flags.unifiedShadeDimensions()) ShadeDimens.Notifications else null
        val notificationStackPadding =
            shadeDimensions?.contentPaddingHorizontal
                ?: dimensionResource(id = R.dimen.notification_side_paddings_dual)
        // CONV_ADD BEGIN: shade-layout-addon
        val layoutPolicy =
            shadeLayoutAddon
                .map { addon ->
                    addon.layoutFor(ShadeLayoutRequest(NOTIFICATIONS, DUAL, shadeDimensions))
                }
                .orElse(ShadeLayoutPolicy.ORIGINAL)
        // CONV_ADD END: shade-layout-addon

        val viewModel =
            rememberViewModel("NotificationsShadeOverlay-viewModel") {
                contentViewModelFactory.create()
            }
        // CONV_ADD BEGIN: shade-layout-addon
        val isLandscape =
            LocalConfiguration.current.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val actionsSpec =
            shadeNotificationActionsAddon
                .map { addon ->
                    addon.actionsFor(
                        ShadeNotificationActionsRequest(
                            mode = ShadeLayoutMode.DUAL,
                            isUnlocked = true,
                            isLandscape = isLandscape,
                            isFullWidthMode = isFullWidth,
                            container = viewModel,
                        )
                    )
                }
                .orElse(ShadeNotificationActionsSpec.DEFAULT)
        val footerViewModel = remember { footerViewModelFactory.create() }
        val clearAllVisible =
            footerViewModel.clearAllButton.isVisible
                .collectAsState(initial = AnimatedValue.NotAnimating(false))
                .value
                .value
        val settingsVisible =
            footerViewModel.settingsButtonVisible.collectAsState(initial = true).value
        val hasNonClearableSilent =
            activeNotificationsInteractor.hasNonClearableSilentNotifications
                .collectAsState(initial = false)
                .value
        val hostView = LocalView.current
        val onClearAllClick: () -> Unit = {
            (stackScrollView.get() as? NotificationStackScrollLayout)?.clearAllNotifications(
                !hasNonClearableSilent
            )
        }
        val onSettingsClick: () -> Unit = {
            val intent =
                android.content.Intent(
                    android.provider.Settings.ACTION_NOTIFICATION_SETTINGS
                )
            intent.addFlags(
                android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            activityStarter.startActivity(intent, /* dismissShade = */ true)
        }
        // CONV_ADD END: shade-layout-addon
        val placeholderViewModel =
            rememberViewModel("NotificationsShadeOverlay-notifPlaceholderViewModel") {
                viewModel.notificationsPlaceholderViewModelFactory.create(key)
            }
        val notificationRulesParentViewModel =
            if (NotificationRulesUi.isEnabled) {
                rememberViewModel("NotificationsShadeOverlay-notifRulesParentViewModel") {
                    notificationRulesParentViewModelFactory.create()
                }
            } else {
                null
            }

        DisposableEffectWithLifecycle(viewModel.isDualShade) {
            // If Dual Shade got disabled while this overlay was shown, the overlay should be
            // replaced. This can happen when the device is folded.
            viewModel.replaceOverlayIfStale()

            onDispose {}
        }

        DisposableEffectWithLifecycle(Unit) {
            onDispose { viewModel.onShadeOverlayBoundsChanged(null) }
        }

        LaunchedEffectWithLifecycle(Unit) { viewModel.detectIsShadeTouchable() }

        val targetBlurRadiusPx: Float by
            remember(layoutState) {
                derivedStateOf { viewModel.calculateTargetBlurRadius(layoutState.transitionState) }
            }
        val animatedBlurRadiusPx: Float by
            animateFloatAsState(targetValue = targetBlurRadiusPx, label = "NSOverlay-blurRadius")

        val isLockscreenToNotificationShadeTransition by
            remember(layoutState) {
                derivedStateOf {
                    layoutState.isTransitioning(
                        from = LockscreenMovableParentKeys.Lockscreen,
                        to = LockscreenMovableParentKeys.NotificationsShade,
                    )
                }
            }
        val shadeContainerState = remember { ContainerState() }

        OverlayPanel(
            panelElement = NotificationsShade.Elements.Panel,
            alignmentOnWideScreens = viewModel.alignmentOnWideScreens,
            statusBarHeightPx = viewModel.statusBarHeightPx,
            dimensions = shadeDimensions,
            // CONV_ADD BEGIN: shade-layout-addon
            layoutPolicy = layoutPolicy,
            // CONV_ADD END: shade-layout-addon
            enableTransparency = viewModel.isTransparencyEnabled,
            addShadow = viewModel.addShadow,
            modifier =
                modifier
                    .blur("shade-Overlay") { animatedBlurRadiusPx }
                    .container(shadeContainerState),
            onScrimClicked = viewModel::onScrimClicked,
            onBackgroundPlaced = { bounds, _, _ -> viewModel.onShadeOverlayBoundsChanged(bounds) },
            header = {
                if (viewModel.showHeader) {
                    val headerViewModel =
                        rememberViewModel("NotificationsShadeOverlayHeader") {
                            viewModel.shadeHeaderViewModelFactory.create()
                        }
                    OverlayShadeHeader(
                        viewModel = headerViewModel,
                        notificationsHighlight = ChipHighlightModel.Strong,
                        quickSettingsHighlight = headerViewModel.inactiveChipHighlight,
                        showClock = !isFullWidth,
                        modifier = Modifier.element(NotificationsShade.Elements.StatusBar),
                        // CONV_ADD BEGIN: shade-layout-addon
                        leadingEndContent =
                            if (actionsSpec.showSettingsButton && settingsVisible) {
                                { AddonNotificationSettingsButton(onClick = onSettingsClick) }
                            } else {
                                {}
                            },
                        // CONV_ADD END: shade-layout-addon
                    )
                }
            },
        ) {
            val focusRequester = remember { FocusRequester() }

            LaunchedEffectWithLifecycle(focusRequester) {
                // Request focus on the content's column without user interaction so that the user
                // can press the tab key once to enter the notification area. Without this line, the
                // user has to tab through unrelated views of the higher view hierarchy level.
                focusRequester.requestFocus()
            }

            val accessibilityTitle = stringResource(R.string.accessibility_desc_notification_shade)

            // CONV_ADD BEGIN: shade-layout-addon
            Box(modifier = Modifier.fillMaxSize()) {
            // CONV_ADD END: shade-layout-addon
            Column(
                modifier =
                    Modifier.focusRequester(focusRequester)
                        .focusable()
                        .semantics { paneTitle = accessibilityTitle }
                        .sysuiResTag("notifications_container")
                        // CONV_ADD BEGIN: shade-layout-addon
                        .thenIf(layoutPolicy.height == ShadeDimension.FILL_AVAILABLE) {
                            Modifier.fillMaxSize()
                        }
                        // CONV_ADD END: shade-layout-addon
            ) {
                if (isFullWidth) {
                    Box(
                        Modifier.padding(
                            start = notificationStackPadding + 16.dp,
                            end = notificationStackPadding,
                            top = 4.dp,
                        )
                    ) {
                        with(lockscreenElements) {
                            LockscreenElement(
                                LockscreenElementKeys.Clock.Small,
                                Modifier.height(88.dp)
                                    .doNotClipByShadeIf(
                                        isLockscreenToNotificationShadeTransition,
                                        shadeContainerState,
                                    ),
                            )
                        }
                        // Render an empty click handler above the clock, to ensure the clock's
                        // Android view doesn't intercept clicks.
                        Spacer(
                            Modifier.matchParentSize().clickable(role = Role.Button) {
                                viewModel.onClockClicked()
                            }
                        )
                    }
                }

                val stackScrollView = stackScrollView.get()
                ScrollingNotificationPanel(
                    tag = "NotifShadeOverlay",
                    shadeSession = shadeSession,
                    stackScrollView = stackScrollView,
                    viewModel = placeholderViewModel,
                    jankMonitor = jankMonitor,
                    stackTopPadding = {
                        (shadeDimensions?.contentPaddingTop ?: notificationStackPadding).roundToPx()
                    },
                    // CONV_MOD BEGIN [addon] shade-layout-addon: reserve space for bottom X clear button
                    //                    stackBottomPadding = {
                    //                        (shadeDimensions?.contentPaddingBottom ?: notificationStackPadding)
                    //                            .roundToPx()
                    //                    },
                    stackBottomPadding = {
                        val base =
                            (shadeDimensions?.contentPaddingBottom ?: notificationStackPadding)
                                .roundToPx()
                        val extra =
                            if (
                                actionsSpec.showClearAllButton &&
                                    actionsSpec.clearAllPlacement ==
                                        ClearAllButtonPlacement.BOTTOM_CENTER
                            ) {
                                (
                                    actionsSpec.clearButtonBottomMarginDp +
                                        actionsSpec.clearButtonHeightDp + 12
                                )
                                    .dp
                                    .roundToPx()
                            } else {
                                0
                            }
                        base + extra
                    },
                    // CONV_MOD END
                    shouldDrawScrimBackground = false,
                    // CONV_MOD BEGIN [addon] shade-layout-addon: scroll viewport fills available height
                    //                    modifier = Modifier.fillMaxWidth(),
                    shouldFillMaxHeight = layoutPolicy.height == ShadeDimension.FILL_AVAILABLE,
                    modifier =
                        Modifier.fillMaxWidth()
                            .thenIf(layoutPolicy.height == ShadeDimension.FILL_AVAILABLE) {
                                Modifier.weight(1f)
                            },
                    // CONV_MOD END
                    scrollableContent = {
                        if (viewModel.showMedia) {
                            val mediaModifier =
                                Modifier.padding(bottom = notificationStackPadding)
                                    .padding(
                                        horizontal =
                                            shadeDimensions?.contentPaddingHorizontal
                                                ?: notificationStackPadding
                                    )
                                    .doNotClipByShadeIf(
                                        isLockscreenToNotificationShadeTransition,
                                        shadeContainerState,
                                    )
                            if (StatusBarHeadline.isEnabled) {
                                Media(
                                    viewModelFactory = viewModel.mediaViewModelFactory,
                                    presentationStyle = MediaPresentationStyle.Default,
                                    behavior = viewModel.mediaUiBehavior,
                                    onDismissed = viewModel::onMediaSwipeToDismiss,
                                    modifier = mediaModifier,
                                    location = Media.Location.SHADE,
                                )
                            } else {
                                Element(
                                    key = LockscreenElementKeys.MediaCarousel,
                                    modifier = mediaModifier,
                                ) {
                                    Media(
                                        viewModelFactory = viewModel.mediaViewModelFactory,
                                        presentationStyle = MediaPresentationStyle.Default,
                                        behavior = viewModel.mediaUiBehavior,
                                        onDismissed = viewModel::onMediaSwipeToDismiss,
                                        location = Media.Location.SHADE,
                                    )
                                }
                            }
                        }

                        // Empty shade is placed in scrollable content here so that the NSSL
                        // (which contains the footer) is positioned below it when empty.
                        if (EmptyShadeInCompose.isEnabled) {
                            AnimatedEmptyNotificationShade(
                                viewModel = placeholderViewModel,
                                modifier = Modifier.fillMaxWidth().animateContentSizeNoClip(),
                            )
                        }

                        StackPlaceholder(
                            tag = "NotifShadeOverlay",
                            viewModel = placeholderViewModel,
                            stackScrollView = stackScrollView,
                        )
                    },
                    fixedContent = {
                        HeadsUpPlaceholder(
                            tag = "NotifShadeOverlay",
                            stackScrollView = stackScrollView,
                            viewModel = placeholderViewModel,
                            modifier =
                                Modifier.padding(
                                    top =
                                        shadeDimensions?.contentPaddingTop
                                            ?: notificationStackPadding
                                ),
                        )

                        if (NotificationRulesUi.isEnabled) {
                            NotificationRulesEntryPoint(
                                notificationRulesParentViewModel = notificationRulesParentViewModel,
                                modifier =
                                    Modifier.fillMaxWidth().align(alignment = Alignment.BottomStart),
                            )
                        }

                    },
                )
            }
            // CONV_ADD BEGIN: shade-layout-addon
            if (actionsSpec.showClearAllButton && clearAllVisible) {
                val placementModifier =
                    when (actionsSpec.clearAllPlacement) {
                        ClearAllButtonPlacement.BOTTOM_CENTER ->
                            Modifier.align(Alignment.BottomCenter)
                                .padding(
                                    bottom = actionsSpec.clearButtonBottomMarginDp.dp
                                )
                                .navigationBarsPadding()
                        ClearAllButtonPlacement.END_CENTER ->
                            Modifier.align(Alignment.CenterEnd)
                                .padding(end = actionsSpec.clearButtonEndMarginDp.dp)
                        ClearAllButtonPlacement.ORIGINAL -> Modifier
                    }
                Box(modifier = placementModifier) {
                    AddonClearAllButton(
                        widthDp = actionsSpec.clearButtonWidthDp,
                        heightDp = actionsSpec.clearButtonHeightDp,
                        onClick = onClearAllClick,
                    )
                }
            }
            }
            // CONV_ADD END: shade-layout-addon
        }
    }

    private fun Modifier.doNotClipByShadeIf(
        condition: Boolean,
        shadeState: ContainerState,
    ): Modifier {
        return this.thenIf(condition) { Modifier.drawInContainer(shadeState) }
    }
}

// CONV_ADD BEGIN: shade-layout-addon
@Composable
private fun AddonClearAllButton(
    widthDp: Int,
    heightDp: Int,
    onClick: () -> Unit,
) {
    val description = stringResource(R.string.accessibility_clear_all)
    Surface(
        modifier =
            Modifier.width(widthDp.dp)
                .height(heightDp.dp),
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
private fun AddonNotificationSettingsButton(onClick: () -> Unit) {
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
// CONV_ADD END: shade-layout-addon

object NotificationsShade {
    object Elements {
        val Panel = ElementKey("NotificationsShadeOverlayPanel")
        val StatusBar = ElementKey("NotificationsShadeOverlayStatusBar")
    }
}

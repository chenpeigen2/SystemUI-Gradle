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
// CONV_ADD BEGIN: shade-ext
import androidx.compose.foundation.layout.fillMaxSize
// CONV_ADD END: shade-ext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.dimensionResource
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
// CONV_ADD BEGIN: shade-ext
import org.aosp.sysui.ext.features.shade.ShadeDimension
import org.aosp.sysui.ext.features.shade.ShadeLayoutEx
import org.aosp.sysui.ext.features.shade.ShadeLayoutMode.DUAL
import org.aosp.sysui.ext.features.shade.ShadeLayoutRequest
import org.aosp.sysui.ext.features.shade.ShadeSurface.NOTIFICATIONS
import org.aosp.sysui.ext.shade.ui.ShadeNotificationActionsOverlayHost
// CONV_ADD END: shade-ext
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
    // CONV_ADD BEGIN: shade-ext
    private val shadeLayoutEx: ShadeLayoutEx,
    private val shadeNotificationActionsHost: ShadeNotificationActionsOverlayHost,
    // CONV_ADD END: shade-ext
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
        // CONV_ADD BEGIN: shade-ext
        val layoutPolicy =
            shadeLayoutEx.layoutFor(ShadeLayoutRequest(NOTIFICATIONS, DUAL))
        // CONV_ADD END: shade-ext

        val viewModel =
            rememberViewModel("NotificationsShadeOverlay-viewModel") {
                contentViewModelFactory.create()
            }
        // CONV_ADD BEGIN: shade-ext
        val actionsSpec = shadeNotificationActionsHost.resolveSpec(isFullWidth = isFullWidth)
        // CONV_ADD END: shade-ext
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
                        // CONV_ADD BEGIN: shade-ext
                        leadingEndContent = { shadeNotificationActionsHost.SettingsButton(actionsSpec) },
                        // CONV_ADD END: shade-ext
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
                        (shadeDimensions?.contentPaddingBottom ?: notificationStackPadding)
                            .roundToPx() +
                            shadeNotificationActionsHost.extraBottomPaddingDp(actionsSpec)
                                .dp
                                .roundToPx()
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
                        // CONV_ADD BEGIN: shade-ext
                        val endSpacerDp =
                            shadeNotificationActionsHost.scrollableEndSpacerDp(actionsSpec)
                        if (endSpacerDp > 0) {
                            Spacer(Modifier.height(endSpacerDp.dp))
                        }
                        // CONV_ADD END: shade-ext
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
            // CONV_ADD BEGIN: shade-ext
            val isNotifShadeVisible by
                remember(layoutState) {
                    derivedStateOf {
                        layoutState.currentOverlays.contains(key) ||
                            layoutState.isTransitioning(to = key)
                    }
                }
            with(shadeNotificationActionsHost) {
                ClearAllButton(actionsSpec, isOverlayVisible = isNotifShadeVisible)
            }
            }
            // CONV_ADD END: shade-ext
        }
    }

    private fun Modifier.doNotClipByShadeIf(
        condition: Boolean,
        shadeState: ContainerState,
    ): Modifier {
        return this.thenIf(condition) { Modifier.drawInContainer(shadeState) }
    }
}


object NotificationsShade {
    object Elements {
        val Panel = ElementKey("NotificationsShadeOverlayPanel")
        val StatusBar = ElementKey("NotificationsShadeOverlayStatusBar")
    }
}

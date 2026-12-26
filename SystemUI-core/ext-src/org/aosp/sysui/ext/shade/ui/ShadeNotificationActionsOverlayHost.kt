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
        // End the notification stack viewport just below the floating X pill (~16dp above nav bar
        // padding), leaving clean breathing room above the gesture bar while cards stack behind X.
        return if (
            spec.showClearAllButton &&
                spec.clearAllPlacement == ClearAllButtonPlacement.BOTTOM_CENTER
        ) {
            16
        } else {
            0
        }
    }

    fun scrollableEndSpacerDp(spec: ShadeNotificationActionsSpec): Int {
        return if (
            spec.showClearAllButton &&
                spec.clearAllPlacement == ClearAllButtonPlacement.BOTTOM_CENTER
        ) {
            spec.clearButtonBottomMarginDp + spec.clearButtonHeightDp + 16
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
    fun BoxScope.ClearAllButton(
        spec: ShadeNotificationActionsSpec,
        isOverlayVisible: Boolean = true,
    ) {
        if (!spec.showClearAllButton) return
        val footerViewModel = remember { footerViewModelFactory.create() }
        val clearAllVisible =
            footerViewModel.clearAllButton.isVisible
                .collectAsState(initial = AnimatedValue.NotAnimating(false))
                .value
                .value
        val hasNonClearableSilent =
            activeNotificationsInteractor.hasNonClearableSilentNotifications
                .collectAsState(initial = false)
                .value
        val shouldShow = isOverlayVisible && clearAllVisible
        val latestOnClick =
            androidx.compose.runtime.rememberUpdatedState {
                clearAllNotifications(hasNonClearableSilent)
            }

        // In SceneContainer, SharedNotificationContainer (containing NSSL) is added AFTER
        // SceneContainerView, so Compose views inside NotificationsShadeOverlay draw BEHIND NSSL.
        // Mount our glassmorphic X pill directly in WindowRootView above SharedNotificationContainer
        // (matching OPPO OplusCloseAllButton) so notifications stack seamlessly behind it.
        if (spec.clearAllPlacement == ClearAllButtonPlacement.BOTTOM_CENTER) {
            val nsslView = remember { stackScrollView.get() as? android.view.View }
            val overlayPill =
                remember(nsslView, spec.clearButtonWidthDp, spec.clearButtonHeightDp) {
                    nsslView?.let { v ->
                        GlassClearAllPillView(
                            context = v.context,
                            widthDp = spec.clearButtonWidthDp,
                            heightDp = spec.clearButtonHeightDp,
                            bottomMarginDp = spec.clearButtonBottomMarginDp,
                            onClick = { latestOnClick.value.invoke() },
                        )
                    }
                }
            androidx.compose.runtime.DisposableEffect(overlayPill, nsslView) {
                val sharedContainer = nsslView?.parent as? android.view.ViewGroup
                val windowRoot = sharedContainer?.parent as? android.view.ViewGroup
                if (overlayPill != null && windowRoot != null) {
                    (overlayPill.parent as? android.view.ViewGroup)?.removeView(overlayPill)
                    windowRoot.addView(overlayPill, overlayPill.createRootLayoutParams())
                    overlayPill.bringToFront()
                }
                onDispose {
                    if (overlayPill != null) {
                        (overlayPill.parent as? android.view.ViewGroup)?.removeView(overlayPill)
                    }
                }
            }
            androidx.compose.runtime.LaunchedEffect(overlayPill, shouldShow) {
                overlayPill?.visibility =
                    if (shouldShow) android.view.View.VISIBLE else android.view.View.GONE
                if (shouldShow) {
                    overlayPill?.bringToFront()
                }
            }
            return
        }

        if (!shouldShow) return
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

private class GlassClearAllPillView(
    context: android.content.Context,
    private val widthDp: Int,
    private val heightDp: Int,
    private val bottomMarginDp: Int,
    onClick: () -> Unit,
) : android.widget.FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private val fillPaint =
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
            color = 0x8A787C86.toInt()
        }
    private val strokePaint =
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 1f * density
        }
    private val rect = android.graphics.RectF()
    private var navBarBottomPx = 0

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.accessibility_clear_all)
        elevation = 6f * density
        translationZ = 24f * density
        visibility = GONE
        outlineProvider =
            object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, view.height * 0.5f)
                }
            }
        clipToOutline = true

        val icon =
            android.widget.ImageView(context).apply {
                setImageResource(R.drawable.ic_close)
                imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            }
        val iconSize = (22f * density).toInt()
        addView(icon, LayoutParams(iconSize, iconSize, android.view.Gravity.CENTER))
        setOnClickListener { onClick() }
        setOnApplyWindowInsetsListener { v, insets ->
            val bottomInset = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            if (bottomInset != navBarBottomPx) {
                navBarBottomPx = bottomInset
                (v.layoutParams as? MarginLayoutParams)?.let { lp ->
                    lp.bottomMargin = (bottomMarginDp * density).toInt() + navBarBottomPx
                    v.layoutParams = lp
                }
            }
            insets
        }
    }

    fun createRootLayoutParams(): LayoutParams {
        val fallbackNav =
            rootWindowInsets?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom
                ?: navBarBottomPx
        navBarBottomPx = fallbackNav
        return LayoutParams(
            (widthDp * density).toInt(),
            (heightDp * density).toInt(),
            android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL,
        ).apply {
            bottomMargin = (bottomMarginDp * density).toInt() + navBarBottomPx
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        strokePaint.shader =
            android.graphics.LinearGradient(
                0f,
                0f,
                0f,
                h.toFloat(),
                intArrayOf(0x78FFFFFF, 0x28FFFFFF, 0x52FFFFFF),
                floatArrayOf(0f, 0.5f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val r = height * 0.5f
        val halfStroke = strokePaint.strokeWidth * 0.5f
        rect.set(halfStroke, halfStroke, width - halfStroke, height - halfStroke)
        canvas.drawRoundRect(rect, r, r, fillPaint)
        canvas.drawRoundRect(rect, r, r, strokePaint)
        super.onDraw(canvas)
    }
}

@Composable
private fun ClearAllPillButton(
    widthDp: Int,
    heightDp: Int,
    onClick: () -> Unit,
) {
    val description = stringResource(R.string.accessibility_clear_all)
    val shape = RoundedCornerShape((heightDp / 2).dp)
    Surface(
        modifier = Modifier.width(widthDp.dp).height(heightDp.dp),
        shape = shape,
        color = androidx.compose.ui.graphics.Color(0x8A787C86),
        border =
            androidx.compose.foundation.BorderStroke(
                width = 1.dp,
                brush =
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        colors =
                            listOf(
                                androidx.compose.ui.graphics.Color(0x78FFFFFF),
                                androidx.compose.ui.graphics.Color(0x28FFFFFF),
                                androidx.compose.ui.graphics.Color(0x52FFFFFF),
                            )
                    ),
            ),
        shadowElevation = 6.dp,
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
                modifier = Modifier.size(22.dp),
                tint = androidx.compose.ui.graphics.Color.White,
            )
        }
    }
}

@Composable
private fun NotificationSettingsButton(onClick: () -> Unit) {
    val description = stringResource(R.string.notification_settings_button_description)
    Surface(
        modifier = Modifier.size(40.dp),
        shape = androidx.compose.foundation.shape.CircleShape,
        color = androidx.compose.ui.graphics.Color(0x78787C86),
        border =
            androidx.compose.foundation.BorderStroke(
                width = 1.dp,
                brush =
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        colors =
                            listOf(
                                androidx.compose.ui.graphics.Color(0x70FFFFFF),
                                androidx.compose.ui.graphics.Color(0x24FFFFFF),
                                androidx.compose.ui.graphics.Color(0x48FFFFFF),
                            )
                    ),
            ),
        shadowElevation = 4.dp,
    ) {
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .semantics { contentDescription = description }
                    .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_qs_footer_settings),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = androidx.compose.ui.graphics.Color.White,
            )
        }
    }
}

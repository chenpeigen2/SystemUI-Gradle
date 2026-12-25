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
package org.aosp.sysui.ext.notification.longpress

import android.app.INotificationManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import org.aosp.sysui.ext.features.notification.NotificationLongPressAction
import org.aosp.sysui.ext.features.notification.NotificationLongPressCheckRequest
import org.aosp.sysui.ext.features.notification.NotificationLongPressEx
import org.aosp.sysui.ext.features.notification.NotificationLongPressMenuItem
import org.aosp.sysui.ext.features.notification.NotificationLongPressMenuSpec
import java.util.Locale
import javax.inject.Inject

/**
 * Non-mirror ColorOS floating popup menu host for notification long-press, modeled on OPPO's
 * `OplusNotificationPopupMenuImpl`, `OverlayMenuPanelView`, `OverlayMenuAnchorHelper`, and
 * `NotificationPopupMenuOperationImpl`.
 *
 * Renders a 206dp frosted-glass card with a 1dp luminous gradient rim border anchored above or
 * below the pressed notification row over a full-screen dim scrim (no extra window permissions
 * required — attaches directly to the row's window token via [PopupWindow]).
 */
@SysUISingleton
class NotificationLongPressMenuHost
@Inject
constructor(
    private val longPressEx: NotificationLongPressEx,
    private val activityStarter: ActivityStarter,
    private val notificationManager: INotificationManager,
) {
    private var activePopup: PopupWindow? = null

    fun isShowing(): Boolean = activePopup?.isShowing == true

    fun dismiss() {
        activePopup?.dismiss()
        activePopup = null
    }

    /**
     * Attempts to show the ColorOS floating long-press popup menu for [row].
     * Returns `true` if handled (suppressing AOSP inline `NotificationGuts`), or `false` to fall
     * back to native AOSP behavior.
     */
    fun tryShowPopupMenu(row: ExpandableNotificationRow, touchX: Int, touchY: Int): Boolean {
        val spec = longPressEx.spec()
        if (!spec.enabled) return false

        val adapter = row.entryAdapter
        val sbn = adapter?.sbn ?: return false
        val channel = resolveChannel(sbn)
        val isSilent =
            (channel?.importance ?: NotificationManager.IMPORTANCE_DEFAULT) <=
                NotificationManager.IMPORTANCE_LOW

        val isExpandedMultiChild =
            row.isSummaryWithChildren &&
                row.isGroupExpanded &&
                (row.attachedChildren?.size ?: 0) > 1

        val request =
            NotificationLongPressCheckRequest(
                isAlreadyShowing = isShowing(),
                isChildInCollapsedGroup = row.isChildInGroup && !row.isGroupExpanded,
                isExpandAnimationRunning = row.isExpandAnimationRunning,
                isExpandedMultiChildSummary = isExpandedMultiChild,
                rowAlpha = row.alpha,
                isBundle = row.isBundle,
                isBlockable = adapter.isBlockable,
                isCurrentlySilent = isSilent,
            )

        if (!longPressEx.canShowMenu(request)) {
            // Mirror OPPO: when ColorOS popup mode is active and a guard rejects (e.g. expanded
            // multi-child summary header or already showing), consume silently without falling
            // back to AOSP inline guts.
            return !request.isBundle
        }

        val items = longPressEx.buildMenuItems(request)
        if (items.isEmpty()) return false

        showFloatingPopup(row, sbn, channel, spec, items)
        return true
    }

    private fun showFloatingPopup(
        row: ExpandableNotificationRow,
        sbn: StatusBarNotification,
        channel: NotificationChannel?,
        spec: NotificationLongPressMenuSpec,
        items: List<NotificationLongPressMenuItem>,
    ) {
        val ctx = row.context
        val res = ctx.resources
        val dm = res.displayMetrics
        val isDark =
            (res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val isZh = Locale.getDefault().language == "zh"

        // Subtle tactile press feedback on the anchored notification card.
        row.animate()
            .scaleX(0.97f)
            .scaleY(0.97f)
            .setDuration(90L)
            .withEndAction {
                row.animate().scaleX(1f).scaleY(1f).setDuration(160L).start()
            }
            .start()

        val loc = IntArray(2)
        row.getLocationOnScreen(loc)
        val anchorLeft = loc[0]
        val anchorTop = loc[1]
        val anchorRight = anchorLeft + row.width
        val anchorBottom = anchorTop + row.actualHeight.coerceAtLeast(row.height)

        val screenWidth = dm.widthPixels
        val screenHeight = dm.heightPixels
        val showAbove =
            longPressEx.shouldShowAbove(
                anchorTopPx = anchorTop,
                screenHeightPx = screenHeight,
                isSplitShade = false,
            )

        val root =
            FrameLayout(ctx).apply {
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
            }

        val scrimView =
            View(ctx).apply {
                setBackgroundColor(Color.argb((spec.scrimAlpha * 255).toInt(), 0, 0, 0))
                alpha = 0f
                layoutParams =
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
            }
        root.addView(scrimView)

        val menuWidthPx = dpToPx(ctx, spec.menuWidthDp)
        val cornerRadiusPx = dpToPx(ctx, spec.cornerRadiusDp).toFloat()
        val gapPx = dpToPx(ctx, spec.anchorGapDp)

        val menuCard =
            GlassPopupCardView(ctx, cornerRadiusPx, isDark).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dpToPx(ctx, 6), 0, dpToPx(ctx, 6))
                elevation = dpToPx(ctx, 12).toFloat()
            }

        val appLabel = resolveAppLabel(ctx, sbn.packageName)
        val headerText =
            if (isZh) "“$appLabel”的通知" else "$appLabel notifications"
        val headerView =
            TextView(ctx).apply {
                text = headerText
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(
                    if (isDark) Color.argb(175, 235, 238, 246)
                    else Color.argb(165, 28, 30, 36)
                )
                setPaddingRelative(
                    dpToPx(ctx, 16),
                    dpToPx(ctx, 8),
                    dpToPx(ctx, 16),
                    dpToPx(ctx, 8),
                )
            }
        menuCard.addView(headerView)

        val dividerColor =
            if (isDark) Color.argb(36, 255, 255, 255) else Color.argb(24, 0, 0, 0)
        menuCard.addView(createDivider(ctx, dividerColor))

        val popup =
            PopupWindow(
                root,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                /* focusable = */ true,
            ).apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                isOutsideTouchable = true
                isClippingEnabled = false
                setOnDismissListener {
                    if (activePopup === this) {
                        activePopup = null
                    }
                }
            }

        val dismissAnimated: (() -> Unit) -> Unit = { afterDismiss ->
            scrimView.animate().alpha(0f).setDuration(spec.dismissDurationMs).start()
            menuCard
                .animate()
                .alpha(0f)
                .scaleX(0.90f)
                .scaleY(0.90f)
                .setDuration(spec.dismissDurationMs)
                .withEndAction {
                    popup.dismiss()
                    afterDismiss()
                }
                .start()
        }

        scrimView.setOnClickListener { dismissAnimated {} }

        val semibold = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        items.forEachIndexed { idx, item ->
            val itemView =
                TextView(ctx).apply {
                    text = if (isZh) item.labelZh else item.labelEn
                    typeface = semibold
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
                    gravity = Gravity.CENTER_VERTICAL
                    setTextColor(
                        when {
                            item.isDestructive -> Color.rgb(255, 92, 92)
                            isDark -> Color.WHITE
                            else -> Color.rgb(24, 26, 32)
                        }
                    )
                    setPaddingRelative(
                        dpToPx(ctx, 16),
                        dpToPx(ctx, 13),
                        dpToPx(ctx, 16),
                        dpToPx(ctx, 13),
                    )
                    isClickable = true
                    setOnClickListener {
                        dismissAnimated {
                            performAction(ctx, sbn, channel, item.action, isZh)
                        }
                    }
                }
            menuCard.addView(
                itemView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            if (idx < items.lastIndex) {
                menuCard.addView(createDivider(ctx, dividerColor))
            }
        }

        menuCard.measure(
            View.MeasureSpec.makeMeasureSpec(menuWidthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(screenHeight, View.MeasureSpec.AT_MOST),
        )
        val measuredH = menuCard.measuredHeight
        val marginEdge = dpToPx(ctx, 16)
        val targetX =
            (anchorRight - menuWidthPx).coerceIn(marginEdge, (screenWidth - menuWidthPx - marginEdge).coerceAtLeast(marginEdge))
        val targetY =
            if (showAbove) {
                (anchorTop - measuredH - gapPx).coerceAtLeast(dpToPx(ctx, 48))
            } else {
                (anchorBottom + gapPx).coerceAtMost((screenHeight - measuredH - dpToPx(ctx, 48)).coerceAtLeast(dpToPx(ctx, 48)))
            }

        val cardLp =
            FrameLayout.LayoutParams(menuWidthPx, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = targetX
                topMargin = targetY
            }
        root.addView(menuCard, cardLp)

        menuCard.pivotX = menuWidthPx.toFloat()
        menuCard.pivotY = if (showAbove) measuredH.toFloat() else 0f
        menuCard.alpha = 0f
        menuCard.scaleX = 0.86f
        menuCard.scaleY = 0.86f

        activePopup?.dismiss()
        activePopup = popup
        popup.showAtLocation(row.rootView, Gravity.NO_GRAVITY, 0, 0)

        scrimView
            .animate()
            .alpha(1f)
            .setDuration(spec.showDurationMs)
            .setInterpolator(DecelerateInterpolator())
            .start()
        menuCard
            .animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(spec.showDurationMs)
            .setInterpolator(OvershootInterpolator(0.85f))
            .start()
    }

    private fun performAction(
        ctx: Context,
        sbn: StatusBarNotification,
        channel: NotificationChannel?,
        action: NotificationLongPressAction,
        isZh: Boolean,
    ) {
        val pkg = sbn.packageName
        val uid = sbn.uid
        when (action) {
            NotificationLongPressAction.SILENT -> {
                updateChannelImportance(pkg, uid, channel, NotificationManager.IMPORTANCE_LOW)
                showToast(ctx, if (isZh) "已设为静默通知" else "Set to silent notifications")
            }
            NotificationLongPressAction.CANCEL_SILENT -> {
                updateChannelImportance(pkg, uid, channel, NotificationManager.IMPORTANCE_DEFAULT)
                showToast(ctx, if (isZh) "已取消静默" else "Unmuted notifications")
            }
            NotificationLongPressAction.MORE_SETTINGS -> {
                val intent =
                    if (channel != null) {
                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                            putExtra(Settings.EXTRA_CHANNEL_ID, channel.id)
                        }
                    } else {
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                        }
                    }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                activityStarter.startActivity(intent, /* dismissShade = */ true)
            }
            NotificationLongPressAction.CLOSE_NOTIFICATION -> {
                try {
                    if (channel != null) {
                        updateChannelImportance(pkg, uid, channel, NotificationManager.IMPORTANCE_NONE)
                    } else {
                        notificationManager.setNotificationsEnabledForPackage(pkg, uid, false)
                    }
                    showToast(ctx, if (isZh) "已关闭此类通知" else "Notifications turned off")
                } catch (_: Throwable) {
                    showToast(ctx, if (isZh) "无法关闭系统关键通知" else "Cannot turn off system notification")
                }
            }
        }
    }

    private fun updateChannelImportance(
        pkg: String,
        uid: Int,
        channel: NotificationChannel?,
        importance: Int,
    ) {
        if (channel == null) return
        try {
            channel.importance = importance
            channel.lockFields(NotificationChannel.USER_LOCKED_IMPORTANCE)
            notificationManager.updateNotificationChannelForPackage(pkg, uid, channel)
        } catch (_: Throwable) {
            // Ignore remote failures for non-modifiable system channels.
        }
    }

    private fun resolveChannel(sbn: StatusBarNotification): NotificationChannel? {
        val channelId = sbn.notification?.channelId ?: return null
        return try {
            notificationManager.getNotificationChannelForPackage(
                sbn.packageName,
                sbn.uid,
                channelId,
                /* conversationId = */ null,
                /* includeDeleted = */ false,
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveAppLabel(ctx: Context, pkg: String): String =
        try {
            val pm = ctx.packageManager
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        } catch (_: Throwable) {
            pkg
        }

    private fun showToast(ctx: Context, text: String) {
        try {
            Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
            // Ignore toast failures on headless displays.
        }
    }

    private fun createDivider(ctx: Context, color: Int): View =
        View(ctx).apply {
            setBackgroundColor(color)
            layoutParams =
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    1,
                ).apply {
                    marginStart = dpToPx(ctx, 16)
                    marginEnd = dpToPx(ctx, 16)
                }
        }

    private fun dpToPx(ctx: Context, dp: Int): Int =
        TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp.toFloat(),
                ctx.resources.displayMetrics,
            )
            .toInt()

    private class GlassPopupCardView(
        context: Context,
        private val cornerRadiusPx: Float,
        private val isDark: Boolean,
    ) : LinearLayout(context) {
        private val fillPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color =
                    if (isDark) Color.argb(232, 54, 58, 66)
                    else Color.argb(244, 248, 249, 252)
            }
        private val borderPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth =
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        1f,
                        context.resources.displayMetrics,
                    )
            }
        private val rectF = RectF()
        private val path = Path()
        private var lastHeight = -1

        init {
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {
            if (width <= 0 || height <= 0) {
                super.onDraw(canvas)
                return
            }
            val half = borderPaint.strokeWidth * 0.5f
            rectF.set(half, half, width - half, height - half)
            path.reset()
            path.addRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
            canvas.drawPath(path, fillPaint)
            if (lastHeight != height) {
                lastHeight = height
                val colors =
                    if (isDark) {
                        intArrayOf(
                            Color.argb(128, 255, 255, 255),
                            Color.argb(46, 255, 255, 255),
                            Color.argb(80, 255, 255, 255),
                        )
                    } else {
                        intArrayOf(
                            Color.argb(210, 255, 255, 255),
                            Color.argb(48, 0, 0, 0),
                        )
                    }
                borderPaint.shader =
                    LinearGradient(
                        0f,
                        rectF.top,
                        0f,
                        rectF.bottom,
                        colors,
                        null,
                        Shader.TileMode.CLAMP,
                    )
            }
            canvas.drawPath(path, borderPaint)
            super.onDraw(canvas)
        }
    }
}

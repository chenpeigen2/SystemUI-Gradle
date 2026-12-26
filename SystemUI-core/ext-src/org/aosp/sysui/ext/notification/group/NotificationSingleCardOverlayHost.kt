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
package org.aosp.sysui.ext.notification.group

import android.app.Notification
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import org.aosp.sysui.ext.features.notification.NotificationCardStyle
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleEx
import java.util.Locale

/**
 * Non-mirror companion UI host for collapsed single notifications (and collapsed child cards inside
 * expanded groups), matching OPPO ColorOS visual layout:
 * - Left: 38dp full-color rounded-square app icon (10dp corner radius), vertically centered.
 * - Middle: semibold title + right-aligned timestamp + subtle thin chevron (only if expandable,
 *   no AOSP app-name header row) above up to 2 lines of body text.
 * - Right: optional 36dp rounded largeIcon / thumbnail (e.g. weather icon or sender avatar).
 *
 * Automatically yields back to AOSP's native `NotificationContentView` when the row is expanded,
 * pinned as heads-up, showing redacted public content, or uses a custom RemoteViews / MediaStyle /
 * CallStyle / progress bar layout.
 */
class NotificationSingleCardOverlayHost(
    private val row: ExpandableNotificationRow,
) {
    var styleEx: NotificationGroupStyleEx = NotificationGroupStyleEx.EMPTY

    private var overlayRoot: LinearLayout? = null
    private var iconBg: FrameLayout? = null
    private var iconView: ImageView? = null
    private var titleView: TextView? = null
    private var timeView: TextView? = null
    private var chevronView: ImageView? = null
    private var bodyView: TextView? = null
    private var rightThumbView: ImageView? = null

    private var active: Boolean = false
    private var estimatedTwoLineBody: Boolean = false

    private var cachedPkg: String? = null
    private var cachedAppIcon: Drawable? = null
    private var cachedLargeIconKey: String? = null
    private var cachedLargeIconDrawable: Drawable? = null

    private val semiboldTypeface: Typeface by lazy {
        Typeface.create("sans-serif-semibold", Typeface.NORMAL)
    }

    fun isActive(): Boolean = active

    fun syncState() {
        val cardStyle = styleEx.cardStyle()
        val sbn = row.entryAdapter?.sbn
        val shouldShow = shouldRenderSingleCard(cardStyle, sbn)
        if (!shouldShow || sbn == null) {
            if (active) {
                active = false
                overlayRoot?.visibility = View.GONE
                restorePrivateLayoutVisibility()
            }
            if (cardStyle.enabled) {
                applyRoundedIconOutlineToPrivateLayout()
            }
            return
        }

        val root = ensureOverlay(cardStyle)
        bindContent(cardStyle, sbn)
        active = true
        if (root.visibility != View.VISIBLE) {
            root.visibility = View.VISIBLE
        }
        hidePrivateLayoutWhileActive()
        root.bringToFront()
    }

    fun resolveCollapsedHeightPx(defaultHeightPx: Int): Int {
        if (!active) return defaultHeightPx
        val heightDp =
            if (estimatedTwoLineBody) SINGLE_CARD_TALL_HEIGHT_DP else SINGLE_CARD_COMPACT_HEIGHT_DP
        return dpToPx(heightDp)
    }

    fun measureOverlay(widthMeasureSpec: Int) {
        val root = overlayRoot ?: return
        if (!active || root.visibility == View.GONE) return
        val width = View.MeasureSpec.getSize(widthMeasureSpec)
        if (width <= 0) return
        val h = resolveCollapsedHeightPx(dpToPx(SINGLE_CARD_COMPACT_HEIGHT_DP))
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
    }

    fun layoutOverlay(width: Int) {
        val root = overlayRoot ?: return
        if (!active || root.visibility == View.GONE || width <= 0) return
        val h = resolveCollapsedHeightPx(dpToPx(SINGLE_CARD_COMPACT_HEIGHT_DP))
        if (root.measuredWidth != width || root.measuredHeight != h) {
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
        }
        root.layout(0, 0, width, h)
        hidePrivateLayoutWhileActive()
    }

    private fun shouldRenderSingleCard(
        cardStyle: NotificationCardStyle,
        sbn: StatusBarNotification?,
    ): Boolean {
        if (!cardStyle.enabled || !cardStyle.useColorOsSingleCardOverlay) return false
        if (sbn == null) return false
        if (row.isSummaryWithChildren) return false
        if (row.showingLayout !== row.privateLayout) return false
        if (row.isExpanded(/* allowOnKeyguard= */ true)) return false
        if (row.isPinned || row.isHeadsUpState) return false
        if (row.isMinimized) return false

        val notif = sbn.notification ?: return false
        if (notif.contentView != null || notif.bigContentView != null) return false

        val extras = notif.extras ?: Bundle.EMPTY
        if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return false
        val template = extras.getString(Notification.EXTRA_TEMPLATE)
        if (template != null &&
            (template.contains("MediaStyle") || template.contains("CallStyle"))
        ) {
            return false
        }
        if (extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0 ||
            extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        ) {
            return false
        }

        val (title, body) = extractTitleAndBody(notif)
        return title.isNotEmpty() || body.isNotEmpty()
    }

    private fun bindContent(cardStyle: NotificationCardStyle, sbn: StatusBarNotification) {
        val notif = sbn.notification
        val isDark = isDarkTheme()
        val (title, body) = extractTitleAndBody(notif)

        titleView?.text = title.ifEmpty { body }
        val displayBody = if (title.isNotEmpty()) body else ""
        bodyView?.text = displayBody
        bodyView?.visibility = if (displayBody.isNotEmpty()) View.VISIBLE else View.GONE
        estimatedTwoLineBody = displayBody.length >= TWO_LINE_CHAR_THRESHOLD || displayBody.contains('\n')

        val timeText = formatRelativeTime(sbn.postTime, notif.`when`)
        timeView?.text = timeText
        timeView?.visibility = if (timeText.isNotEmpty()) View.VISIBLE else View.GONE

        val expandable = row.isExpandable
        chevronView?.visibility = if (expandable) View.VISIBLE else View.GONE

        val primaryColor = if (isDark) Color.WHITE else Color.rgb(24, 26, 32)
        val secondaryColor =
            if (isDark) Color.argb(222, 240, 242, 248) else Color.rgb(72, 76, 88)
        val mutedColor =
            if (isDark) Color.argb(170, 232, 234, 242) else Color.rgb(112, 116, 128)

        titleView?.setTextColor(primaryColor)
        bodyView?.setTextColor(secondaryColor)
        timeView?.setTextColor(mutedColor)
        chevronView?.imageTintList = ColorStateList.valueOf(mutedColor)

        bindAppIcon(cardStyle, sbn, isDark)
        bindRightThumbnail(sbn)
    }

    private fun bindAppIcon(
        cardStyle: NotificationCardStyle,
        sbn: StatusBarNotification,
        isDark: Boolean,
    ) {
        val iv = iconView ?: return
        val bg = iconBg ?: return
        val pkg = sbn.packageName
        var fullAppIcon: Drawable? = null
        if (!pkg.isNullOrEmpty() && pkg != "com.android.shell" && pkg != "android") {
            if (pkg != cachedPkg) {
                cachedPkg = pkg
                cachedAppIcon =
                    try {
                        row.context.packageManager.getApplicationIcon(pkg)
                    } catch (_: Throwable) {
                        null
                    }
            }
            fullAppIcon = cachedAppIcon?.constantState?.newDrawable()?.mutate() ?: cachedAppIcon
        }

        val lp = iv.layoutParams as? FrameLayout.LayoutParams
        if (fullAppIcon != null) {
            iv.setImageDrawable(fullAppIcon)
            iv.imageTintList = null
            val fullPx = dpToPx(cardStyle.appIconSizeDp)
            if (lp != null && (lp.width != fullPx || lp.height != fullPx)) {
                lp.width = fullPx
                lp.height = fullPx
                iv.layoutParams = lp
            }
            (bg.background as? GradientDrawable)?.setColor(Color.TRANSPARENT)
        } else {
            val smallDrawable =
                try {
                    sbn.notification.smallIcon?.loadDrawable(row.context)
                } catch (_: Throwable) {
                    null
                }
            iv.setImageDrawable(smallDrawable)
            iv.imageTintList = ColorStateList.valueOf(Color.WHITE)
            val innerPx = dpToPx(20)
            if (lp != null && (lp.width != innerPx || lp.height != innerPx)) {
                lp.width = innerPx
                lp.height = innerPx
                iv.layoutParams = lp
            }
            val notifColor = sbn.notification.color
            val accent =
                if (notifColor != Notification.COLOR_DEFAULT && Color.alpha(notifColor) > 0) {
                    notifColor
                } else if (isDark) {
                    Color.rgb(88, 108, 178)
                } else {
                    Color.rgb(68, 86, 148)
                }
            (bg.background as? GradientDrawable)?.setColor(accent)
        }
    }

    private fun bindRightThumbnail(sbn: StatusBarNotification) {
        val thumb = rightThumbView ?: return
        val largeIcon = sbn.notification.getLargeIcon()
        if (largeIcon == null) {
            thumb.visibility = View.GONE
            return
        }
        val cacheKey = "${sbn.key}:${sbn.postTime}:${largeIcon.hashCode()}"
        if (cacheKey != cachedLargeIconKey) {
            cachedLargeIconKey = cacheKey
            cachedLargeIconDrawable =
                try {
                    largeIcon.loadDrawable(row.context)
                } catch (_: Throwable) {
                    null
                }
        }
        val d = cachedLargeIconDrawable
        if (d != null) {
            thumb.setImageDrawable(d)
            thumb.visibility = View.VISIBLE
        } else {
            thumb.visibility = View.GONE
        }
    }

    private fun extractTitleAndBody(notif: Notification): Pair<String, String> {
        val extras = notif.extras ?: Bundle.EMPTY
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        var text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        }
        if (text.isEmpty()) {
            val messages =
                Notification.MessagingStyle.Message.getMessagesFromBundleArray(
                    extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                )
            val latest = messages.lastOrNull()
            if (latest != null) {
                val sender = latest.senderPerson?.name?.toString()?.trim().orEmpty()
                val msg = latest.text?.toString()?.trim().orEmpty()
                text = if (sender.isNotEmpty() && sender != title) "$sender: $msg" else msg
            }
        }
        return title to text
    }

    private fun formatRelativeTime(postTime: Long, whenTime: Long): String {
        val ts = if (whenTime > 0L) whenTime else postTime
        if (ts <= 0L) return ""
        val now = System.currentTimeMillis()
        val diff = now - ts
        if (diff in -60_000L..59_999L) {
            val lang = Locale.getDefault().language
            return if (lang == "zh") "刚刚" else "now"
        }
        return try {
            DateUtils.getRelativeTimeSpanString(
                    ts,
                    now,
                    DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.FORMAT_ABBREV_RELATIVE,
                )
                .toString()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun isDarkTheme(): Boolean {
        val bgColor = row.calculateBgColor()
        if (Color.alpha(bgColor) > 0) {
            val luma =
                Color.red(bgColor) * 0.299 + Color.green(bgColor) * 0.587 +
                    Color.blue(bgColor) * 0.114
            return luma < 150
        }
        val uiMode =
            row.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return uiMode == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    private fun hidePrivateLayoutWhileActive() {
        val priv = row.privateLayout ?: return
        if (priv.alpha != 0f) {
            priv.alpha = 0f
        }
        if (priv.visibility != View.INVISIBLE) {
            priv.visibility = View.INVISIBLE
        }
    }

    private fun restorePrivateLayoutVisibility() {
        val priv = row.privateLayout ?: return
        if (priv.alpha != 1f) {
            priv.alpha = 1f
        }
        if (priv.visibility != View.VISIBLE) {
            priv.visibility = View.VISIBLE
        }
    }

    private fun ensureOverlay(cardStyle: NotificationCardStyle): LinearLayout {
        overlayRoot?.let { existing ->
            if (existing.parent == row) {
                return existing
            }
            row.removeView(existing)
        }

        val ctx = row.context
        val root =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(
                    dpToPx(cardStyle.horizontalPaddingStartDp),
                    dpToPx(cardStyle.verticalPaddingDp),
                    dpToPx(cardStyle.horizontalPaddingEndDp),
                    dpToPx(cardStyle.verticalPaddingDp),
                )
                clipChildren = false
                clipToPadding = false
                background = null
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dpToPx(SINGLE_CARD_COMPACT_HEIGHT_DP),
                    )
            }

        val iconSizePx = dpToPx(cardStyle.appIconSizeDp)
        val iconCornerPx = dpToPx(cardStyle.appIconCornerRadiusDp).toFloat()
        val appIconFrame =
            FrameLayout(ctx).apply {
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = iconCornerPx
                        setColor(Color.TRANSPARENT)
                    }
                outlineProvider =
                    object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, iconCornerPx)
                        }
                    }
                clipToOutline = true
                layoutParams =
                    LinearLayout.LayoutParams(iconSizePx, iconSizePx).apply {
                        marginEnd = dpToPx(12)
                    }
            }

        val appIconImg =
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams =
                    FrameLayout.LayoutParams(iconSizePx, iconSizePx, Gravity.CENTER)
            }
        appIconFrame.addView(appIconImg)
        root.addView(appIconFrame)

        val textColumn =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

        val topRow =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
            }

        val title =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f)
                typeface = semiboldTypeface
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dpToPx(8)
                    }
            }

        val time =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
                maxLines = 1
                includeFontPadding = false
                layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
            }

        val chevron =
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(ThinDownChevronDrawable(ctx))
                setOnClickListener {
                    if (row.isExpandable) {
                        row.setUserExpanded(!row.isUserExpanded, /* allowChildExpansion= */ true)
                    }
                }
                layoutParams =
                    LinearLayout.LayoutParams(dpToPx(16), dpToPx(16)).apply {
                        marginStart = dpToPx(3)
                    }
            }

        topRow.addView(title)
        topRow.addView(time)
        topRow.addView(chevron)
        textColumn.addView(topRow)

        val body =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                setLineSpacing(dpToPx(2).toFloat(), 1f)
                layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dpToPx(4) }
            }
        textColumn.addView(body)
        root.addView(textColumn)

        val thumbSizePx = dpToPx(RIGHT_THUMB_SIZE_DP)
        val thumbCornerPx = dpToPx(8).toFloat()
        val thumb =
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider =
                    object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, thumbCornerPx)
                        }
                    }
                clipToOutline = true
                visibility = View.GONE
                layoutParams =
                    LinearLayout.LayoutParams(thumbSizePx, thumbSizePx).apply {
                        marginStart = dpToPx(10)
                    }
            }
        root.addView(thumb)

        row.addView(root)
        overlayRoot = root
        iconBg = appIconFrame
        iconView = appIconImg
        titleView = title
        timeView = time
        chevronView = chevron
        bodyView = body
        rightThumbView = thumb
        return root
    }

    private fun applyRoundedIconOutlineToPrivateLayout() {
        val layout = row.privateLayout ?: return
        applyRoundedIconOutlineRecursively(layout, dpToPx(10).toFloat())
    }

    private fun applyRoundedIconOutlineRecursively(view: View, cornerPx: Float) {
        if (view.id == com.android.internal.R.id.icon && view is ImageView) {
            view.outlineProvider =
                object : ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: Outline) {
                        outline.setRoundRect(0, 0, v.width, v.height, cornerPx)
                    }
                }
            view.clipToOutline = true
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                applyRoundedIconOutlineRecursively(view.getChildAt(i), cornerPx)
            }
        }
    }

    private fun dpToPx(dp: Int): Int =
        TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp.toFloat(),
                row.resources.displayMetrics,
            )
            .toInt()

    private class ThinDownChevronDrawable(context: Context) : Drawable() {
        private val widthPx =
            TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    10f,
                    context.resources.displayMetrics,
                )
                .toInt()
        private val heightPx =
            TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    5.5f,
                    context.resources.displayMetrics,
                )
                .toInt()
        private val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth =
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        1.4f,
                        context.resources.displayMetrics,
                    )
                color = Color.argb(170, 255, 255, 255)
            }
        private val path = Path()

        override fun draw(canvas: Canvas) {
            val b = bounds
            val ox = b.exactCenterX() - widthPx / 2f
            val oy = b.exactCenterY() - heightPx / 2f
            path.reset()
            path.moveTo(ox, oy)
            path.lineTo(ox + widthPx / 2f, oy + heightPx)
            path.lineTo(ox + widthPx, oy)
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        override fun setTintList(tint: ColorStateList?) {
            if (tint != null) {
                paint.color = tint.getColorForState(state, Color.WHITE)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getIntrinsicWidth(): Int = widthPx

        override fun getIntrinsicHeight(): Int = heightPx
    }

    companion object {
        private const val SINGLE_CARD_COMPACT_HEIGHT_DP = 76
        private const val SINGLE_CARD_TALL_HEIGHT_DP = 96
        private const val RIGHT_THUMB_SIZE_DP = 36
        private const val TWO_LINE_CHAR_THRESHOLD = 22
    }
}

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

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.NotificationHeaderView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.android.systemui.statusbar.notification.SourceType
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import org.aosp.sysui.ext.features.notification.NotificationGroupSpacing
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleEx
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleRequest

/**
 * Companion UI host living in `SystemUI-core/ext-src` (non-mirror) that renders the
 * ColorOS-style grouped & single notification presentation on top of AOSP's
 * `NotificationChildrenContainer`, with **NO** peeking stacked cards:
 *
 * - **Collapsed**: Clean single flat card preview (transparent over AOSP's native rounded surface,
 *   showing `40dp` circular app icon + corner count pill badge + latest title/time/body + chevron).
 * - **Expanded**: Clean `20dp` semibold header + `26dp` oval collapse button with exact ColorOS
 *   chevron path, full rounded corners on every child card, `8dp` gap, restored child icons,
 *   and `sans-serif-semibold` titles.
 * - **Transition**: Cross-fade collapsed card -> expanded header (+ blur on API 31+),
 *   scaling child cards smoothly toward `1.0f`.
 */
class NotificationGroupStyleOverlayHost(
    private val container: ViewGroup,
) {
    var styleEx: NotificationGroupStyleEx = NotificationGroupStyleEx.EMPTY

    private var expandedHeader: FrameLayout? = null
    private var headerTitleView: TextView? = null
    private var collapseButton: ImageView? = null

    private var collapsedOverlay: LinearLayout? = null
    private var collapsedIconBg: FrameLayout? = null
    private var collapsedIconView: ImageView? = null
    private var collapsedCountPill: FrameLayout? = null
    private var collapsedCountText: TextView? = null
    private var collapsedTitleView: TextView? = null
    private var collapsedTimeView: TextView? = null
    private var collapsedTextView: TextView? = null
    private var collapsedExpandButton: ImageView? = null

    private var lastChildCount: Int = 0
    private val semiboldTypeface: Typeface by lazy {
        Typeface.create("sans-serif-semibold", Typeface.NORMAL)
    }

    fun resolveDividerHeightPx(defaultPx: Int): Int =
        styleEx.spacing()?.dividerHeightDp?.let { dpToPx(it) } ?: defaultPx

    fun resolveChildPaddingPx(defaultPx: Int): Int =
        styleEx.spacing()?.childPaddingDp?.let { dpToPx(it) } ?: defaultPx

    fun resolveCollapsedBottomPaddingPx(defaultPx: Float): Float =
        styleEx.spacing()?.collapsedBottomPaddingDp?.let { dpToPx(it).toFloat() } ?: defaultPx

    fun resolveCollapsedHeightPx(defaultPx: Int, isExpanded: Boolean, childCount: Int): Int =
        if (!isExpanded && childCount > 1 && styleEx.headerStyle().useCollapsedCardOverlay) {
            dpToPx(76)
        } else {
            defaultPx
        }

    fun onGroupHeaderSet(
        groupHeader: NotificationHeaderView?,
        onClickListener: View.OnClickListener?,
        isExpanded: Boolean,
    ) {
        val headerStyle = styleEx.headerStyle()
        val spacing = styleEx.spacing()
        if (spacing == null || groupHeader == null) {
            removeExpandedHeader()
            removeCollapsedOverlay()
            return
        }

        if (headerStyle.useCustomExpandedHeader) {
            val header = ensureExpandedHeader(spacing)
            headerTitleView?.text = extractGroupTitle(groupHeader)
            collapseButton?.contentDescription = groupHeader.expandButton?.contentDescription
            applyExpandedHeaderColors(groupHeader)
            collapseButton?.setOnClickListener(onClickListener)
            header.setOnClickListener(onClickListener)
            header.bringToFront()
        } else {
            removeExpandedHeader()
        }

        if (headerStyle.useCollapsedCardOverlay) {
            val overlay = ensureCollapsedOverlay(spacing)
            overlay.setOnClickListener(onClickListener)
            overlay.bringToFront()
        } else {
            removeCollapsedOverlay()
        }

        updatePresentations(
            groupHeader = groupHeader,
            children = emptyList(),
            expandFraction = if (isExpanded) 1f else 0f,
            isExpanded = isExpanded,
            isExpanding = false,
        )
    }

    fun measureExpandedHeader(widthMeasureSpec: Int, headerHeight: Int) {
        expandedHeader?.let { header ->
            val heightSpec =
                View.MeasureSpec.makeMeasureSpec(headerHeight, View.MeasureSpec.EXACTLY)
            header.measure(widthMeasureSpec, heightSpec)
        }
        collapsedOverlay?.let { overlay ->
            val width = View.MeasureSpec.getSize(widthMeasureSpec)
            val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
            val hSpec =
                View.MeasureSpec.makeMeasureSpec(
                    container.measuredHeight.coerceAtLeast(dpToPx(80)),
                    View.MeasureSpec.AT_MOST,
                )
            overlay.measure(wSpec, hSpec)
        }
    }

    fun layoutExpandedHeader(headerHeight: Int) {
        expandedHeader?.let { header ->
            header.layout(0, 0, header.measuredWidth, headerHeight)
        }
        layoutCollapsedOverlay()
    }

    private fun layoutCollapsedOverlay() {
        val overlay = collapsedOverlay ?: return
        val w = container.width
        if (w <= 0) return
        val targetH = overlay.measuredHeight.coerceAtLeast(dpToPx(76)).coerceAtMost(container.height.coerceAtLeast(dpToPx(76)))
        overlay.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(targetH, View.MeasureSpec.EXACTLY),
        )
        overlay.layout(0, 0, w, targetH)
    }

    fun applyState(
        children: List<ExpandableNotificationRow>,
        groupHeader: NotificationHeaderView?,
        untruncatedChildCount: Int,
        isExpanded: Boolean,
        isExpanding: Boolean,
        expandFraction: Float,
    ) {
        val count = children.size
        lastChildCount = if (untruncatedChildCount > 0) untruncatedChildCount else count
        val useOverlay = styleEx.headerStyle().useCollapsedCardOverlay && count > 1
        val roundChildren = styleEx.headerStyle().roundAllExpandedChildren

        for (i in 0 until count) {
            val child = children[i]
            val transform =
                styleEx.childTransform(
                    NotificationGroupStyleRequest(
                        childIndex = i,
                        childCount = count,
                        isExpanded = isExpanded,
                        isExpanding = isExpanding,
                        expandFraction = expandFraction,
                    )
                )
            if (transform.scale != 1f || child.scaleX != 1f || child.scaleY != 1f) {
                child.pivotX = child.width * 0.5f
                child.pivotY = 0f
                child.scaleX = transform.scale
                child.scaleY = transform.scale
            }

            if (useOverlay && !isExpanded && !isExpanding) {
                child.alpha = 0f
            } else if (isExpanding) {
                child.alpha = (child.alpha * transform.alphaMultiplier).coerceIn(0f, 1f)
            } else if (isExpanded && child.alpha == 0f) {
                child.alpha = 1f
            }

            if (roundChildren) {
                if (isExpanded || isExpanding) {
                    child.requestTopRoundness(1f, GROUP_STYLE_ROUNDNESS)
                    child.requestBottomRoundness(1f, GROUP_STYLE_ROUNDNESS)
                } else {
                    child.requestTopRoundness(0f, GROUP_STYLE_ROUNDNESS)
                    child.requestBottomRoundness(0f, GROUP_STYLE_ROUNDNESS)
                }
            }

            if (isExpanded) {
                styleExpandedChildRow(child, groupHeader)
            }
        }

        updatePresentations(
            groupHeader = groupHeader,
            children = children,
            expandFraction = expandFraction,
            isExpanded = isExpanded,
            isExpanding = isExpanding,
        )
    }

    fun onChildrenExpandedChanged(
        groupHeader: NotificationHeaderView?,
        isExpanded: Boolean,
    ) {
        if (groupHeader != null) {
            applyExpandedHeaderColors(groupHeader)
        }
        updatePresentations(
            groupHeader = groupHeader,
            children = emptyList(),
            expandFraction = if (isExpanded) 1f else 0f,
            isExpanded = isExpanded,
            isExpanding = false,
        )
    }

    private fun updatePresentations(
        groupHeader: NotificationHeaderView?,
        children: List<ExpandableNotificationRow>,
        expandFraction: Float,
        isExpanded: Boolean,
        isExpanding: Boolean,
    ) {
        val header = expandedHeader
        if (header != null) {
            val alpha = styleEx.expandedHeaderAlpha(expandFraction, isExpanded)
            header.visibility = if (alpha > 0.01f) View.VISIBLE else View.INVISIBLE
            header.alpha = alpha
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val blur = styleEx.expandedHeaderBlurRadius(expandFraction, isExpanded)
                header.setRenderEffect(
                    if (blur > 0.5f) {
                        RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
                    } else {
                        null
                    }
                )
            }
            if (alpha > 0.01f) {
                header.bringToFront()
            }
        }

        val overlay = collapsedOverlay
        val showOverlay =
            overlay != null && styleEx.headerStyle().useCollapsedCardOverlay && lastChildCount > 1
        if (overlay != null) {
            val overlayAlpha =
                if (showOverlay) styleEx.collapsedOverlayAlpha(expandFraction, isExpanded) else 0f
            overlay.visibility = if (overlayAlpha > 0.01f) View.VISIBLE else View.INVISIBLE
            overlay.alpha = overlayAlpha
            overlay.isClickable = overlayAlpha > 0.5f
            if (overlayAlpha > 0.01f) {
                if (groupHeader != null) {
                    bindCollapsedOverlayContent(groupHeader, children, lastChildCount)
                }
                val badgeScale = styleEx.collapsedBadgeScale(expandFraction, isExpanded)
                collapsedCountPill?.scaleX = badgeScale
                collapsedCountPill?.scaleY = badgeScale
                layoutCollapsedOverlay()
                overlay.bringToFront()
            }
        }

        if (groupHeader != null && styleEx.headerStyle().hideDefaultHeaderChromeWhenExpanded) {
            val defaultHeaderAlpha =
                when {
                    isExpanded -> 0f
                    isExpanding -> (1f - expandFraction.coerceIn(0f, 1f))
                    showOverlay -> 0f
                    else -> 1f
                }
            groupHeader.alpha = defaultHeaderAlpha
        }
    }

    private fun bindCollapsedOverlayContent(
        groupHeader: NotificationHeaderView,
        children: List<ExpandableNotificationRow>,
        count: Int,
    ) {
        val headerIcon = groupHeader.findViewById<ImageView>(com.android.internal.R.id.icon)
        val iconDrawable =
            headerIcon?.drawable?.constantState?.newDrawable()?.mutate() ?: headerIcon?.drawable
        if (iconDrawable != null) {
            collapsedIconView?.setImageDrawable(iconDrawable)
            collapsedIconView?.imageTintList = ColorStateList.valueOf(Color.WHITE)
        }

        collapsedCountText?.text = if (count > 99) "99+" else count.toString()

        val firstChild = children.firstOrNull()
        val singleLine = firstChild?.singleLineView
        val title =
            singleLine?.titleView?.text?.takeIf { it.isNotBlank() }
                ?: extractGroupTitle(groupHeader)
        val body = singleLine?.textView?.text?.takeIf { it.isNotBlank() } ?: ""
        val timeText =
            groupHeader.findViewById<TextView>(com.android.internal.R.id.time)?.text ?: ""

        collapsedTitleView?.text = title
        collapsedTextView?.text = body
        collapsedTextView?.visibility = if (body.isNotEmpty()) View.VISIBLE else View.GONE
        collapsedTimeView?.text = timeText
        collapsedTimeView?.visibility = if (timeText.isNotEmpty()) View.VISIBLE else View.GONE

        val isDark = isDarkSurface(groupHeader)
        val titleColor = if (isDark) Color.WHITE else Color.rgb(24, 26, 32)
        val bodyColor = if (isDark) Color.argb(200, 230, 232, 240) else Color.rgb(72, 76, 88)
        val accentColor = if (isDark) Color.rgb(88, 108, 178) else Color.rgb(68, 86, 148)

        collapsedTitleView?.setTextColor(titleColor)
        collapsedTextView?.setTextColor(bodyColor)
        collapsedTimeView?.setTextColor(bodyColor)
        (collapsedIconBg?.background as? GradientDrawable)?.setColor(accentColor)
        (collapsedCountPill?.background as? GradientDrawable)?.apply {
            setColor(accentColor)
            setStroke(dpToPx(1), if (isDark) Color.rgb(38, 40, 46) else Color.WHITE)
        }
        collapsedCountText?.setTextColor(Color.WHITE)
        collapsedExpandButton?.imageTintList = ColorStateList.valueOf(titleColor)
        (collapsedExpandButton?.background as? GradientDrawable)?.setColor(
            if (isDark) Color.argb(46, 255, 255, 255) else Color.argb(20, 0, 0, 0)
        )
    }

    private fun ensureCollapsedOverlay(spacing: NotificationGroupSpacing): LinearLayout {
        collapsedOverlay?.let { existing ->
            if (existing.parent == container) {
                return existing
            }
            container.removeView(existing)
        }

        val ctx = container.context
        val row =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dpToPx(16), dpToPx(14), dpToPx(16), dpToPx(14))
                clipChildren = false
                clipToPadding = false
                // Transparent so AOSP's native rounded notification card surface shows through seamlessly.
                background = null
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
            }

        val iconBoxSize = dpToPx(46)
        val iconFrame =
            FrameLayout(ctx).apply {
                clipChildren = false
                clipToPadding = false
                layoutParams =
                    LinearLayout.LayoutParams(iconBoxSize, iconBoxSize).apply {
                        marginEnd = dpToPx(12)
                    }
            }

        val iconBgSize = dpToPx(40)
        val iconBg =
            FrameLayout(ctx).apply {
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.rgb(68, 86, 148))
                    }
                layoutParams =
                    FrameLayout.LayoutParams(
                        iconBgSize,
                        iconBgSize,
                        Gravity.START or Gravity.CENTER_VERTICAL,
                    )
            }

        val iconSize = dpToPx(22)
        val icon =
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
            }
        iconBg.addView(icon)
        iconFrame.addView(iconBg)

        val pillHeightPx = dpToPx(spacing.countPillHeightDp + 3)
        val countPill =
            FrameLayout(ctx).apply {
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dpToPx(10).toFloat()
                        setColor(Color.rgb(68, 86, 148))
                        setStroke(dpToPx(1), Color.WHITE)
                    }
                layoutParams =
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        pillHeightPx,
                        Gravity.END or Gravity.TOP,
                    )
            }

        val countText =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, spacing.countPillTextSizeDp.toFloat())
                typeface = semiboldTypeface
                gravity = Gravity.CENTER
                includeFontPadding = false
                minWidth = pillHeightPx
                setPaddingRelative(dpToPx(4), 0, dpToPx(4), 0)
                setTextColor(Color.WHITE)
                layoutParams =
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER,
                    )
            }
        countPill.addView(countText)
        iconFrame.addView(countPill)
        row.addView(iconFrame)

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

        val titleView =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
                typeface = semiboldTypeface
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dpToPx(8)
                    }
            }

        val timeView =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
                maxLines = 1
                layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
            }

        topRow.addView(titleView)
        topRow.addView(timeView)
        textColumn.addView(topRow)

        val textView =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dpToPx(2) }
            }
        textColumn.addView(textView)
        row.addView(textColumn)

        val expandSizePx = dpToPx(26)
        val expandBtn =
            ImageView(ctx).apply {
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.argb(20, 0, 0, 0))
                    }
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(OplusChevronDrawable(ctx, pointUp = false))
                layoutParams =
                    LinearLayout.LayoutParams(expandSizePx, expandSizePx).apply {
                        marginStart = dpToPx(10)
                    }
            }
        row.addView(expandBtn)

        container.addView(row)
        collapsedOverlay = row
        collapsedIconBg = iconBg
        collapsedIconView = icon
        collapsedCountPill = countPill
        collapsedCountText = countText
        collapsedTitleView = titleView
        collapsedTimeView = timeView
        collapsedTextView = textView
        collapsedExpandButton = expandBtn
        return row
    }

    private fun ensureExpandedHeader(spacing: NotificationGroupSpacing): FrameLayout {
        expandedHeader?.let { existing ->
            if (existing.parent == container) {
                return existing
            }
            container.removeView(existing)
        }

        val ctx = container.context
        val root =
            FrameLayout(ctx).apply {
                clipChildren = false
                clipToPadding = false
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
            }

        val title =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, spacing.headerTitleTextSizeDp.toFloat())
                typeface = semiboldTypeface
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                setPaddingRelative(
                    dpToPx(4),
                    dpToPx(spacing.expandHeaderPaddingTopDp),
                    dpToPx(4),
                    dpToPx(6),
                )
                layoutParams =
                    FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            Gravity.START or Gravity.CENTER_VERTICAL,
                        )
                        .apply { marginEnd = dpToPx(spacing.collapseButtonSizeDp + 8) }
            }

        val buttonSizePx = dpToPx(spacing.collapseButtonSizeDp)
        val collapse =
            ImageView(ctx).apply {
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.argb(46, 255, 255, 255))
                    }
                scaleType = ImageView.ScaleType.CENTER
                isFocusable = true
                contentDescription = "Collapse"
                setImageDrawable(OplusChevronDrawable(ctx, pointUp = true))
                layoutParams =
                    FrameLayout.LayoutParams(
                            buttonSizePx,
                            buttonSizePx,
                            Gravity.END or Gravity.CENTER_VERTICAL,
                        )
                        .apply {
                            topMargin = dpToPx(spacing.expandHeaderPaddingTopDp)
                            bottomMargin = dpToPx(6)
                            marginEnd = dpToPx(4)
                        }
            }

        root.addView(title)
        root.addView(collapse)
        container.addView(root)
        expandedHeader = root
        headerTitleView = title
        collapseButton = collapse
        return root
    }

    /**
     * Restores hidden child icons (which AOSP's `NotificationGroupingUtil` clears on grouped
     * children) and applies ColorOS semibold title typography.
     */
    private fun styleExpandedChildRow(
        child: ExpandableNotificationRow,
        groupHeader: NotificationHeaderView?,
    ) {
        val summaryIcon = groupHeader?.findViewById<ImageView>(com.android.internal.R.id.icon)
        val fallbackDrawable = summaryIcon?.drawable
        restoreIconsRecursively(child, fallbackDrawable)
        applyRowTypographyRecursively(child)
    }

    private fun restoreIconsRecursively(view: View, fallbackDrawable: Drawable?) {
        if (view.id == com.android.internal.R.id.icon && view is ImageView) {
            if (view.visibility != View.VISIBLE) {
                view.visibility = View.VISIBLE
            }
            if (view.alpha < 1f) {
                view.alpha = 1f
            }
            if (view.drawable == null && fallbackDrawable != null) {
                view.setImageDrawable(fallbackDrawable.constantState?.newDrawable()?.mutate() ?: fallbackDrawable)
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                restoreIconsRecursively(view.getChildAt(i), fallbackDrawable)
            }
        }
    }

    private fun applyRowTypographyRecursively(view: View) {
        if (view is TextView &&
            (view.id == com.android.internal.R.id.title ||
                view.id == com.android.internal.R.id.app_name_text)
        ) {
            if (view.typeface != semiboldTypeface) {
                view.typeface = semiboldTypeface
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                applyRowTypographyRecursively(view.getChildAt(i))
            }
        }
    }

    private fun removeExpandedHeader() {
        expandedHeader?.let { container.removeView(it) }
        expandedHeader = null
        headerTitleView = null
        collapseButton = null
    }

    private fun removeCollapsedOverlay() {
        collapsedOverlay?.let { container.removeView(it) }
        collapsedOverlay = null
        collapsedIconBg = null
        collapsedIconView = null
        collapsedCountPill = null
        collapsedCountText = null
        collapsedTitleView = null
        collapsedTimeView = null
        collapsedTextView = null
        collapsedExpandButton = null
    }

    private fun extractGroupTitle(groupHeader: NotificationHeaderView): CharSequence {
        val appName =
            groupHeader.findViewById<TextView>(com.android.internal.R.id.app_name_text)?.text
        if (!appName.isNullOrBlank()) {
            return appName
        }
        val title = groupHeader.findViewById<TextView>(com.android.internal.R.id.title)?.text
        return title ?: ""
    }

    private fun isDarkSurface(groupHeader: NotificationHeaderView): Boolean {
        val appNameView =
            groupHeader.findViewById<TextView>(com.android.internal.R.id.app_name_text)
        val textColor = appNameView?.currentTextColor ?: Color.WHITE
        val luma =
            Color.red(textColor) * 0.299 + Color.green(textColor) * 0.587 +
                Color.blue(textColor) * 0.114
        return luma >= 128
    }

    private fun applyExpandedHeaderColors(groupHeader: NotificationHeaderView) {
        val appNameView =
            groupHeader.findViewById<TextView>(com.android.internal.R.id.app_name_text)
        val textColor = appNameView?.currentTextColor ?: Color.WHITE
        headerTitleView?.setTextColor(textColor)
        collapseButton?.imageTintList = ColorStateList.valueOf(textColor)
        val bg = collapseButton?.background as? GradientDrawable
        bg?.setColor(
            if (isDarkSurface(groupHeader)) Color.argb(46, 255, 255, 255)
            else Color.argb(24, 0, 0, 0)
        )
    }

    private fun dpToPx(dp: Int): Int =
        TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp.toFloat(),
                container.resources.displayMetrics,
            )
            .toInt()

    /** Exact ColorOS `ic_group_collapse_button.xml` vector path (optionally flipped downward). */
    private class OplusChevronDrawable(
        context: Context,
        private val pointUp: Boolean,
    ) : Drawable() {
        private val widthPx =
            TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    13f,
                    context.resources.displayMetrics,
                )
                .toInt()
        private val heightPx =
            TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    7f,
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
                        1.625f,
                        context.resources.displayMetrics,
                    )
                color = Color.argb(230, 255, 255, 255)
            }
        private val path = Path()

        override fun draw(canvas: Canvas) {
            val b = bounds
            val sx = widthPx / 13f
            val sy = heightPx / 7f
            val ox = b.exactCenterX() - widthPx / 2f
            val oy = b.exactCenterY() - heightPx / 2f
            path.reset()
            if (pointUp) {
                path.moveTo(ox + 11.702f * sx, oy + 6.376f * sy)
                path.lineTo(ox + 6.138f * sx, oy + 0.812f * sy)
                path.lineTo(ox + 0.575f * sx, oy + 6.376f * sy)
            } else {
                path.moveTo(ox + 11.702f * sx, oy + 0.812f * sy)
                path.lineTo(ox + 6.138f * sx, oy + 6.376f * sy)
                path.lineTo(ox + 0.575f * sx, oy + 0.812f * sy)
            }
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
        private val GROUP_STYLE_ROUNDNESS = SourceType.from("OplusGroupStyle")
    }
}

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
import android.widget.TextView
import org.aosp.sysui.ext.features.notification.NotificationGroupSpacing
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleEx
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleRequest

/**
 * Companion UI host living in `SystemUI-core/ext-src` (non-mirror) that renders the
 * ColorOS-inspired grouped notification styling on top of AOSP's `NotificationChildrenContainer`:
 *
 * 1. Clean expanded group header (`20dp` semibold title + `26dp` rounded collapse button).
 * 2. Stacked peeking card scaling for collapsed/transitioning child notifications.
 * 3. Smooth fade + optional blur transition for the expanded header.
 *
 * Holds only the [NotificationGroupStyleEx] contract — never imports any `*Impl` class and
 * requires zero AOSP XML resource modifications.
 */
class NotificationGroupStyleOverlayHost(
    private val container: ViewGroup,
) {
    var styleEx: NotificationGroupStyleEx = NotificationGroupStyleEx.EMPTY

    private var expandedHeader: FrameLayout? = null
    private var headerTitleView: TextView? = null
    private var collapseButton: ImageView? = null

    fun resolveDividerHeightPx(defaultPx: Int): Int =
        styleEx.spacing()?.dividerHeightDp?.let { dpToPx(it) } ?: defaultPx

    fun resolveChildPaddingPx(defaultPx: Int): Int =
        styleEx.spacing()?.childPaddingDp?.let { dpToPx(it) } ?: defaultPx

    fun resolveCollapsedBottomPaddingPx(defaultPx: Float): Float =
        styleEx.spacing()?.collapsedBottomPaddingDp?.let { dpToPx(it).toFloat() } ?: defaultPx

    fun onGroupHeaderSet(
        groupHeader: NotificationHeaderView?,
        onClickListener: View.OnClickListener?,
        isExpanded: Boolean,
    ) {
        val headerStyle = styleEx.headerStyle()
        val spacing = styleEx.spacing()
        if (!headerStyle.useCustomExpandedHeader || spacing == null || groupHeader == null) {
            removeExpandedHeader()
            return
        }

        val header = ensureExpandedHeader(spacing)
        headerTitleView?.text = extractGroupTitle(groupHeader)
        collapseButton?.contentDescription = groupHeader.expandButton?.contentDescription
        applyHeaderColors(groupHeader)
        collapseButton?.setOnClickListener(onClickListener)
        header.setOnClickListener(onClickListener)
        header.bringToFront()
        updateExpandedHeaderPresentation(
            groupHeader = groupHeader,
            expandFraction = if (isExpanded) 1f else 0f,
            isExpanded = isExpanded,
            isExpanding = false,
        )
    }

    fun onGroupHeaderRemoved() {
        removeExpandedHeader()
    }

    fun measureExpandedHeader(widthMeasureSpec: Int, headerHeight: Int) {
        val header = expandedHeader ?: return
        val heightSpec = View.MeasureSpec.makeMeasureSpec(headerHeight, View.MeasureSpec.EXACTLY)
        header.measure(widthMeasureSpec, heightSpec)
    }

    fun layoutExpandedHeader(headerHeight: Int) {
        val header = expandedHeader ?: return
        header.layout(0, 0, header.measuredWidth, headerHeight)
    }

    fun applyState(
        children: List<View>,
        groupHeader: NotificationHeaderView?,
        isExpanded: Boolean,
        isExpanding: Boolean,
        expandFraction: Float,
    ) {
        val count = children.size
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
        }
        updateExpandedHeaderPresentation(
            groupHeader = groupHeader,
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
            applyHeaderColors(groupHeader)
        }
        updateExpandedHeaderPresentation(
            groupHeader = groupHeader,
            expandFraction = if (isExpanded) 1f else 0f,
            isExpanded = isExpanded,
            isExpanding = false,
        )
    }

    private fun updateExpandedHeaderPresentation(
        groupHeader: NotificationHeaderView?,
        expandFraction: Float,
        isExpanded: Boolean,
        isExpanding: Boolean,
    ) {
        val header = expandedHeader ?: return
        val alpha = styleEx.expandedHeaderAlpha(expandFraction, isExpanded)
        val shouldShow = alpha > 0.01f
        header.visibility = if (shouldShow) View.VISIBLE else View.INVISIBLE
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
        if (styleEx.headerStyle().hideDefaultHeaderChromeWhenExpanded && groupHeader != null) {
            val defaultHeaderAlpha =
                when {
                    isExpanded -> 0f
                    isExpanding -> (1f - expandFraction.coerceIn(0f, 1f))
                    else -> 1f
                }
            groupHeader.alpha = defaultHeaderAlpha
        }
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
                typeface = Typeface.create("sans-serif-semibold", Typeface.NORMAL)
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
        val buttonBg =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(46, 255, 255, 255))
            }
        val collapse =
            ImageView(ctx).apply {
                background = buttonBg
                scaleType = ImageView.ScaleType.CENTER
                isFocusable = true
                contentDescription = "Collapse"
                setImageDrawable(ChevronUpDrawable(ctx))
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

    private fun removeExpandedHeader() {
        expandedHeader?.let { container.removeView(it) }
        expandedHeader = null
        headerTitleView = null
        collapseButton = null
    }

    private fun extractGroupTitle(groupHeader: NotificationHeaderView): CharSequence {
        val appName =
            groupHeader.findViewById<TextView>(com.android.internal.R.id.app_name_text)?.text
        if (!appName.isNullOrBlank()) {
            return appName
        }
        val title =
            groupHeader.findViewById<TextView>(com.android.internal.R.id.title)?.text
        return title ?: ""
    }

    private fun applyHeaderColors(groupHeader: NotificationHeaderView) {
        val appNameView =
            groupHeader.findViewById<TextView>(com.android.internal.R.id.app_name_text)
        val textColor = appNameView?.currentTextColor ?: Color.WHITE
        headerTitleView?.setTextColor(textColor)
        collapseButton?.imageTintList = ColorStateList.valueOf(textColor)
        val bg = collapseButton?.background as? GradientDrawable
        val isDarkText =
            Color.red(textColor) * 0.299 + Color.green(textColor) * 0.587 +
                Color.blue(textColor) * 0.114 < 128
        bg?.setColor(
            if (isDarkText) Color.argb(24, 0, 0, 0) else Color.argb(46, 255, 255, 255)
        )
    }

    private fun dpToPx(dp: Int): Int =
        TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp.toFloat(),
                container.resources.displayMetrics,
            )
            .toInt()

    /** Lightweight vector-like collapse chevron drawable (zero XML resource dependency). */
    private class ChevronUpDrawable(context: Context) : Drawable() {
        private val sizePx =
            TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    14f,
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
                        1.8f,
                        context.resources.displayMetrics,
                    )
                color = Color.WHITE
            }
        private val path = Path()

        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val halfW = sizePx * 0.28f
            val halfH = sizePx * 0.16f
            path.reset()
            path.moveTo(cx - halfW, cy + halfH)
            path.lineTo(cx, cy - halfH)
            path.lineTo(cx + halfW, cy + halfH)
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

        override fun getIntrinsicWidth(): Int = sizePx

        override fun getIntrinsicHeight(): Int = sizePx
    }
}

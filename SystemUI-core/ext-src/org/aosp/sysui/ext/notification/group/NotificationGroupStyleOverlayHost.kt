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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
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
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.NotificationHeaderView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.android.systemui.statusbar.notification.SourceType
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import org.aosp.sysui.ext.features.notification.NotificationCardStyle
import org.aosp.sysui.ext.features.notification.NotificationGroupSpacing
import org.aosp.sysui.ext.features.notification.NotificationGroupStyleEx
import org.aosp.sysui.ext.features.notification.OplusSpringCurve
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Companion UI host living in `SystemUI-core/ext-src` (non-mirror) modeled directly on the
 * ColorOS 17 notification group expand/collapse implementation (`OplusNotificationGroupExtImpl`,
 * `OplusNotificationChildrenContainerOverlayExImpl`, `GroupOverlayContainerView`,
 * `GroupExpansionAnimParams`, `GroupIconManager`).
 */
class NotificationGroupStyleOverlayHost(
    private val container: ViewGroup,
) {
    var styleEx: NotificationGroupStyleEx = NotificationGroupStyleEx.EMPTY

    private var containingNotification: ExpandableNotificationRow? = null

    private var expandedHeader: FrameLayout? = null
    private var headerTitleView: TextView? = null
    private var collapseButton: ImageView? = null

    private var collapsedOverlay: CollapsedGroupCardView? = null
    private var collapsedIconBg: FrameLayout? = null
    private var collapsedIconView: ImageView? = null
    private var collapsedCountPill: FrameLayout? = null
    private var collapsedCountText: TextView? = null
    private var collapsedLine1Avatar: ImageView? = null
    private var collapsedLine1View: TextView? = null
    private var collapsedTimeView: TextView? = null
    private var collapsedLine2Row: LinearLayout? = null
    private var collapsedLine2Avatar: ImageView? = null
    private var collapsedLine2View: TextView? = null
    private var collapsedLine3Row: LinearLayout? = null
    private var collapsedLine3Avatar: ImageView? = null
    private var collapsedLine3View: TextView? = null

    private var lastChildCount: Int = 0
    private var lastExpandedState: Boolean? = null
    private var lastGroupHeader: NotificationHeaderView? = null
    private var lastChildren: List<ExpandableNotificationRow> = emptyList()
    private var lastExpandedHeaderHeightPx: Int = 0
    private var cachedFirstChildExpandedHeightPx: Int = 0

    // Live per-channel visual state (0f = fully collapsed, 1f = fully expanded).
    private var progress: Float = 0f
    private var headerAlpha: Float = 0f
    private var contentAlpha: Float = 0f
    private var childScaleProgress: Float = 0f
    private var transitioning: Boolean = false
    private var activeDirectionExpanding: Boolean = true
    private var transitionAnimator: ValueAnimator? = null

    private var cachedPackageName: String? = null
    private var cachedAppIcon: Drawable? = null
    private val avatarDrawableCache = LinkedHashMap<String, Drawable?>(16, 0.75f, true)

    private val semiboldTypeface: Typeface by lazy {
        Typeface.create("sans-serif-semibold", Typeface.NORMAL)
    }

    fun setContainingNotification(parent: ExpandableNotificationRow?) {
        containingNotification = parent
    }

    fun isTransitioning(): Boolean = transitioning

    fun isGroupSplitTransitionEnabled(): Boolean =
        styleEx.headerStyle().showIndependentChildCardsDuringTransition && lastChildCount > 1

    private fun collapsedCardHeightDp(count: Int): Int =
        if (count >= 3) COLLAPSED_THREE_LINE_HEIGHT_DP else COLLAPSED_TWO_LINE_HEIGHT_DP

    fun resolveDividerHeightPx(defaultPx: Int): Int =
        styleEx.spacing()?.dividerHeightDp?.let { dpToPx(it) } ?: defaultPx

    fun resolveChildPaddingPx(defaultPx: Int): Int =
        styleEx.spacing()?.childPaddingDp?.let { dpToPx(it) } ?: defaultPx

    fun resolveCollapsedBottomPaddingPx(defaultPx: Float): Float =
        styleEx.spacing()?.collapsedBottomPaddingDp?.let { dpToPx(it).toFloat() } ?: defaultPx

    fun resolveCollapsedHeightPx(defaultPx: Int, isExpanded: Boolean, childCount: Int): Int =
        if (!isExpanded && childCount > 1 && styleEx.headerStyle().useCollapsedCardOverlay) {
            dpToPx(collapsedCardHeightDp(childCount))
        } else {
            defaultPx
        }

    fun ownsHeader(): Boolean = shouldHideNativeHeader()

    fun fixChildClipBottomAmount(clipBottomAmount: Int, child: ExpandableNotificationRow): Int {
        if (clipBottomAmount <= 0) return 0
        val scaleY = child.scaleY
        if (!transitioning && !(containingNotification?.isGroupExpansionChanging == true)) {
            return clipBottomAmount
        }
        return if (scaleY > 0.01f && scaleY < 0.999f) {
            (clipBottomAmount / scaleY).roundToInt()
        } else {
            clipBottomAmount
        }
    }

    fun hideNativeOverflowIfActive(overflowView: View?) {
        if (overflowView == null) return
        if (shouldHideNativeHeader()) {
            overflowView.visibility = View.INVISIBLE
            overflowView.alpha = 0f
        }
    }

    fun onGroupHeaderSet(
        groupHeader: NotificationHeaderView?,
        onClickListener: View.OnClickListener?,
        isExpanded: Boolean,
    ) {
        lastGroupHeader = groupHeader
        val headerStyle = styleEx.headerStyle()
        val spacing = styleEx.spacing()
        if (spacing == null || groupHeader == null) {
            cancelAnimator()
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

        if (lastExpandedState == null) {
            lastExpandedState = isExpanded
            val init = if (isExpanded) 1f else 0f
            progress = init
            headerAlpha = init
            contentAlpha = init
            childScaleProgress = init
            transitioning = false
        }
        applyCurrentVisualState()
    }

    fun measureExpandedHeader(widthMeasureSpec: Int, headerHeight: Int) {
        if (headerHeight > 0) {
            lastExpandedHeaderHeightPx = headerHeight
        }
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
                    dpToPx(collapsedCardHeightDp(lastChildCount)),
                    View.MeasureSpec.EXACTLY,
                )
            overlay.measure(wSpec, hSpec)
        }
    }

    fun layoutExpandedHeader(headerHeight: Int) {
        if (headerHeight > 0) {
            lastExpandedHeaderHeightPx = headerHeight
        }
        expandedHeader?.let { header ->
            header.layout(0, 0, header.measuredWidth, headerHeight)
        }
        layoutCollapsedOverlay()
    }

    private fun resolveFirstChildExpandedHeightPx(fallbackPx: Int): Int {
        val first = lastChildren.firstOrNull()
        val expandedMinH =
            first?.showingLayout?.getMinHeight(/* likeGroupExpanded= */ true) ?: 0
        if (expandedMinH > 0) {
            cachedFirstChildExpandedHeightPx = expandedMinH
            return expandedMinH
        }
        if (cachedFirstChildExpandedHeightPx > 0) {
            return cachedFirstChildExpandedHeightPx
        }
        return fallbackPx
    }

    private fun layoutCollapsedOverlay() {
        val overlay = collapsedOverlay ?: return
        val w = container.width
        if (w <= 0) return
        val collapsedH = dpToPx(collapsedCardHeightDp(lastChildCount))
        val targetH =
            if (transitioning) {
                max(collapsedH, resolveFirstChildExpandedHeightPx(collapsedH))
            } else {
                collapsedH
            }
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
        lastGroupHeader = groupHeader
        lastChildren = children
        val count = children.size
        lastChildCount = if (untruncatedChildCount > count) untruncatedChildCount else count

        if (isExpanding && expandFraction > 0f && expandFraction < 1f) {
            cancelAnimator()
            val f = expandFraction.coerceIn(0f, 1f)
            transitioning = true
            activeDirectionExpanding = f >= progress
            progress = f
            headerAlpha = f
            contentAlpha = f
            childScaleProgress = f
            lastExpandedState = isExpanded
        } else if (lastExpandedState != isExpanded) {
            startTransition(toExpanded = isExpanded)
        }

        updateChildRoundness(children, isExpanded, isExpanding)
        applyCurrentVisualState()
    }

    fun onStartAnimationToState(
        children: List<ExpandableNotificationRow>,
        groupHeader: NotificationHeaderView?,
        untruncatedChildCount: Int,
        isExpanded: Boolean,
    ) {
        lastGroupHeader = groupHeader
        lastChildren = children
        val count = children.size
        lastChildCount = if (untruncatedChildCount > count) untruncatedChildCount else count
        if (lastExpandedState != isExpanded) {
            startTransition(toExpanded = isExpanded)
        }
        updateChildRoundness(children, isExpanded, transitioning)
        applyCurrentVisualState()
    }

    fun onChildrenExpandedChanged(
        groupHeader: NotificationHeaderView?,
        isExpanded: Boolean,
    ) {
        lastGroupHeader = groupHeader
        if (groupHeader != null) {
            applyExpandedHeaderColors(groupHeader)
        }
        startTransition(toExpanded = isExpanded)
    }

    fun onGroupExpansionChangingChanged(changing: Boolean) {
        if (!changing && !transitioning) {
            applyCurrentVisualState()
        }
    }

    private fun updateChildRoundness(
        children: List<ExpandableNotificationRow>,
        isExpanded: Boolean,
        isExpanding: Boolean,
    ) {
        if (!styleEx.headerStyle().roundAllExpandedChildren) return
        val roundOn =
            isExpanded || isExpanding || transitioning || progress > 0.01f
        for (i in children.indices) {
            val child = children[i]
            if (roundOn) {
                child.requestTopRoundness(1f, GROUP_STYLE_ROUNDNESS)
                child.requestBottomRoundness(1f, GROUP_STYLE_ROUNDNESS)
            } else {
                child.requestTopRoundness(0f, GROUP_STYLE_ROUNDNESS)
                child.requestBottomRoundness(0f, GROUP_STYLE_ROUNDNESS)
            }
        }
    }

    private fun shouldHideNativeHeader(): Boolean {
        val headerStyle = styleEx.headerStyle()
        return (headerStyle.useCustomExpandedHeader || headerStyle.useCollapsedCardOverlay) &&
            lastChildCount > 1
    }

    private fun startTransition(toExpanded: Boolean) {
        lastExpandedState = toExpanded
        val target = if (toExpanded) 1f else 0f
        if (abs(progress - target) < 0.005f &&
            abs(headerAlpha - target) < 0.005f &&
            abs(contentAlpha - target) < 0.005f &&
            abs(childScaleProgress - target) < 0.005f
        ) {
            settleAt(target)
            return
        }

        val spec = styleEx.expandAnimSpec(toExpanded)
        if (spec == null) {
            settleAt(target)
            return
        }

        cancelAnimator()
        activeDirectionExpanding = toExpanded
        transitioning = true
        val startProgress = progress
        val startHeaderAlpha = headerAlpha
        val startContentAlpha = contentAlpha
        val startChildScale = childScaleProgress

        containingNotification?.updateBackgroundForGroupState()
        updateChildRoundness(lastChildren, toExpanded, isExpanding = true)

        transitionAnimator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = spec.durationMs
                interpolator = LinearInterpolator()
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    val pCurve =
                        evaluateSpring(spec.progressSpring.response, spec.progressSpring.bounce, t)
                    val hCurve =
                        evaluateSpring(
                            spec.headerAlphaSpring.response,
                            spec.headerAlphaSpring.bounce,
                            t,
                        )
                    val cCurve =
                        evaluateSpring(
                            spec.contentAlphaSpring.response,
                            spec.contentAlphaSpring.bounce,
                            t,
                        )
                    val sCurve =
                        evaluateSpring(
                            spec.childScaleSpring.response,
                            spec.childScaleSpring.bounce,
                            t,
                        )

                    progress = lerp(startProgress, target, pCurve).coerceIn(0f, 1f)
                    headerAlpha = lerp(startHeaderAlpha, target, hCurve).coerceIn(0f, 1f)
                    contentAlpha = lerp(startContentAlpha, target, cCurve).coerceIn(0f, 1f)
                    childScaleProgress = lerp(startChildScale, target, sCurve).coerceIn(0f, 1.15f)
                    applyCurrentVisualState()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        private var canceled = false

                        override fun onAnimationCancel(animation: Animator) {
                            canceled = true
                        }

                        override fun onAnimationEnd(animation: Animator) {
                            transitionAnimator = null
                            if (!canceled) {
                                settleAt(target)
                            }
                        }
                    }
                )
                start()
            }
    }

    private fun settleAt(target: Float) {
        transitioning = false
        progress = target
        headerAlpha = target
        contentAlpha = target
        childScaleProgress = target
        updateChildRoundness(lastChildren, isExpanded = target >= 0.5f, isExpanding = false)
        containingNotification?.updateBackgroundForGroupState()
        applyCurrentVisualState()
    }

    private fun cancelAnimator() {
        transitionAnimator?.cancel()
        transitionAnimator = null
    }

    private fun applyCurrentVisualState() {
        val groupHeader = lastGroupHeader
        val useOverlay = styleEx.headerStyle().useCollapsedCardOverlay && lastChildCount > 1
        val spec = styleEx.expandAnimSpec(activeDirectionExpanding)
        val p = progress.coerceIn(0f, 1f)
        val hAlpha = headerAlpha.coerceIn(0f, 1f)
        val cAlpha = contentAlpha.coerceIn(0f, 1f)
        val aospAnimating = containingNotification?.isGroupExpansionChanging == true
        val activeTransition = transitioning || aospAnimating || (p > 0.005f && p < 0.995f)

        if (groupHeader != null && shouldHideNativeHeader()) {
            if (groupHeader.visibility != View.INVISIBLE) {
                groupHeader.visibility = View.INVISIBLE
            }
            if (groupHeader.alpha != 0f) {
                groupHeader.alpha = 0f
            }
        }

        // Two-phase ColorOS overlay morph with crisp non-overlapping cross-fade:
        // - Expand: phase 1 (0 -> 0.30) keeps overlay opaque while morphing height and gliding
        //   down from 0 -> headerHeight; phase 2 (0.30 -> 0.65) fades overlay cleanly out BEFORE
        //   child[0] content reaches full opacity (zero double-text ghosting).
        // - Collapse: children fade out rapidly first (1.0 -> 0.55), then overlay fades cleanly in
        //   (0.55 -> 0.25) and settles smoothly to y=0 at full collapsed height (zero squishing).
        val clipProgress = styleEx.overlayClipProgress(p, activeDirectionExpanding)
        val overlayAlpha =
            if (!useOverlay) {
                0f
            } else if (!activeTransition) {
                if (p < 0.5f) 1f else 0f
            } else if (activeDirectionExpanding) {
                val baseFade = styleEx.overlayFadeAlpha(p, expanding = true)
                // Accelerate fade completion so overlay clears crisply before child[0] text enters.
                ((baseFade - 0.30f) / 0.70f).coerceIn(0f, 1f)
            } else {
                // On collapse, bring overlay in cleanly once children have tucked in and faded.
                ((0.55f - p) / 0.30f).coerceIn(0f, 1f)
            }

        collapsedOverlay?.let { overlay ->
            overlay.visibility = if (overlayAlpha > 0.01f) View.VISIBLE else View.INVISIBLE
            overlay.alpha = overlayAlpha
            overlay.isClickable = !activeTransition && p < 0.5f && overlayAlpha > 0.5f

            if (overlayAlpha > 0.01f) {
                if (groupHeader != null) {
                    bindCollapsedOverlayContent(groupHeader, lastChildren, lastChildCount)
                }

                val badgeScale = (1f - hAlpha).coerceIn(0f, 1f)
                collapsedCountPill?.scaleX = badgeScale
                collapsedCountPill?.scaleY = badgeScale

                val needsOwnCardSurface =
                    activeTransition &&
                        styleEx.headerStyle().showIndependentChildCardsDuringTransition
                val cornerRadiusPx = resolveCardCornerRadiusPx()
                val collapsedH = dpToPx(collapsedCardHeightDp(lastChildCount))
                val firstChildExpandedH =
                    max(collapsedH, resolveFirstChildExpandedHeightPx(collapsedH))

                val visibleHeight =
                    if (activeTransition) {
                        lerp(collapsedH.toFloat(), firstChildExpandedH.toFloat(), clipProgress)
                            .roundToInt()
                            .coerceAtLeast(collapsedH)
                    } else {
                        collapsedH
                    }

                overlay.updateCardPresentation(
                    drawOwnSurface = needsOwnCardSurface,
                    surfaceColor = resolveCardSurfaceColor(groupHeader, opaqueForMorph = true),
                    cornerRadiusPx = cornerRadiusPx,
                    visibleHeightPx = visibleHeight,
                    cardStyle = styleEx.cardStyle(),
                    isDarkSurface = groupHeader == null || isDarkSurface(groupHeader),
                )

                // Smoothly glide overlay from y=0 (collapsed) -> expandedHeaderHeight (aligned with
                // child[0]'s expanded top), avoiding AOSP's hidden collapsedHeaderMargin offset.
                val headerTravelPx =
                    (if (lastExpandedHeaderHeightPx > 0) lastExpandedHeaderHeightPx
                    else dpToPx(DEFAULT_EXPANDED_HEADER_HEIGHT_DP))
                        .toFloat()
                val targetTranslationY =
                    if (activeTransition) {
                        (p * headerTravelPx).coerceAtLeast(0f)
                    } else {
                        0f
                    }
                if (overlay.translationY != targetTranslationY) {
                    overlay.translationY = targetTranslationY
                }

                layoutCollapsedOverlay()
                overlay.bringToFront()
            } else {
                overlay.translationY = 0f
                overlay.updateCardPresentation(
                    drawOwnSurface = false,
                    surfaceColor = Color.TRANSPARENT,
                    cornerRadiusPx = 0f,
                    visibleHeightPx = 0,
                )
            }
        }

        val expandedOffsetDp = spec?.headerCollapsedOffsetDp ?: DEFAULT_HEADER_COLLAPSED_OFFSET_DP
        val maxBlurPx = spec?.maxHeaderBlurRadiusPx ?: DEFAULT_MAX_HEADER_BLUR_PX
        val showExpandedHeader =
            styleEx.headerStyle().useCustomExpandedHeader && lastChildCount > 1
        val effectiveHeaderAlpha = if (showExpandedHeader) hAlpha else 0f
        expandedHeader?.let { header ->
            header.visibility = if (effectiveHeaderAlpha > 0.01f) View.VISIBLE else View.INVISIBLE
            header.alpha = effectiveHeaderAlpha
            header.translationY = (1f - p) * dpToPx(expandedOffsetDp)
            header.isClickable = effectiveHeaderAlpha > 0.5f

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (effectiveHeaderAlpha > 0.01f && effectiveHeaderAlpha < 0.99f && maxBlurPx > 0f) {
                    val blur = ((1f - effectiveHeaderAlpha) * maxBlurPx).coerceAtLeast(0.5f)
                    header.setRenderEffect(
                        RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
                    )
                } else {
                    header.setRenderEffect(null)
                }
            }

            if (effectiveHeaderAlpha > 0.01f) {
                header.bringToFront()
            }
        }

        val children = lastChildren
        val fullyCollapsedAtRest = useOverlay && !activeTransition && p <= 0.005f
        val fullyExpandedAtRest = !activeTransition && p >= 0.995f
        for (i in children.indices) {
            val child = children[i]
            val targetScale =
                when {
                    fullyCollapsedAtRest || fullyExpandedAtRest -> 1f
                    else -> {
                        val base = max(MIN_STACK_SCALE, 1f - i * STACK_SCALE_STEP)
                        (base + (1f - base) * childScaleProgress).coerceIn(MIN_STACK_SCALE, 1.03f)
                    }
                }
            if (child.scaleX != targetScale || child.scaleY != targetScale) {
                child.pivotX = child.width * 0.5f
                child.pivotY = 0f
                child.scaleX = targetScale
                child.scaleY = targetScale
            }

            val rowAlpha =
                when {
                    fullyCollapsedAtRest -> 0f
                    !useOverlay || fullyExpandedAtRest -> 1f
                    activeDirectionExpanding -> (p / 0.16f).coerceIn(0f, 1f)
                    // On collapse, fade retreating child cards out cleanly as overlay takes over.
                    else -> ((p - 0.22f) / 0.38f).coerceIn(0f, 1f)
                }
            if (child.alpha != rowAlpha) {
                child.alpha = rowAlpha
            }

            val layoutAlpha =
                when {
                    fullyCollapsedAtRest || fullyExpandedAtRest || !useOverlay -> 1f
                    activeDirectionExpanding ->
                        if (i == 0) {
                            // Keep child[0] text hidden until overlay is nearly gone -> zero ghosting.
                            ((1f - overlayAlpha) * 1.35f - 0.20f).coerceIn(0f, 1f) * cAlpha
                        } else {
                            cAlpha
                        }
                    // On collapse, drop child content text rapidly before overlay fades in.
                    else -> ((p - 0.50f) / 0.42f).coerceIn(0f, 1f)
                }
            val showingLayout = child.showingLayout
            if (showingLayout != null && showingLayout.alpha != layoutAlpha) {
                showingLayout.alpha = layoutAlpha
            }

            if (!fullyCollapsedAtRest) {
                styleExpandedChildRow(child, groupHeader)
            }
        }
    }

    private fun evaluateSpring(response: Float, bounce: Float, t: Float): Float =
        OplusSpringCurve.evaluate(response.toDouble(), bounce.toDouble(), t)

    private fun lerp(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction

    private fun resolveCardSurfaceColor(
        groupHeader: NotificationHeaderView?,
        opaqueForMorph: Boolean,
    ): Int {
        val parent = containingNotification
        if (parent != null) {
            val bg = parent.calculateBgColor()
            if (Color.alpha(bg) > 0) {
                return if (opaqueForMorph) {
                    Color.argb(248, Color.red(bg), Color.green(bg), Color.blue(bg))
                } else {
                    bg
                }
            }
        }
        val isDark = groupHeader != null && isDarkSurface(groupHeader)
        return if (isDark) Color.rgb(42, 44, 52) else Color.rgb(242, 243, 248)
    }

    private fun resolveCardCornerRadiusPx(): Float {
        val parent = containingNotification
        val r = parent?.topCornerRadius ?: 0f
        return if (r > 1f) r else dpToPx(DEFAULT_CARD_CORNER_RADIUS_DP).toFloat()
    }

    private fun extractChildTitleAndBody(row: ExpandableNotificationRow?): Pair<String, String> {
        if (row == null) return "" to ""
        val sl = row.singleLineView
        var title = sl?.titleView?.text?.toString()?.trim().orEmpty()
        var body = sl?.textView?.text?.toString()?.trim().orEmpty()
        if (title.isEmpty() && body.isEmpty()) {
            val notif = row.entryAdapter?.sbn?.notification
            val extras = notif?.extras ?: Bundle.EMPTY
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            if (body.isEmpty()) {
                val messages =
                    Notification.MessagingStyle.Message.getMessagesFromBundleArray(
                        extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                    )
                val latest = messages.lastOrNull()
                if (latest != null) {
                    val sender = latest.senderPerson?.name?.toString()?.trim().orEmpty()
                    val msg = latest.text?.toString()?.trim().orEmpty()
                    if (title.isEmpty()) {
                        title = sender
                        body = msg
                    } else {
                        body = if (sender.isNotEmpty() && sender != title) "$sender: $msg" else msg
                    }
                }
            }
        }
        return title to body
    }

    private fun formatChildPreviewSpannable(
        row: ExpandableNotificationRow?,
        primaryColor: Int,
        secondaryColor: Int,
    ): CharSequence {
        val (title, body) = extractChildTitleAndBody(row)
        if (title.isEmpty() && body.isEmpty()) return ""
        val ssb = SpannableStringBuilder()
        if (title.isNotEmpty()) {
            val start = ssb.length
            ssb.append(title)
            val end = ssb.length
            ssb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            ssb.setSpan(
                ForegroundColorSpan(primaryColor),
                start,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        if (body.isNotEmpty()) {
            if (ssb.isNotEmpty()) {
                ssb.append("  ")
            }
            val start = ssb.length
            ssb.append(body)
            val end = ssb.length
            ssb.setSpan(
                ForegroundColorSpan(secondaryColor),
                start,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        return ssb
    }

    private fun extractChildAvatarDrawable(row: ExpandableNotificationRow?): Drawable? {
        val sbn = row?.entryAdapter?.sbn ?: return null
        val notif = sbn.notification ?: return null
        val extras = notif.extras ?: Bundle.EMPTY

        // Prefer MessagingStyle latest sender Person avatar, then notification largeIcon.
        val messages =
            Notification.MessagingStyle.Message.getMessagesFromBundleArray(
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            )
        val icon = messages.lastOrNull()?.senderPerson?.icon ?: notif.getLargeIcon() ?: return null
        val cacheKey = "${sbn.key}:${sbn.postTime}:${icon.hashCode()}"
        if (avatarDrawableCache.containsKey(cacheKey)) {
            return avatarDrawableCache[cacheKey]
        }
        val loaded =
            try {
                icon.loadDrawable(container.context)
            } catch (_: Throwable) {
                null
            }
        if (avatarDrawableCache.size >= 16) {
            val eldest = avatarDrawableCache.keys.firstOrNull()
            if (eldest != null) {
                avatarDrawableCache.remove(eldest)
            }
        }
        avatarDrawableCache[cacheKey] = loaded
        return loaded
    }

    private fun resolveGroupTimestamp(
        groupHeader: NotificationHeaderView,
        children: List<ExpandableNotificationRow>,
    ): CharSequence {
        val headerTime = groupHeader.findViewById<TextView>(com.android.internal.R.id.time)?.text
        if (!headerTime.isNullOrBlank()) return headerTime

        val firstChild = children.firstOrNull()
        val childTime = firstChild?.findViewById<TextView>(com.android.internal.R.id.time)?.text
        if (!childTime.isNullOrBlank()) return childTime

        val sbn = firstChild?.entryAdapter?.sbn ?: containingNotification?.entryAdapter?.sbn
        val ts =
            when {
                sbn == null -> 0L
                sbn.notification.`when` > 0L -> sbn.notification.`when`
                else -> sbn.postTime
            }
        if (ts <= 0L) return ""
        val now = System.currentTimeMillis()
        if (now - ts in -60_000L..59_999L) {
            return if (Locale.getDefault().language == "zh") "刚刚" else "now"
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

    private fun resolveAppIconForCollapsedCard(
        groupHeader: NotificationHeaderView,
        children: List<ExpandableNotificationRow>,
    ): Pair<Drawable?, Boolean> {
        val sbn =
            containingNotification?.entryAdapter?.sbn
                ?: children.firstOrNull()?.entryAdapter?.sbn
        val pkg = sbn?.packageName
        if (!pkg.isNullOrEmpty() && pkg != "com.android.shell" && pkg != "android") {
            if (pkg != cachedPackageName) {
                cachedPackageName = pkg
                cachedAppIcon =
                    try {
                        container.context.packageManager.getApplicationIcon(pkg)
                    } catch (_: Throwable) {
                        null
                    }
            }
            val appIcon = cachedAppIcon
            if (appIcon != null) {
                return (appIcon.constantState?.newDrawable()?.mutate() ?: appIcon) to true
            }
        }
        val headerIcon = groupHeader.findViewById<ImageView>(com.android.internal.R.id.icon)
        val smallIcon =
            headerIcon?.drawable?.constantState?.newDrawable()?.mutate() ?: headerIcon?.drawable
        return smallIcon to false
    }

    private fun resolveAccentSeedColor(
        groupHeader: NotificationHeaderView,
        children: List<ExpandableNotificationRow>,
        isDark: Boolean,
    ): Int {
        val sbn =
            containingNotification?.entryAdapter?.sbn
                ?: children.firstOrNull()?.entryAdapter?.sbn
        val notifColor = sbn?.notification?.color ?: Notification.COLOR_DEFAULT
        if (notifColor != Notification.COLOR_DEFAULT && Color.alpha(notifColor) > 0) {
            return notifColor
        }
        return if (isDark) Color.rgb(88, 108, 178) else Color.rgb(68, 86, 148)
    }

    private fun bindCollapsedOverlayContent(
        groupHeader: NotificationHeaderView,
        children: List<ExpandableNotificationRow>,
        count: Int,
    ) {
        val isDark = isDarkSurface(groupHeader)
        val cardStyle = styleEx.cardStyle()
        val (iconDrawable, isFullAppIcon) = resolveAppIconForCollapsedCard(groupHeader, children)
        val accentSeed = resolveAccentSeedColor(groupHeader, children, isDark)

        val iconView = collapsedIconView
        val iconBg = collapsedIconBg
        if (iconView != null && iconBg != null) {
            if (iconDrawable != null) {
                iconView.setImageDrawable(iconDrawable)
            }
            val lp = iconView.layoutParams as? FrameLayout.LayoutParams
            if (isFullAppIcon) {
                iconView.imageTintList = null
                val fullSize = dpToPx(cardStyle.appIconSizeDp)
                if (lp != null && (lp.width != fullSize || lp.height != fullSize)) {
                    lp.width = fullSize
                    lp.height = fullSize
                    iconView.layoutParams = lp
                }
                (iconBg.background as? GradientDrawable)?.setColor(Color.TRANSPARENT)
            } else {
                iconView.imageTintList = ColorStateList.valueOf(Color.WHITE)
                val innerSize = dpToPx(SMALL_ICON_INNER_SIZE_DP)
                if (lp != null && (lp.width != innerSize || lp.height != innerSize)) {
                    lp.width = innerSize
                    lp.height = innerSize
                    iconView.layoutParams = lp
                }
                (iconBg.background as? GradientDrawable)?.setColor(accentSeed)
            }
        }

        val countLabel = if (count > 99) "99+" else count.toString()
        collapsedCountText?.let { tv ->
            tv.text = countLabel
            val horizPad = if (countLabel.length > 1) dpToPx(5) else 0
            if (tv.paddingStart != horizPad) {
                tv.setPaddingRelative(horizPad, 0, horizPad, 0)
            }
        }

        val primaryColor = if (isDark) Color.WHITE else Color.rgb(24, 26, 32)
        val secondaryColor =
            if (isDark) Color.argb(222, 240, 242, 248) else Color.rgb(72, 76, 88)
        val timeColor =
            if (isDark) Color.argb(170, 232, 234, 242) else Color.rgb(112, 116, 128)

        val child0 = children.getOrNull(0)
        val child1 = children.getOrNull(1)
        val child2 = if (count >= 3) children.getOrNull(2) else null

        val line1 =
            formatChildPreviewSpannable(child0, primaryColor, secondaryColor).ifEmpty {
                extractGroupTitle(groupHeader)
            }
        val line2 = formatChildPreviewSpannable(child1, primaryColor, secondaryColor)
        val line3 = formatChildPreviewSpannable(child2, primaryColor, secondaryColor)
        val timeText = resolveGroupTimestamp(groupHeader, children)

        collapsedLine1View?.text = line1
        collapsedLine1View?.setTextColor(primaryColor)
        bindLineAvatar(collapsedLine1Avatar, extractChildAvatarDrawable(child0))

        collapsedTimeView?.text = timeText
        collapsedTimeView?.visibility = if (timeText.isNotEmpty()) View.VISIBLE else View.GONE
        collapsedTimeView?.setTextColor(timeColor)

        collapsedLine2View?.text = line2
        collapsedLine2View?.setTextColor(primaryColor)
        collapsedLine2Row?.visibility = if (line2.isNotEmpty()) View.VISIBLE else View.GONE
        bindLineAvatar(collapsedLine2Avatar, if (line2.isNotEmpty()) extractChildAvatarDrawable(child1) else null)

        collapsedLine3View?.text = line3
        collapsedLine3View?.setTextColor(primaryColor)
        collapsedLine3Row?.visibility = if (line3.isNotEmpty()) View.VISIBLE else View.GONE
        bindLineAvatar(collapsedLine3Avatar, if (line3.isNotEmpty()) extractChildAvatarDrawable(child2) else null)

        // ColorOS count badge is always a crisp bright pearl-white circle/pill with dark charcoal text.
        (collapsedCountPill?.background as? GradientDrawable)?.setColor(
            Color.argb(246, 255, 255, 255)
        )
        collapsedCountText?.setTextColor(Color.argb(235, 24, 26, 30))
    }

    private fun bindLineAvatar(avatarView: ImageView?, drawable: Drawable?) {
        if (avatarView == null) return
        if (drawable != null) {
            avatarView.setImageDrawable(drawable)
            if (avatarView.visibility != View.VISIBLE) {
                avatarView.visibility = View.VISIBLE
            }
        } else {
            if (avatarView.visibility != View.GONE) {
                avatarView.visibility = View.GONE
            }
        }
    }

    private fun createLineAvatarView(ctx: Context, sizePx: Int): ImageView =
        ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider =
                object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setOval(0, 0, view.width, view.height)
                    }
                }
            clipToOutline = true
            visibility = View.GONE
            layoutParams =
                LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    marginEnd = dpToPx(6)
                }
        }

    private fun ensureCollapsedOverlay(spacing: NotificationGroupSpacing): CollapsedGroupCardView {
        collapsedOverlay?.let { existing ->
            if (existing.parent == container) {
                return existing
            }
            container.removeView(existing)
        }

        val ctx = container.context
        val cardStyle = styleEx.cardStyle()
        val row =
            CollapsedGroupCardView(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(
                    dpToPx(cardStyle.horizontalPaddingStartDp),
                    dpToPx(spacing.collapsedTopPaddingDp),
                    dpToPx(cardStyle.horizontalPaddingEndDp),
                    dpToPx(spacing.collapsedBottomPaddingDp),
                )
                clipChildren = false
                clipToPadding = false
                background = null
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dpToPx(COLLAPSED_TWO_LINE_HEIGHT_DP),
                    )
            }

        val iconBgSize = dpToPx(cardStyle.appIconSizeDp)
        val iconBoxSize = iconBgSize + dpToPx(8)
        val iconFrame =
            FrameLayout(ctx).apply {
                clipChildren = false
                clipToPadding = false
                layoutParams =
                    LinearLayout.LayoutParams(iconBoxSize, iconBoxSize).apply {
                        marginEnd = dpToPx(10)
                    }
            }

        val iconCornerPx = dpToPx(cardStyle.appIconCornerRadiusDp).toFloat()
        val iconBg =
            FrameLayout(ctx).apply {
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = iconCornerPx
                        setColor(Color.rgb(68, 86, 148))
                    }
                outlineProvider =
                    object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, iconCornerPx)
                        }
                    }
                clipToOutline = true
                layoutParams =
                    FrameLayout.LayoutParams(iconBgSize, iconBgSize, Gravity.START or Gravity.BOTTOM)
                        .apply {
                            bottomMargin = dpToPx(2)
                        }
            }

        val icon =
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                layoutParams =
                    FrameLayout.LayoutParams(
                        dpToPx(SMALL_ICON_INNER_SIZE_DP),
                        dpToPx(SMALL_ICON_INNER_SIZE_DP),
                        Gravity.CENTER,
                    )
            }
        iconBg.addView(icon)
        iconFrame.addView(iconBg)

        val pillHeightPx = dpToPx(cardStyle.countBadgeHeightDp)
        val countPill =
            FrameLayout(ctx).apply {
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = pillHeightPx / 2f
                        setColor(Color.argb(246, 255, 255, 255))
                    }
                elevation = dpToPx(3).toFloat()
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
                setTextColor(Color.argb(235, 24, 26, 30))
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

        val avatarSizePx = dpToPx(cardStyle.lineAvatarSizeDp)
        val lineGapPx = dpToPx(cardStyle.lineGapDp)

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

        val line1Avatar = createLineAvatarView(ctx, avatarSizePx)
        val line1View =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dpToPx(8)
                    }
            }

        val timeView =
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

        topRow.addView(line1Avatar)
        topRow.addView(line1View)
        topRow.addView(timeView)
        textColumn.addView(topRow)

        val line2Row =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = lineGapPx }
            }
        val line2Avatar = createLineAvatarView(ctx, avatarSizePx)
        val line2View =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        line2Row.addView(line2Avatar)
        line2Row.addView(line2View)
        textColumn.addView(line2Row)

        val line3Row =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = lineGapPx }
            }
        val line3Avatar = createLineAvatarView(ctx, avatarSizePx)
        val line3View =
            TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        line3Row.addView(line3Avatar)
        line3Row.addView(line3View)
        textColumn.addView(line3Row)

        row.addView(textColumn)

        container.addView(row)
        collapsedOverlay = row
        collapsedIconBg = iconBg
        collapsedIconView = icon
        collapsedCountPill = countPill
        collapsedCountText = countText
        collapsedLine1Avatar = line1Avatar
        collapsedLine1View = line1View
        collapsedTimeView = timeView
        collapsedLine2Row = line2Row
        collapsedLine2Avatar = line2Avatar
        collapsedLine2View = line2View
        collapsedLine3Row = line3Row
        collapsedLine3Avatar = line3Avatar
        collapsedLine3View = line3View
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

        val buttonWidthPx = dpToPx(34)
        val buttonHeightPx = dpToPx(24)
        val collapse =
            ImageView(ctx).apply {
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = buttonHeightPx * 0.5f
                        setColor(Color.argb(46, 255, 255, 255))
                    }
                scaleType = ImageView.ScaleType.CENTER
                isFocusable = true
                contentDescription = "Collapse"
                setImageDrawable(OplusChevronDrawable(ctx, pointUp = true))
                layoutParams =
                    FrameLayout.LayoutParams(
                            buttonWidthPx,
                            buttonHeightPx,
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
                view.setImageDrawable(
                    fallbackDrawable.constantState?.newDrawable()?.mutate() ?: fallbackDrawable
                )
            }
            val iconCornerPx = dpToPx(10).toFloat()
            view.outlineProvider =
                object : ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: Outline) {
                        outline.setRoundRect(0, 0, v.width, v.height, iconCornerPx)
                    }
                }
            view.clipToOutline = true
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
        collapsedLine1Avatar = null
        collapsedLine1View = null
        collapsedTimeView = null
        collapsedLine2Row = null
        collapsedLine2Avatar = null
        collapsedLine2View = null
        collapsedLine3Row = null
        collapsedLine3Avatar = null
        collapsedLine3View = null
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

    private class CollapsedGroupCardView(context: Context) : LinearLayout(context) {
        private var drawOwnSurface: Boolean = false
        private var surfaceColor: Int = Color.TRANSPARENT
        private var cornerRadiusPx: Float = 0f
        private var visibleHeightPx: Int = 0
        private var darkSurface: Boolean = true
        private val surfaceHost = NotificationCardSurfaceHost(context)
        private val surfaceDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
            }

        init {
            setWillNotDraw(false)
            outlineProvider =
                object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        val h =
                            if (visibleHeightPx > 0) visibleHeightPx.coerceAtMost(view.height)
                            else view.height
                        if (view.width > 0 && h > 0) {
                            outline.setRoundRect(0, 0, view.width, h, cornerRadiusPx)
                        }
                    }
                }
        }

        fun updateCardPresentation(
            drawOwnSurface: Boolean,
            surfaceColor: Int,
            cornerRadiusPx: Float,
            visibleHeightPx: Int,
            cardStyle: NotificationCardStyle = NotificationCardStyle.ORIGINAL,
            isDarkSurface: Boolean = true,
        ) {
            surfaceHost.cardStyle = cardStyle
            val changed =
                this.drawOwnSurface != drawOwnSurface ||
                    this.surfaceColor != surfaceColor ||
                    this.cornerRadiusPx != cornerRadiusPx ||
                    this.visibleHeightPx != visibleHeightPx ||
                    this.darkSurface != isDarkSurface
            if (!changed) return

            this.drawOwnSurface = drawOwnSurface
            this.surfaceColor = surfaceColor
            this.cornerRadiusPx = cornerRadiusPx
            this.visibleHeightPx = visibleHeightPx
            this.darkSurface = isDarkSurface

            if (drawOwnSurface) {
                if (surfaceHost.isGlassSurfaceEnabled()) {
                    if (background != null) {
                        background = null
                    }
                } else {
                    surfaceDrawable.setColor(surfaceColor)
                    surfaceDrawable.cornerRadius = cornerRadiusPx
                    if (background !== surfaceDrawable) {
                        background = surfaceDrawable
                    }
                }
                if (!clipToOutline) {
                    clipToOutline = true
                }
                invalidateOutline()
            } else {
                if (background != null) {
                    background = null
                }
                if (clipToOutline) {
                    clipToOutline = false
                }
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (drawOwnSurface && surfaceHost.isGlassSurfaceEnabled()) {
                val h =
                    if (visibleHeightPx > 0) visibleHeightPx.coerceAtMost(height) else height
                surfaceHost.drawUniformGlassCard(
                    canvas = canvas,
                    width = width,
                    height = h,
                    cornerRadiusPx = cornerRadiusPx,
                    isDarkSurface = darkSurface,
                    opaqueForMorph = true,
                )
            }
            super.onDraw(canvas)
        }
    }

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
        private const val SMALL_ICON_INNER_SIZE_DP = 20
        private const val COLLAPSED_TWO_LINE_HEIGHT_DP = 78
        private const val COLLAPSED_THREE_LINE_HEIGHT_DP = 102
        private const val DEFAULT_EXPANDED_HEADER_HEIGHT_DP = 44
        private const val DEFAULT_CARD_CORNER_RADIUS_DP = 24
        private const val DEFAULT_HEADER_COLLAPSED_OFFSET_DP = 24
        private const val DEFAULT_MAX_HEADER_BLUR_PX = 30f
        private const val STACK_SCALE_STEP = 0.05f
        private const val MIN_STACK_SCALE = 0.1f
        private val GROUP_STYLE_ROUNDNESS = SourceType.from("OplusGroupStyle")
    }
}

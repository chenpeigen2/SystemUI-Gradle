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
package org.aosp.sysui.ext.product

import org.aosp.sysui.ext.features.notification.DynamicStackCardInput
import org.aosp.sysui.ext.features.notification.NotificationStackingEx
import org.aosp.sysui.ext.features.notification.NotificationStackingSpec
import org.aosp.sysui.ext.features.notification.StaticStackCardInput
import org.aosp.sysui.ext.features.notification.impl.OplusNotificationStackingExImpl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationStackingExTest {
    @Test
    fun emptyPreservesNativeAospBehavior() {
        val ex = NotificationStackingEx.EMPTY
        assertEquals(NotificationStackingSpec.ORIGINAL, ex.spec())
        assertFalse(ex.spec().enabled)
        assertFalse(ex.spec().hideNativeShelf)
        assertFalse(ex.isEnabledForScreenHeight(800))

        val out =
            ex.evaluateDynamicCard(
                DynamicStackCardInput(
                    yTranslationPx = 900f,
                    heightPx = 100f,
                    bottomBorderPx = 1000f,
                    prevCardBottomPx = 950f,
                    restartStack = false,
                    isKeyguard = false,
                    density = 1f,
                )
            )
        assertEquals(900f, out.translationYPx, 0.001f)
        assertEquals(1f, out.scale, 0.001f)
        assertEquals(1f, out.alpha, 0.001f)
        assertFalse(out.hidden)
        assertEquals(0, ex.evaluateMaskColor(0.8f, isDarkSurface = true))
    }

    @Test
    fun oplusSpecMatchesColorOsExtractedDimens() {
        val impl = OplusNotificationStackingExImpl()
        val s = impl.spec()
        assertTrue(s.enabled)
        assertTrue(s.hideNativeShelf)
        assertEquals(480, s.minWindowHeightDp)
        assertEquals(40, s.translationDampingHeightDp)
        assertEquals(30, s.scaleDampingBaseHeightDp)
        assertEquals(12, s.fadeOutRangeDp)
        assertEquals(134, s.largeNotificationHeightDp)
        assertEquals(98, s.stackedLargeNotificationLimitedHeightDp)
        assertEquals(29, s.firstKeyguardVisibleHeightDp)
        assertEquals(26, s.secondKeyguardVisibleHeightDp)
        assertEquals(0.8f, s.minScale, 0.0001f)
        assertFalse(impl.isEnabledForScreenHeight(420))
        assertTrue(impl.isEnabledForScreenHeight(800))
    }

    @Test
    fun dynamicStackDampsTranslationScaleAndFadesOutAtBottom() {
        val impl = OplusNotificationStackingExImpl()
        val density = 1f
        val bottomBorder = 1000f

        // Card well above bottom damping zone: untouched.
        val above =
            impl.evaluateDynamicCard(
                DynamicStackCardInput(
                    yTranslationPx = 500f,
                    heightPx = 80f,
                    bottomBorderPx = bottomBorder,
                    prevCardBottomPx = 490f,
                    restartStack = false,
                    isKeyguard = false,
                    density = density,
                )
            )
        assertEquals(500f, above.translationYPx, 0.001f)
        assertEquals(1.0f, above.scale, 0.001f)
        assertEquals(1.0f, above.alpha, 0.001f)
        assertFalse(above.hidden)

        // Card entering bottom damping zone: Y damped toward bottomBorder - height, scale shrinks.
        val entering =
            impl.evaluateDynamicCard(
                DynamicStackCardInput(
                    yTranslationPx = 940f,
                    heightPx = 80f,
                    bottomBorderPx = bottomBorder,
                    prevCardBottomPx = 930f,
                    restartStack = false,
                    isKeyguard = false,
                    density = density,
                )
            )
        assertTrue(entering.translationYPx < 940f, "expected damped Y < 940, got ${entering.translationYPx}")
        assertTrue(entering.scale < 1.0f && entering.scale >= 0.8f, "scale=${entering.scale}")
        assertTrue(entering.stackedProgress > 0f, "stackedProgress=${entering.stackedProgress}")
        assertFalse(entering.hidden)

        // Second stacked layer: still visible, scaled down, visual bottom aligned near bottomBorder.
        val secondLayer =
            impl.evaluateDynamicCard(
                DynamicStackCardInput(
                    yTranslationPx = 1020f,
                    heightPx = 80f,
                    bottomBorderPx = bottomBorder,
                    prevCardBottomPx = 990f,
                    restartStack = false,
                    isKeyguard = false,
                    density = density,
                )
            )
        assertEquals(1.0f, secondLayer.alpha, 0.001f)
        assertFalse(secondLayer.hidden)
        val visualBottom =
            secondLayer.translationYPx + 80f - (1.0f - secondLayer.scale) * 80f * 0.5f
        assertTrue(visualBottom <= bottomBorder + 0.5f, "visualBottom=$visualBottom")

        // Card pushed far past 2 stacked layers + fade range: hidden.
        val deep =
            impl.evaluateDynamicCard(
                DynamicStackCardInput(
                    yTranslationPx = 1100f,
                    heightPx = 80f,
                    bottomBorderPx = bottomBorder,
                    prevCardBottomPx = 990f,
                    restartStack = false,
                    isKeyguard = false,
                    density = density,
                )
            )
        assertEquals(0f, deep.alpha, 0.001f)
        assertTrue(deep.hidden)
    }

    @Test
    fun staticKeyguardStackShowsTwoPeekingCardsAndHidesOverflow() {
        val impl = OplusNotificationStackingExImpl()
        val cards =
            listOf(
                StaticStackCardInput(yTranslationPx = 100f, heightPx = 90f),
                StaticStackCardInput(yTranslationPx = 200f, heightPx = 90f),
                StaticStackCardInput(yTranslationPx = 300f, heightPx = 90f),
                StaticStackCardInput(yTranslationPx = 400f, heightPx = 90f),
                StaticStackCardInput(yTranslationPx = 500f, heightPx = 90f),
            )
        // Bottom border cuts after card 1 (bottom = 290), leaving room for 2 peeking cards.
        val outputs = impl.evaluateStaticKeyguardStack(cards, bottomBorderPx = 360f, density = 1f)
        assertEquals(5, outputs.size)
        assertEquals(1.0f, outputs[0].scale, 0.001f)
        assertFalse(outputs[0].hidden)
        assertEquals(1.0f, outputs[1].scale, 0.001f)
        assertFalse(outputs[1].hidden)
        // First peeking stacked card: 0.90x, stackedProgress 0.5, visible.
        assertEquals(0.9f, outputs[2].scale, 0.001f)
        assertEquals(0.5f, outputs[2].stackedProgress, 0.001f)
        assertFalse(outputs[2].hidden)
        // Second peeking stacked card: 0.80x, stackedProgress 1.0, visible.
        assertEquals(0.8f, outputs[3].scale, 0.001f)
        assertEquals(1.0f, outputs[3].stackedProgress, 0.001f)
        assertFalse(outputs[3].hidden)
        // Beyond 2 peeking cards: hidden.
        assertTrue(outputs[4].hidden)
    }

    @Test
    fun twoPhaseMaskColorRampsSmoothlyForDarkAndLightSurfaces() {
        val impl = OplusNotificationStackingExImpl()
        assertEquals(0, impl.evaluateMaskColor(0f, isDarkSurface = true))
        val darkHalf = impl.evaluateMaskColor(0.5f, isDarkSurface = true)
        val darkFull = impl.evaluateMaskColor(1.0f, isDarkSurface = true)
        assertEquals(0x0AFFFFFF, darkHalf)
        assertEquals(0x14FFFFFF, darkFull)

        val lightHalf = impl.evaluateMaskColor(0.5f, isDarkSurface = false)
        val lightFull = impl.evaluateMaskColor(1.0f, isDarkSurface = false)
        assertEquals(0x0A000000, lightHalf)
        assertEquals(0x14000000, lightFull)

        // Quarter progress on fast ease-out Bezier should already exceed linear midpoint (>0x05).
        val darkQuarterAlpha = (impl.evaluateMaskColor(0.25f, isDarkSurface = true) ushr 24) and 0xFF
        assertTrue(darkQuarterAlpha in 6..10, "darkQuarterAlpha=$darkQuarterAlpha")
    }
}

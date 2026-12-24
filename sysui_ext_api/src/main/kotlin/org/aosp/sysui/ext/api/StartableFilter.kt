package org.aosp.sysui.ext.api

import javax.inject.Provider

/**
 * Pure, typed SKU policy for filtering a Dagger startable map BEFORE Provider.get() runs.
 * Extracts the good part of OPPO's getCustomSystemUIServices (lazy filtering so filtered-out
 * startables and their dependency subgraphs are never instantiated) without FeatureOption hardcodes.
 */
data class StartableFilterRules(
    /** Equivalent of OPPO config_customMadeSystemUIService: excluded by default unless granted. */
    val conditionalStartables: Set<Class<*>> = emptySet(),
    /** Equivalent of OPPO config_additionalSystemUIServiceComponents: unconditional allowlist override. */
    val additionalAllowlist: Set<Class<*>> = emptySet(),
    /** Feature requirements per class (replaces hardcoded FeatureOption.isOplusAlertSlider()). */
    val featureGates: Map<Class<*>, FeatureFlag<Boolean>> = emptyMap(),
)

interface StartableFilter {
    fun <T : Any> filter(
        startables: Map<Class<*>, Provider<T>>,
        features: FeatureConfig,
    ): Map<Class<*>, Provider<T>>
}

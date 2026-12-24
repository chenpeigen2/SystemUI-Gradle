package org.aosp.sysui.ext.runtime

import java.util.TreeMap
import org.aosp.sysui.ext.api.FeatureConfig
import org.aosp.sysui.ext.api.StartableFilter
import org.aosp.sysui.ext.api.StartableFilterRules
import javax.inject.Provider

/**
 * Default StartableFilter. Truth table equivalent to OPPO getCustomSystemUIServices:
 *   not in conditional -> include; else in additionalAllowlist -> include; else featureGate -> include; else exclude.
 * Sorted by Class.getName() (same deterministic order as AOSP CoreStartable TreeMap).
 */
class DefaultStartableFilter(
    private val rules: StartableFilterRules = StartableFilterRules(),
) : StartableFilter {
    override fun <T : Any> filter(
        startables: Map<Class<*>, Provider<T>>,
        features: FeatureConfig,
    ): Map<Class<*>, Provider<T>> {
        val sorted = TreeMap<Class<*>, Provider<T>>(Comparator.comparing { cls: Class<*> -> cls.name })
        for ((cls, provider) in startables) {
            val include = when {
                cls !in rules.conditionalStartables -> true
                cls in rules.additionalAllowlist -> true
                else -> {
                    val gate = rules.featureGates[cls]
                    gate != null && features.get(gate)
                }
            }
            if (include) sorted[cls] = provider
        }
        return sorted
    }
}

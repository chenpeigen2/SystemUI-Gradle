package org.aosp.sysui.ext.runtime

import org.aosp.sysui.ext.api.FeatureConfig
import org.aosp.sysui.ext.api.FeatureFlag

/** Immutable map-backed FeatureConfig. Also supports wrapping platform Settings/SystemProperties readers. */
class MapFeatureConfig(
    private val values: Map<String, Any> = emptyMap(),
) : FeatureConfig {
    override fun <T : Any> get(flag: FeatureFlag<T>): T {
        val raw = values[flag.name] ?: return flag.defaultValue
        if (flag.type.isInstance(raw)) return flag.type.cast(raw)
        throw IllegalArgumentException(
            "Feature ${flag.name} expects ${flag.type.simpleName} but got ${raw::class.java.simpleName}"
        )
    }

    companion object {
        val EMPTY: FeatureConfig = MapFeatureConfig(emptyMap())

        /** Bridges platform string sources (SystemProperties / Settings.Global) into typed flags at Android boundary. */
        fun fromStringReader(reader: (String) -> String?): FeatureConfig =
            object : FeatureConfig {
                override fun <T : Any> get(flag: FeatureFlag<T>): T {
                    val s = reader(flag.name) ?: return flag.defaultValue
                    val boxed: Any = when {
                        flag.type == Boolean::class.javaObjectType -> s.equals("true", ignoreCase = true) || s == "1"
                        flag.type == Int::class.javaObjectType -> s.toIntOrNull() ?: flag.defaultValue
                        flag.type == String::class.java -> s
                        else -> return flag.defaultValue
                    }
                    return flag.type.cast(boxed)
                }
            }
    }
}

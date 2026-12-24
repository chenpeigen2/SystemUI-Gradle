package org.aosp.sysui.ext.api

/**
 * Typed replacement for OPPO's FeatureOption (5,645-line global static class).
 * A FeatureFlag carries its value Class so lookups never use unchecked casts.
 * Instances are injected by Dagger per component/product configuration, never static global state.
 */
class FeatureFlag<T : Any> private constructor(
    val name: String,
    val type: Class<T>,
    val defaultValue: T,
) {
    override fun toString(): String = "FeatureFlag($name:${type.simpleName})"

    companion object {
        fun boolean(name: String, defaultValue: Boolean = false): FeatureFlag<Boolean> =
            FeatureFlag(name, Boolean::class.javaObjectType, defaultValue)

        fun string(name: String, defaultValue: String = ""): FeatureFlag<String> =
            FeatureFlag(name, String::class.java, defaultValue)

        fun int(name: String, defaultValue: Int = 0): FeatureFlag<Int> =
            FeatureFlag(name, Int::class.javaObjectType, defaultValue)
    }
}

interface FeatureConfig {
    fun <T : Any> get(flag: FeatureFlag<T>): T
}

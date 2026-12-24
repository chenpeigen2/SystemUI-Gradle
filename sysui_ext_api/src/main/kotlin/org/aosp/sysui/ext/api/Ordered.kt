package org.aosp.sysui.ext.api

/**
 * Explicit priority contract for Dagger @IntoSet multibindings (pipeline stages, filters, decorators).
 * Replaces OPPO's implicit Class.getName() lexicographic TreeMap ordering for custom pipelines.
 */
interface Ordered {
    val order: Int

    companion object {
        const val FIRST: Int = Int.MIN_VALUE / 4
        const val DEFAULT: Int = 0
        const val LAST: Int = Int.MAX_VALUE / 4

        fun <T : Ordered> sort(items: Iterable<T>): List<T> = items.sortedBy { it.order }
    }
}

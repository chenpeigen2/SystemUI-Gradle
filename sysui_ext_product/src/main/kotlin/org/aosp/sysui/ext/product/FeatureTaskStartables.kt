package org.aosp.sysui.ext.product

import java.util.concurrent.atomic.AtomicInteger

/** Always-on startup task. */
class BaseFeatureStartable : Runnable {
    override fun run() {}

    companion object {
        val constructions = AtomicInteger(0)
    }

    init {
        constructions.incrementAndGet()
    }
}

/** SKU-gated startup task: instantiated only if filter passes it. */
class SkuFeatureStartable : Runnable {
    override fun run() {}

    companion object {
        val constructions = AtomicInteger(0)
    }

    init {
        constructions.incrementAndGet()
    }
}

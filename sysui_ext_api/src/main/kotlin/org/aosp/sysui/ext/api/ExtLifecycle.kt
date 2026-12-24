package org.aosp.sysui.ext.api

/**
 * Modern lifecycle contract for stateful extension objects (replaces ad-hoc OPPO Ex start/stop fields).
 *
 * Lifecycle is linear: INITIALIZED -> STARTED -> CLOSED.
 *  - start() is idempotent before close; starting after close fails fast (no zombie reactivation).
 *  - close() is idempotent and terminal, releasing coroutine jobs/listeners via registered cleanup hooks.
 */
interface ExtLifecycle : AutoCloseable {
    fun start() {}
    override fun close() {}
}

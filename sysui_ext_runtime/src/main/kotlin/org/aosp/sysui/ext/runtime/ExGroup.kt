package org.aosp.sysui.ext.runtime

import org.aosp.sysui.ext.api.ExtLifecycle

/**
 * Composite lifecycle container for a set of owned resources (coroutine scopes, listeners, child Ex objects).
 *  - start(): starts registered ExtLifecycle items in registration order (idempotent);
 *  - close(): closes all AutoCloseable items in LIFO order, exactly once, isolating individual failures.
 * Never caches instances for cross-owner lookup (unlike DependencyEx); ownership stays explicit.
 */
class ExGroup : AutoCloseable {
    private val lock = Any()
    private val items = LinkedHashSet<AutoCloseable>()
    private var started = false
    private var closed = false

    val isStarted: Boolean
        get() = synchronized(lock) { started }

    fun add(closeable: AutoCloseable): AutoCloseable {
        val runNow: Boolean
        val runStart: Boolean
        synchronized(lock) {
            runNow = closed
            runStart = started && !closed && closeable !in items
            if (!runNow) items.add(closeable)
        }
        if (runNow) {
            closeable.close()
            return closeable
        }
        if (runStart && closeable is ExtLifecycle) closeable.start()
        return closeable
    }

    fun add(onClose: () -> Unit) {
        add(AutoCloseable(onClose))
    }

    fun start() {
        val list: List<AutoCloseable>
        synchronized(lock) {
            check(!closed) { "Cannot start a closed ExGroup" }
            if (started) return
            started = true
            list = items.toList()
        }
        list.filterIsInstance<ExtLifecycle>().forEach { it.start() }
    }

    override fun close() {
        val toClose: List<AutoCloseable>
        synchronized(lock) {
            if (closed) return
            closed = true
            started = false
            toClose = items.toList().asReversed()
            items.clear()
        }
        toClose.forEach { runCatching { it.close() } }
    }
}

package org.aosp.sysui.ext.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.aosp.sysui.ext.api.ExtLifecycle

enum class ExState { INITIALIZED, STARTED, CLOSED }

/**
 * Default thread-safe implementation of ExtLifecycle with an observable StateFlow state and
 * LIFO cleanup hooks. Typical *ExImpl delegates start()/close() to an instance of this class.
 */
class ExtLifecycleController : ExtLifecycle {
    private val lock = Any()
    private val _state = MutableStateFlow(ExState.INITIALIZED)
    private val closeHooks = ArrayList<() -> Unit>()

    val state: StateFlow<ExState> = _state.asStateFlow()

    val currentState: ExState
        get() = _state.value

    override fun start() {
        synchronized(lock) {
            when (currentState) {
                ExState.STARTED -> return
                ExState.CLOSED -> throw IllegalStateException("Cannot start an extension after close()")
                ExState.INITIALIZED -> _state.value = ExState.STARTED
            }
        }
    }

    override fun close() {
        val hooks: List<() -> Unit>
        synchronized(lock) {
            if (currentState == ExState.CLOSED) return
            _state.value = ExState.CLOSED
            hooks = closeHooks.asReversed().toList()
            closeHooks.clear()
        }
        hooks.forEach { it.invoke() }
    }

    /** Registers cleanup executed on close() in reverse registration order (immediately if already closed). */
    fun onClose(action: () -> Unit) {
        val runNow: Boolean
        synchronized(lock) {
            runNow = currentState == ExState.CLOSED
            if (!runNow) closeHooks.add(action)
        }
        if (runNow) action.invoke()
    }

    fun checkActive() {
        check(currentState == ExState.STARTED) {
            "Extension must be STARTED before handling commands (current=$currentState; call start() first)"
        }
    }
}

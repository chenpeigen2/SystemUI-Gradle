package org.aosp.sysui.ext.features.hello.impl

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.aosp.sysui.ext.api.FeatureConfig
import org.aosp.sysui.ext.features.hello.GreetingBus
import org.aosp.sysui.ext.features.hello.HelloEx
import org.aosp.sysui.ext.features.hello.HelloExDispatcher
import org.aosp.sysui.ext.features.hello.HelloFlags
import org.aosp.sysui.ext.runtime.ExGroup
import org.aosp.sysui.ext.runtime.ExState
import org.aosp.sysui.ext.runtime.ExtLifecycleController
import javax.inject.Inject

/**
 * Stateful HelloEx implementation demonstrating the modernized OPPO extension pattern:
 *  - Constructor-injects its own collaborators via Dagger (AOSP host only sees `HelloEx`);
 *  - Subscribes to upstream Flows inside its own CoroutineScope (no AOSP method-body weaving);
 *  - close() cancels coroutine subscriptions and ExGroup deterministically;
 *  - Reads injected FeatureConfig rather than static FeatureOption switches.
 */
class HelloExImpl @Inject constructor(
    private val formatter: HelloFormatter,
    private val features: FeatureConfig,
    private val upstream: GreetingBus,
    @param:HelloExDispatcher private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : HelloEx {
    private val lifecycle = ExtLifecycleController()
    private val disposables = ExGroup()
    private val sequence = AtomicInteger(0)
    private val _greeting = MutableStateFlow("Hello World")

    override val greeting: StateFlow<String> = _greeting.asStateFlow()

    val stateName: String
        get() = lifecycle.currentState.name

    override fun start() {
        if (lifecycle.currentState == ExState.STARTED) return
        lifecycle.start()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        disposables.add { scope.cancel() }
        lifecycle.onClose { disposables.close() }

        scope.launch {
            upstream.commands.collect { command ->
                applyCommand(command)
            }
        }
    }

    override fun submit(command: String) {
        lifecycle.checkActive()
        applyCommand(command)
    }

    private fun applyCommand(command: String) {
        val seq = sequence.incrementAndGet()
        val name = if (command.isBlank()) "World" else command
        _greeting.value = formatter.format(
            userName = name,
            shout = features.get(HelloFlags.SHOUT),
            sequence = seq,
        )
    }

    override fun close() {
        lifecycle.close()
    }
}

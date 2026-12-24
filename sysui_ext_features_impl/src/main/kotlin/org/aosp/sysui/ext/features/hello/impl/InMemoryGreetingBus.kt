package org.aosp.sysui.ext.features.hello.impl

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.aosp.sysui.ext.features.hello.GreetingBus
import javax.inject.Inject

/** In-memory GreetingBus used until real AOSP interactor adapters are supplied by product configuration. */
class InMemoryGreetingBus @Inject constructor() : GreetingBus {
    private val _commands = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val commands: SharedFlow<String> = _commands.asSharedFlow()

    override fun emit(command: String): Boolean = _commands.tryEmit(command)
}

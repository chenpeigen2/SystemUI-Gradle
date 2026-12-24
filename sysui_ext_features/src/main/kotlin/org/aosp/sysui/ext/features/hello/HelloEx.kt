package org.aosp.sysui.ext.features.hello

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.aosp.sysui.ext.api.ExtLifecycle
import org.aosp.sysui.ext.api.FeatureFlag

/**
 * Reference `Ex` contract (domain example, iterate by adding more feature interfaces in sibling domain packages).
 *  - Command in (`submit`), reactive `StateFlow` out (`greeting`) — works for Compose AND classic Views;
 *  - default `EMPTY` preserves native AOSP behavior without Dagger or static service locators;
 *  - lifecycle via `start()` / `close()`.
 */
interface HelloEx : ExtLifecycle {
    val greeting: StateFlow<String>

    /** Delivers a command to the extension. Default ignores it (AOSP native behavior). */
    fun submit(command: String) {}

    companion object {
        @JvmField
        val EMPTY: HelloEx = object : HelloEx {
            override val greeting: StateFlow<String> =
                MutableStateFlow("Hello World").asStateFlow()
        }
    }
}

/** Upstream event/state port (in SystemUI features this would adapt ShadeInteractor/StatusBar Interactor StateFlows). */
interface GreetingBus {
    val commands: SharedFlow<String>
    fun emit(command: String): Boolean
}

@javax.inject.Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD)
annotation class HelloExDispatcher

object HelloFlags {
    val SHOUT: FeatureFlag<Boolean> = FeatureFlag.boolean("sysui.ext.hello.shout", false)
    val VENDOR_STARTABLE: FeatureFlag<Boolean> =
        FeatureFlag.boolean("sysui.ext.hello.vendor_startable", false)
}

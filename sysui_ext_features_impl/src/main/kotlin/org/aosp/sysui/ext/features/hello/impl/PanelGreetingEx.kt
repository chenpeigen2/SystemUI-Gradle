package org.aosp.sysui.ext.features.hello.impl

import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import org.aosp.sysui.ext.api.ExtLifecycle
import org.aosp.sysui.ext.runtime.ExtLifecycleController

/**
 * Companion-style per-host extension object using Dagger @AssistedInject.
 * Replaces OPPO BaseBinder / makeEx() / setBase(Any?) without untyped containers or service locators:
 *  - @Assisted parameter is strongly typed (host tag / narrow host interface);
 *  - other collaborators are injected by Dagger;
 *  - AOSP host injects `Factory`, owns each created instance and calls start()/close().
 */
class PanelGreetingEx @AssistedInject constructor(
    private val formatter: HelloFormatter,
    @Assisted val hostTag: String,
) : ExtLifecycle {
    private val lifecycle = ExtLifecycleController()

    override fun start() = lifecycle.start()

    override fun close() = lifecycle.close()

    fun describe(): String {
        lifecycle.checkActive()
        return formatter.format(hostTag, shout = false, sequence = 0) + " @host=$hostTag"
    }

    @AssistedFactory
    interface Factory {
        fun create(hostTag: String): PanelGreetingEx
    }
}

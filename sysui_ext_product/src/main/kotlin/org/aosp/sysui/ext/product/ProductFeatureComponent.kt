package org.aosp.sysui.ext.product

import dagger.Component
import org.aosp.sysui.ext.features.hello.impl.PanelGreetingEx
import org.aosp.sysui.ext.features.hello.GreetingBus
import org.aosp.sysui.ext.features.hello.HelloEx
import org.aosp.sysui.ext.api.FeatureConfig
import org.aosp.sysui.ext.api.StartableFilter
import javax.inject.Provider
import javax.inject.Singleton

/** Pure JVM composition root for desktop verification, unit tests and iterative feature development. */
@Singleton
@Component(modules = [HelloFeatureModule::class])
interface ProductFeatureComponent {
    fun host(): HelloHost
    fun helloEx(): HelloEx
    fun bus(): GreetingBus
    fun featureConfig(): FeatureConfig
    fun startableFilter(): StartableFilter
    fun startableMap(): Map<Class<*>, Provider<Runnable>>
    fun panelGreetingFactory(): PanelGreetingEx.Factory
}

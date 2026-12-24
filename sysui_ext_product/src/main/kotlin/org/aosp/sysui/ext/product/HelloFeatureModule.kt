package org.aosp.sysui.ext.product

import dagger.Binds
import dagger.Module
import dagger.Provides
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.aosp.sysui.ext.api.FeatureConfig
import org.aosp.sysui.ext.api.StartableFilter
import org.aosp.sysui.ext.api.StartableFilterRules
import org.aosp.sysui.ext.features.hello.GreetingBus
import org.aosp.sysui.ext.features.hello.HelloEx
import org.aosp.sysui.ext.features.hello.HelloExDispatcher
import org.aosp.sysui.ext.features.hello.HelloFlags
import org.aosp.sysui.ext.features.hello.impl.HelloExImpl
import org.aosp.sysui.ext.features.hello.impl.InMemoryGreetingBus
import org.aosp.sysui.ext.runtime.DefaultStartableFilter
import org.aosp.sysui.ext.runtime.MapFeatureConfig
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Product composition module — the composition root is the ONLY place that references `Impl` classes.
 * AOSP classes and host classes only import the `*Ex` contracts.
 */
@Module
abstract class HelloFeatureModule {
    @Binds
    @Singleton
    abstract fun bindHelloEx(impl: HelloExImpl): HelloEx

    @Binds
    @Singleton
    abstract fun bindGreetingBus(impl: InMemoryGreetingBus): GreetingBus

    companion object {
        @Provides
        @Singleton
        fun provideFeatureConfig(): FeatureConfig =
            MapFeatureConfig(mapOf(HelloFlags.SHOUT.name to true))

        @Provides
        @HelloExDispatcher
        fun provideDispatcher(): CoroutineDispatcher = Dispatchers.Default

        @Provides
        fun provideStartableFilter(): StartableFilter =
            DefaultStartableFilter(
                StartableFilterRules(
                    conditionalStartables = setOf(SkuFeatureStartable::class.java),
                    featureGates = mapOf(
                        SkuFeatureStartable::class.java to HelloFlags.VENDOR_STARTABLE,
                    ),
                )
            )

        @Provides
        fun provideStartablesMap(): Map<Class<*>, Provider<Runnable>> =
            mapOf(
                BaseFeatureStartable::class.java to Provider { BaseFeatureStartable() },
                SkuFeatureStartable::class.java to Provider { SkuFeatureStartable() },
            )
    }
}

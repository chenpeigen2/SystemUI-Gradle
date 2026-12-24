package org.aosp.sysui.ext.bridge

import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import dagger.Module
import dagger.Provides
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.aosp.sysui.ext.api.FeatureConfig
import org.aosp.sysui.ext.features.hello.GreetingBus
import org.aosp.sysui.ext.features.hello.HelloEx
import org.aosp.sysui.ext.features.hello.HelloExDispatcher
import org.aosp.sysui.ext.features.hello.HelloFlags
import org.aosp.sysui.ext.features.hello.impl.HelloExImpl
import org.aosp.sysui.ext.features.hello.impl.InMemoryGreetingBus
import org.aosp.sysui.ext.runtime.MapFeatureConfig

/**
 * AOSP Dagger bridge module for HelloEx.
 * Proves that pure-JVM ExImpl modules plug into AOSP @SysUISingleton Dagger scope and CoreStartable map.
 */
@Module
object HelloExAospBridgeModule {
    @Provides
    @SysUISingleton
    fun provideHelloEx(impl: HelloExImpl): HelloEx = impl

    @Provides
    @SysUISingleton
    fun provideGreetingBus(impl: InMemoryGreetingBus): GreetingBus = impl

    @Provides
    fun provideFeatureConfig(): FeatureConfig =
        MapFeatureConfig(mapOf(HelloFlags.SHOUT.name to false))

    @Provides
    @HelloExDispatcher
    fun provideHelloDispatcher(): CoroutineDispatcher = Dispatchers.Default

    @Provides
    @IntoMap
    @ClassKey(HelloWorldCoreStartable::class)
    fun provideHelloWorldStartable(startable: HelloWorldCoreStartable): CoreStartable = startable
}

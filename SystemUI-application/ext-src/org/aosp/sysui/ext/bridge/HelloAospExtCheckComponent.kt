package org.aosp.sysui.ext.bridge

import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import dagger.Component
import org.aosp.sysui.ext.features.hello.HelloEx
import javax.inject.Provider

/**
 * Standalone @SysUISingleton component compiled by :SystemUI-application's real KSP Dagger pipeline.
 * Exposes the same CoreStartable map type as AOSP SysUIComponent.getStartables() so we can verify
 * @IntoMap/@ClassKey integration on real AOSP CoreStartable without touching AOSP mirror files.
 */
@SysUISingleton
@Component(modules = [HelloExAospBridgeModule::class])
interface HelloAospExtCheckComponent {
    fun helloEx(): HelloEx

    fun startables(): Map<Class<*>, Provider<CoreStartable>>
}

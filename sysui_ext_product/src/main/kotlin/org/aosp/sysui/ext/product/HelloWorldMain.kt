package org.aosp.sysui.ext.product

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.aosp.sysui.ext.api.StartableFilterRules
import org.aosp.sysui.ext.features.hello.HelloEx
import org.aosp.sysui.ext.features.hello.HelloFlags
import org.aosp.sysui.ext.features.hello.impl.PanelGreetingEx
import org.aosp.sysui.ext.runtime.DefaultStartableFilter
import org.aosp.sysui.ext.runtime.MapFeatureConfig

/**
 * Runnable Hello World smoke verifier for the iterative SysUI Ext architecture.
 *   ./gradlew :sysui_ext_product:run
 */
fun main() = runBlocking {
    println("=== SysUI Ext Hello World (modernized OPPO pattern, zero DependencyEx) ===")

    val empty = HelloEx.EMPTY
    empty.start()
    empty.submit("ignored")
    check(empty.greeting.value == "Hello World")
    println("[1] Native default (HelloEx.EMPTY) : ${empty.greeting.value}")
    empty.close()

    val component = DaggerProductFeatureComponent.create()
    check(component.helloEx() === component.helloEx()) { "Scoped singleton expected" }
    val host = component.host()
    host.onCreate()

    host.onButtonClick("SystemUI")
    val direct = host.renderText()
    check(direct.contains("OPPO-MODERNIZED EX") && direct.endsWith("#1")) { "Unexpected: $direct" }
    println("[2] Command via @Inject HelloEx   : $direct")

    check(component.bus().emit("Compose"))
    val fromFlow = withTimeout(3_000L) {
        component.helloEx().greeting.first { v: String -> v.endsWith("#2") }
    }
    check(fromFlow.contains("COMPOSE")) { "Upstream flow mismatch: $fromFlow" }
    println("[3] Upstream Flow subscription   : $fromFlow")

    // Assisted per-host companion extension instances (no Any?, no static lookup).
    val factory: PanelGreetingEx.Factory = component.panelGreetingFactory()
    val pa = factory.create("PanelA").apply { start() }
    val pb = factory.create("PanelB").apply { start() }
    check(pa.describe().contains("@host=PanelA") && pb.describe().contains("@host=PanelB"))
    pa.close()
    pb.close()
    println("[4] Assisted per-host companion   : panel instances isolated, closed cleanly")

    val filter = DefaultStartableFilter(
        StartableFilterRules(
            conditionalStartables = setOf(SkuFeatureStartable::class.java),
            featureGates = mapOf(SkuFeatureStartable::class.java to HelloFlags.VENDOR_STARTABLE),
        )
    )
    BaseFeatureStartable.constructions.set(0)
    SkuFeatureStartable.constructions.set(0)
    val offMap = filter.filter(component.startableMap(), MapFeatureConfig(emptyMap()))
    offMap.forEach { (_, p) -> p.get().run() }
    check(offMap.size == 1 && SkuFeatureStartable.constructions.get() == 0)
    val onMap = filter.filter(component.startableMap(), MapFeatureConfig(mapOf(HelloFlags.VENDOR_STARTABLE.name to true)))
    onMap.forEach { (_, p) -> p.get().run() }
    check(onMap.size == 2 && SkuFeatureStartable.constructions.get() == 1)
    println("[5] Lazy SKU startable filter     : flag=false instantiated=0; flag=true instantiated=1")

    val beforeClose = host.renderText()
    host.onDestroy()
    check(runCatching { component.helloEx().submit("AfterClose") }.isFailure)
    check(host.renderText() == beforeClose)
    println("[6] Lifecycle close() verified    : greeting frozen, post-close command rejected")

    println("ALL HELLO WORLD CHECKS PASSED")
}

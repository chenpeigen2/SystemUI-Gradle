package org.aosp.sysui.ext.product

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.aosp.sysui.ext.api.FeatureConfig
import org.aosp.sysui.ext.api.Ordered
import org.aosp.sysui.ext.api.StartableFilterRules
import org.aosp.sysui.ext.features.hello.HelloEx
import org.aosp.sysui.ext.features.hello.HelloFlags
import org.aosp.sysui.ext.features.hello.impl.HelloExImpl
import org.aosp.sysui.ext.features.hello.impl.HelloFormatter
import org.aosp.sysui.ext.features.hello.impl.InMemoryGreetingBus
import org.aosp.sysui.ext.runtime.DefaultStartableFilter
import org.aosp.sysui.ext.runtime.ExGroup
import org.aosp.sysui.ext.runtime.ExState
import org.aosp.sysui.ext.runtime.ExtLifecycleController
import org.aosp.sysui.ext.runtime.MapFeatureConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Provider

class HelloExFrameworkTest {
    private fun newImpl(
        shout: Boolean = false,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined,
    ): Triple<HelloExImpl, InMemoryGreetingBus, FeatureConfig> {
        val bus = InMemoryGreetingBus()
        val cfg = MapFeatureConfig(mapOf(HelloFlags.SHOUT.name to shout))
        return Triple(HelloExImpl(HelloFormatter(), cfg, bus, dispatcher), bus, cfg)
    }

    @Test
    fun defaultEmptyPreservesNativeBehavior() {
        val ex = HelloEx.EMPTY
        ex.start()
        ex.submit("Anything")
        assertEquals("Hello World", ex.greeting.value)
        ex.close()
        ex.close()
    }

    @Test
    fun daggerBindsSingletonInComponentAndHostOnlySeesInterface() {
        val c = DaggerProductFeatureComponent.create()
        assertSame(c.helloEx(), c.helloEx())
        val host = c.host()
        assertEquals("Hello World", host.renderText())
        host.onCreate()
        host.onButtonClick("Alpha")
        assertTrue(host.renderText().contains("#1"))
        host.onButtonClick("Beta")
        assertTrue(host.renderText().contains("#2"))
        host.onDestroy()
    }

    @Test
    fun startRequiredBeforeSubmitAndCloseIsTerminal() {
        val (ex, _, _) = newImpl()
        assertFailsWith<IllegalStateException> { ex.submit("Early") }
        ex.start()
        ex.start()
        ex.close()
        assertFailsWith<IllegalStateException> { ex.submit("AfterClose") }
        assertFailsWith<IllegalStateException> { ex.start() }
    }

    @Test
    fun featureConfigControlsShoutWithoutIfIsOplusLogic() {
        val (off, _, _) = newImpl(shout = false)
        off.start()
        off.submit("User")
        assertTrue(off.greeting.value.startsWith("Hello, User!"))

        val (on, _, _) = newImpl(shout = true)
        on.start()
        on.submit("User")
        assertTrue(on.greeting.value.startsWith("HELLO, USER!"))
    }

    @Test
    fun upstreamFlowSubscriptionIsReactiveAndStopsOnClose() = runBlocking {
        val (ex, bus, _) = newImpl(dispatcher = Dispatchers.Unconfined)
        ex.start()
        assertTrue(bus.emit("FlowPush"))
        val value = withTimeout(2_000L) { ex.greeting.first { v: String -> v.contains("#1") } }
        assertTrue(value.contains("FlowPush"))
        ex.close()

        assertTrue(bus.emit("AfterClosePush"))
        assertTrue(ex.greeting.value.contains("FlowPush"), "Closed extension must not react to bus emissions")
    }

    @Test
    fun separateInstancesDoNotShareSequenceState() {
        val (a, _, _) = newImpl()
        val (b, _, _) = newImpl()
        a.start()
        b.start()
        a.submit("A")
        assertTrue(a.greeting.value.endsWith("#1"))
        assertEquals("Hello World", b.greeting.value)
        assertNotSame(a, b)
    }

    @Test
    fun lifecycleControllerRunsCloseHooksInLifoOrder() {
        val c = ExtLifecycleController()
        val order = mutableListOf<Int>()
        c.onClose { order.add(1) }
        c.onClose { order.add(2) }
        c.onClose { order.add(3) }
        c.start()
        assertEquals(ExState.STARTED, c.currentState)
        c.close()
        assertEquals(listOf(3, 2, 1), order)
        c.onClose { order.add(4) }
        assertEquals(listOf(3, 2, 1, 4), order)
    }

    @Test
    fun exGroupStartsInOrderAndClosesAllInLifoEvenOnException() {
        val group = ExGroup()
        val events = mutableListOf<String>()
        group.add { events.add("close-1") }
        group.add(AutoCloseable {
            events.add("close-throw")
            throw RuntimeException("boom")
        })
        group.start()
        group.close()
        assertFalse(group.isStarted)
        assertEquals(listOf("close-throw", "close-1"), events)
    }

    @Test
    fun featureConfigTypeCheckedAndStringReader() {
        val cfg = MapFeatureConfig(mapOf(HelloFlags.SHOUT.name to true))
        assertTrue(cfg.get(HelloFlags.SHOUT))
        assertEquals("fallback", cfg.get(org.aosp.sysui.ext.api.FeatureFlag.string("missing.flag", "fallback")))

        val sysProps = mapOf("a" to "1", HelloFlags.VENDOR_STARTABLE.name to "true")
        val fromReader = MapFeatureConfig.fromStringReader { sysProps[it] }
        assertEquals(1, fromReader.get(org.aosp.sysui.ext.api.FeatureFlag.int("a", 0)))
        assertTrue(fromReader.get(HelloFlags.VENDOR_STARTABLE))
    }

    @Test
    fun startableFilterMatchesAllBranchesAndIsLazy() {
        BaseFeatureStartable.constructions.set(0)
        SkuFeatureStartable.constructions.set(0)
        val map = mapOf<Class<*>, Provider<Runnable>>(
            SkuFeatureStartable::class.java to Provider { SkuFeatureStartable() },
            BaseFeatureStartable::class.java to Provider { BaseFeatureStartable() },
        )
        val filter = DefaultStartableFilter(
            StartableFilterRules(
                conditionalStartables = setOf(SkuFeatureStartable::class.java),
                featureGates = mapOf(SkuFeatureStartable::class.java to HelloFlags.VENDOR_STARTABLE),
            )
        )
        val filtered = filter.filter(map, MapFeatureConfig(emptyMap()))
        assertEquals(listOf(BaseFeatureStartable::class.java), filtered.keys.toList())
        filtered.values.forEach { it.get() }
        assertEquals(0, SkuFeatureStartable.constructions.get())

        val withAllowlist = DefaultStartableFilter(
            StartableFilterRules(
                conditionalStartables = setOf(SkuFeatureStartable::class.java),
                additionalAllowlist = setOf(SkuFeatureStartable::class.java),
                featureGates = mapOf(SkuFeatureStartable::class.java to HelloFlags.VENDOR_STARTABLE),
            )
        )
        assertEquals(2, withAllowlist.filter(map, MapFeatureConfig(emptyMap())).size)
        assertEquals(2, filter.filter(map, MapFeatureConfig(mapOf(HelloFlags.VENDOR_STARTABLE.name to true))).size)
    }

    @Test
    fun assistedFactoryCreatesIndependentTypedHostInstances() {
        val c = DaggerProductFeatureComponent.create()
        val factory = c.panelGreetingFactory()
        val a = factory.create("panel-A").apply { start() }
        val b = factory.create("panel-B").apply { start() }
        assertNotSame(a, b)
        assertTrue(a.describe().endsWith("@host=panel-A"))
        assertTrue(b.describe().endsWith("@host=panel-B"))
        a.close()
        b.close()
    }

    @Test
    fun orderedMultibindingHelperSortsByPriority() {
        data class Stage(override val order: Int, val tag: String) : Ordered
        val input = listOf(Stage(20, "b"), Stage(Ordered.FIRST, "first"), Stage(10, "a"), Stage(Ordered.LAST, "last"))
        assertEquals(listOf("first", "a", "b", "last"), Ordered.sort(input).map { it.tag })
    }
}

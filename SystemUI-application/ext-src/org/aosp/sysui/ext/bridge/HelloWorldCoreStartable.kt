package org.aosp.sysui.ext.bridge

import com.android.systemui.CoreStartable
import java.io.PrintWriter
import org.aosp.sysui.ext.features.hello.HelloEx
import javax.inject.Inject

/**
 * Real AOSP CoreStartable adapter demonstrating constructor injection of an Ex into AOSP's startup map.
 *
 * NOT installed into ReferenceSysUIComponent by default so a Hello World demo never runs on a production boot.
 * Production activation is a single module entry + CONV_ADD block (see docs/architecture guide).
 */
class HelloWorldCoreStartable @Inject constructor(
    private val helloEx: HelloEx,
) : CoreStartable {
    override fun start() {
        helloEx.start()
    }

    override fun onBootCompleted() {
        helloEx.submit("BootCompletedUser")
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.println("HelloWorldCoreStartable: greeting=${helloEx.greeting.value}")
    }
}

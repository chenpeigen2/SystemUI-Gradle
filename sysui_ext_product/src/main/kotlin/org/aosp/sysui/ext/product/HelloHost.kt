package org.aosp.sysui.ext.product

import org.aosp.sysui.ext.features.hello.HelloEx
import javax.inject.Inject

/** Host class reference: sees ONLY the narrow `HelloEx` contract, never implementation classes. */
class HelloHost @Inject constructor(
    private val helloEx: HelloEx,
) {
    fun onCreate() = helloEx.start()

    fun onButtonClick(userInput: String) = helloEx.submit(userInput)

    fun renderText(): String = helloEx.greeting.value

    fun onDestroy() = helloEx.close()
}

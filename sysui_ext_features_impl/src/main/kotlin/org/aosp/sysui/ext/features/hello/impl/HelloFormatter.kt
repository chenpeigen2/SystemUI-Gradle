package org.aosp.sysui.ext.features.hello.impl

import javax.inject.Inject

/** Collaborator constructor-injected by Dagger into HelloExImpl (never exposed to the AOSP host). */
class HelloFormatter @Inject constructor() {
    fun format(userName: String, shout: Boolean, sequence: Int): String {
        val base = "Hello, $userName! (OPPO-modernized Ex)"
        val styled = if (shout) base.uppercase() else base
        return "$styled #$sequence"
    }
}

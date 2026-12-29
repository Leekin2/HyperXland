package io.github.leekin2.xhyperisland.xposed.islanddispatch.core

import io.github.libxposed.api.XposedModule

internal object IslandDispatchState {
    @Volatile
    var registered: Boolean = false

    @Volatile
    var module: XposedModule? = null
}

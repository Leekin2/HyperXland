package io.github.leekin2.xhyperisland.xposed.renderer

import io.github.leekin2.xhyperisland.xposed.template.core.models.IslandViewModel

data class RendererContext(
    val vm: IslandViewModel,
    val payload: RendererPayload = EmptyRendererPayload,
)

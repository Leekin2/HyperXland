package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry

import android.view.View
import android.widget.TextView
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.lifecycle.IslandStateResolver
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.model.IslandType
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.corner.CornerOutlineOverrides

/**
 * The parts of the islands that are on screen now. A look that is switched on while an island is shown needs
 * them: HyperOS colors a text or a symbol again only when it changes.
 */
internal object ShownIslandAreas {
    /** The island itself and the copy that is moved during animations. */
    private const val ISLAND_CLASS_PREFIX = "miui.systemui.dynamicisland.window.content.DynamicIslandContent"
    private const val MEDIA_CARD_PREFIX = "com.android.systemui.statusbar.notification.mediaisland."

    fun islands(): Sequence<View> =
        CornerOutlineOverrides.islandViews().filter { it.javaClass.name.startsWith(ISLAND_CLASS_PREFIX) }

    /** The closed islands, big and small. */
    fun closed(): Sequence<View> = parts(IslandType.BIG) + parts(IslandType.SMALL)

    fun closedTexts(): Sequence<TextView> = closed().flatMap(::textsIn)

    /** A card is filled before it is opened. The media card follows options of its own. */
    fun cards(): Sequence<View> = parts(IslandType.EXPAND).filterNot { card ->
        CornerOutlineOverrides.descendants(card).any { it.javaClass.name.startsWith(MEDIA_CARD_PREFIX) }
    }

    fun textsIn(view: View): Sequence<TextView> = CornerOutlineOverrides.descendants(view).filterIsInstance<TextView>()

    private fun parts(type: IslandType): Sequence<View> = islands().mapNotNull {
        IslandStateResolver.concreteView(it, type) ?: IslandStateResolver.movingView(it, type)
    }
}

package io.github.leekin2.xhyperisland.compose.component

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.group
import java.util.concurrent.ConcurrentHashMap
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.toImageVector

private val symbolVectors = ConcurrentHashMap<VariableSymbol, ImageVector>()

/** Arrows that must point the other way in right-to-left languages. */
private val directionalSymbols by lazy {
    with(MiuixIcons.Symbol) { setOf(Back, Next, ChevronBackward, ChevronForward) }
}

// Reuse the static vector for components that accept ImageVector across recompositions.
internal val VariableSymbol.imageVector: ImageVector
    get() = symbolVectors.computeIfAbsent(this) {
        val vector = it.toImageVector()
        if (it in directionalSymbols) vector.autoMirrored() else vector
    }

private fun ImageVector.autoMirrored(): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = defaultWidth,
    defaultHeight = defaultHeight,
    viewportWidth = viewportWidth,
    viewportHeight = viewportHeight,
    tintColor = tintColor,
    tintBlendMode = tintBlendMode,
    autoMirror = true,
).apply { addNodes(root) }.build()

private fun ImageVector.Builder.addNodes(source: VectorGroup) {
    source.forEach { node ->
        when (node) {
            is VectorGroup -> group(
                name = node.name,
                rotate = node.rotation,
                pivotX = node.pivotX,
                pivotY = node.pivotY,
                scaleX = node.scaleX,
                scaleY = node.scaleY,
                translationX = node.translationX,
                translationY = node.translationY,
                clipPathData = node.clipPathData,
            ) { addNodes(node) }
            is VectorPath -> addPath(
                pathData = node.pathData,
                pathFillType = node.pathFillType,
                name = node.name,
                fill = node.fill,
                fillAlpha = node.fillAlpha,
                stroke = node.stroke,
                strokeAlpha = node.strokeAlpha,
                strokeLineWidth = node.strokeLineWidth,
                strokeLineCap = node.strokeLineCap,
                strokeLineJoin = node.strokeLineJoin,
                strokeLineMiter = node.strokeLineMiter,
                trimPathStart = node.trimPathStart,
                trimPathEnd = node.trimPathEnd,
                trimPathOffset = node.trimPathOffset,
            )
        }
    }
}

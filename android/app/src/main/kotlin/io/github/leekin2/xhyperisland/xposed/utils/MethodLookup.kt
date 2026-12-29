package io.github.leekin2.xhyperisland.xposed.utils

import java.lang.reflect.Method

/**
 * Finds a method by its source name. HyperOS 4 ships some System UI methods with an R8 suffix, for
 * example `getViewRootImpl$1` or `getScreenWidth$1`; the exact name wins when both forms exist.
 */
internal fun Array<Method>.firstNamed(name: String, parameterCount: Int): Method? {
    val candidates = filter { it.parameterCount == parameterCount && it.name.substringBefore('$') == name }
    return candidates.firstOrNull { it.name == name } ?: candidates.firstOrNull()
}

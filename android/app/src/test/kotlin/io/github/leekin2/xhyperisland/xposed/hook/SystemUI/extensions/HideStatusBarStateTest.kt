package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HideStatusBarStateTest {

    private class Node(val name: String) {
        var parent: Node? = null
        val children = mutableListOf<Node>()
        fun add(child: Node): Node {
            child.parent = this
            children += child
            return child
        }
    }

    @Test
    fun recursivelySkipsPrivacyAncestorsAtArbitraryDepthAndHidesSiblings() {
        val root = Node("statusBatteryContainer")
        val battery = root.add(Node("battery"))
        val midWrapper = root.add(Node("midWrapper"))
        val statusIcon = midWrapper.add(Node("statusIcon"))
        val innerWrapper = midWrapper.add(Node("innerWrapper"))
        val privacyDot = innerWrapper.add(Node("homePrivacyContainer"))
        val extraBadge = innerWrapper.add(Node("extraBadge"))

        val (toHide, toWatch) = HideStatusBarHook.planSubtreeHiding(
            root = root,
            protected = listOf(privacyDot),
            parentOf = { it.parent },
            childrenOf = { it.children },
        )

        assertEquals(listOf(battery, statusIcon, extraBadge), toHide)
        assertEquals(listOf(root, midWrapper, innerWrapper), toWatch)
        assertFalse(privacyDot in toHide)
        assertFalse(root in toHide)
        assertFalse(midWrapper in toHide)
        assertFalse(innerWrapper in toHide)
    }

    @Test
    fun hidesEntireSubtreeWhenNoProtectedDescendantExists() {
        val left = Node("statusBarLeftContainer")
        left.add(Node("clock"))
        left.add(Node("notifIcons"))

        val (toHide, toWatch) = HideStatusBarHook.planSubtreeHiding(
            root = left,
            protected = listOf(Node("unrelatedPrivacy")),
            parentOf = { it.parent },
            childrenOf = { it.children },
        )

        assertEquals(listOf(left), toHide)
        assertTrue(toWatch.isEmpty())
    }
}

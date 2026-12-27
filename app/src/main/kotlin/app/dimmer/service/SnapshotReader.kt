package app.dimmer.service

import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot

/** One element as Android reports it. Every call may have to ask the other app, so each is used once. */
internal interface UiNode {
    /** The full name, such as "com.instagram.android:id/clips_tab". */
    val resourceName: String?
    val className: String?
    val label: String?
    /** The user types here. */
    val editable: Boolean
    val bounds: Bounds
    val visible: Boolean
    val selected: Boolean
    val scrollable: Boolean
    val clickable: Boolean
    val childCount: Int
    /** Null when it has gone since [childCount] was read. */
    fun child(index: Int): UiNode?
    /** Asks the app again for everything but the children. False when the element is gone. */
    fun refresh(): Boolean = false
}

/** What was read of a window. The snapshot is complete if the reader got to the end of the page. */
internal class Reading(
    val snapshot: ScreenSnapshot,
    /** The app counted elements that it then didn't have. What isn't in the snapshot may be there. */
    val hasGaps: Boolean = false,
    /** Read from the app itself, not from what Android remembers of it. */
    val fresh: Boolean = false,
    /** What can be pressed and what makes the page this page, to find it again without a search. */
    val kept: List<UiNode> = emptyList(),
)

/**
 * Copies the screen level by level, so a long list can't use up the time before the tabs below it are reached.
 * It never asks for text, and leaves out the label of anything the user types in.
 */
internal class SnapshotReader(
    private val now: () -> Long,
    /** Only against a page that never ends. Real ones have a few hundred elements and up to about 40 levels. */
    private val maxNodes: Int = 3_000,
    private val maxLevels: Int = 200,
    /** An app that is slow to answer must not hold up the reader for good. */
    private val maxMillis: Long = 5_000,
) {
    /**
     * Reads a window that is in front. If its top element says it is invisible, Android's remembered copy is out of
     * date, so it is asked once more. [top] gives that element, without using the copy when told so.
     * When it is still invisible the snapshot is incomplete, because nothing was learned.
     */
    fun readWindow(
        fresh: Boolean,
        top: (fresh: Boolean) -> UiNode?,
        packageName: String,
        appVersion: String?,
        window: Bounds,
        windowClass: String? = null,
        keepGoing: () -> Boolean = { true },
    ): Reading? {
        // The call that is running can't be stopped, but no other starts after this.
        val stopAt = now() + maxMillis
        val first = top(fresh) ?: return null
        val root = if (fresh || first.visible || now() >= stopAt || !keepGoing()) first else top(true) ?: return null
        return read(root, packageName, appVersion, window, windowClass, keepGoing, stopAt, fresh || root !== first)
    }

    fun read(
        root: UiNode,
        packageName: String,
        appVersion: String?,
        window: Bounds,
        windowClass: String? = null,
        keepGoing: () -> Boolean = { true },
        stopAt: Long = now() + maxMillis,
        fresh: Boolean = false,
    ): Reading {
        /** Missing elements count as well, because asking for them takes as long. */
        var asked = 1
        val top = Copy(root)
        val kept = mutableListOf<UiNode>()
        var complete = top.node.visible
        var hasGaps = false
        var level = listOf(top)
        var depth = 1
        copying@ while (level.isNotEmpty()) {
            val next = mutableListOf<Copy>()
            for (parent in level) {
                // What is inside something invisible isn't on screen either.
                val children = if (parent.node.visible) parent.source.childCount else 0
                if (children > 0 && depth == maxLevels) {
                    complete = false
                    continue
                }
                for (index in 0 until children) {
                    if (asked == maxNodes || now() >= stopAt || !keepGoing()) {
                        complete = false
                        break@copying
                    }
                    asked++
                    var child = parent.source.child(index)
                    if (child == null) {
                        if (now() >= stopAt || !keepGoing()) {
                            complete = false
                            break@copying
                        }
                        // It can be gone for a moment while the page changes.
                        child = parent.source.child(index)
                    }
                    if (child == null) {
                        hasGaps = true
                        // Rules can ask for the first tab, so the ones after it keep their places.
                        parent.children += null
                        continue
                    }
                    val copy = Copy(child)
                    parent.children += copy
                    next += copy
                    if (copy.node.clickable || copy.node.bounds.fillsMostOf(window)) kept += child
                }
            }
            level = next
            depth++
        }
        return Reading(ScreenSnapshot(packageName, appVersion, window, complete, top.build(), windowClass, hasGaps), hasGaps, fresh, kept)
    }

    private class Copy(val source: UiNode) {
        val node = ScreenNode(
            viewId = source.resourceName?.substringAfter(":id/"),
            className = source.className,
            label = if (source.editable) null else source.label?.cut(),
            bounds = source.bounds,
            visible = source.visible,
            selected = source.selected,
            scrollable = source.scrollable,
            clickable = source.clickable,
        )
        /** Null for one that is missing. */
        val children = mutableListOf<Copy?>()

        fun build(): ScreenNode = if (children.isEmpty()) node else node.copy(children = children.map { it?.build() ?: MISSING })
    }

    private companion object {
        val MISSING = ScreenNode(visible = false)
    }
}

/** Rules match how a label starts. The rest could be someone's post. */
internal fun String.cut(): String = take(80)

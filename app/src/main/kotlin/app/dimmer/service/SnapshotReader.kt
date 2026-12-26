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
}

/**
 * Copies the screen level by level, so a long list can't use up the limit before the tabs below it are reached.
 * It never asks for text, and leaves out the label of anything the user types in.
 */
internal class SnapshotReader(
    private val now: () -> Long,
    private val maxNodes: Int = 600,
    private val maxLevels: Int = 60,
    /** An app that doesn't answer at all must not hold up the reader for good. */
    private val maxMillis: Long = 5_000,
    private val partEvery: Long = 400,
) {
    /**
     * Reads a window that is in front. If its top element says it is invisible, Android's remembered copy is out of
     * date, so it is asked once more. [top] gives that element, without using the copy when told so.
     * When it is still invisible the snapshot is incomplete, because nothing was learned.
     *
     * With a slow app this can take seconds. [onPart] gets what has been read so far now and then.
     */
    fun readWindow(
        fresh: Boolean,
        top: (fresh: Boolean) -> UiNode?,
        packageName: String,
        appVersion: String?,
        window: Bounds,
        windowClass: String? = null,
        keepGoing: () -> Boolean = { true },
        onPart: (ScreenSnapshot) -> Unit = {},
    ): ScreenSnapshot? {
        val first = top(fresh) ?: return null
        val root = if (fresh || first.visible) first else top(true) ?: return null
        return read(root, packageName, appVersion, window, windowClass, keepGoing, onPart)
    }

    fun read(
        root: UiNode,
        packageName: String,
        appVersion: String?,
        window: Bounds,
        windowClass: String? = null,
        keepGoing: () -> Boolean = { true },
        onPart: (ScreenSnapshot) -> Unit = {},
    ): ScreenSnapshot {
        val stopAt = now() + maxMillis
        var nextPartAt = now() + partEvery
        /** Missing elements count as well, because asking for them takes as long. */
        var asked = 1
        val top = Copy(root)
        var complete = top.node.visible
        fun snapshot(complete: Boolean) = ScreenSnapshot(packageName, appVersion, window, complete, top.build(), windowClass)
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
                    if (now() >= nextPartAt) {
                        onPart(snapshot(complete = false))
                        nextPartAt = now() + partEvery
                    }
                    asked++
                    val child = parent.source.child(index)
                    if (child == null) {
                        complete = false
                        continue
                    }
                    val copy = Copy(child)
                    parent.children += copy
                    next += copy
                }
            }
            level = next
            depth++
        }
        return snapshot(complete)
    }

    private class Copy(val source: UiNode) {
        val node = ScreenNode(
            viewId = source.resourceName?.substringAfter(":id/"),
            className = source.className,
            label = if (source.editable) null else source.label?.take(MAX_LABEL),
            bounds = source.bounds,
            visible = source.visible,
            selected = source.selected,
            scrollable = source.scrollable,
            clickable = source.clickable,
        )
        val children = mutableListOf<Copy>()

        fun build(): ScreenNode = if (children.isEmpty()) node else node.copy(children = children.map { it.build() })
    }

    private companion object {
        /** Rules match how a label starts. The rest could be someone's post. */
        const val MAX_LABEL = 80
    }
}

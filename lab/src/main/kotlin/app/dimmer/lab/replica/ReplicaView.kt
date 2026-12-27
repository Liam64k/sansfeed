package app.dimmer.lab.replica

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.view.accessibility.*
import android.view.accessibility.AccessibilityNodeProvider.HOST_VIEW_ID
import android.view.inputmethod.*
import android.widget.OverScroller
import app.dimmer.core.screen.*
import app.dimmer.lab.replica.Painter.Companion.isBar
import kotlin.math.abs

/** Where an element is now. [round] counts how often the list started over before it. */
internal class Placed(val shape: Shape, val key: Int, val round: Int, val full: Rect, val shown: Rect) {
    val visible get() = shape.visible && !shown.isEmpty
    var parent: Placed? = null
    val children = mutableListOf<Placed>()
}

/** What the view tells its activity. */
internal interface ReplicaHost {
    fun follow(link: String)
    fun note(text: String)
    /** The page has come to rest after opening or scrolling. */
    fun settled()
}

/**
 * One captured page as one view. To Dimmer it has the elements of the real page, with the same names, classes, places
 * and flags, and it sends the events that a real list sends while it scrolls.
 */
@SuppressLint("ViewConstructor")
internal class ReplicaView(
    context: Context, private val journey: Journey, first: Page, private var base: Int,
    private val screen: Rect, private val dark: Boolean, private val host: ReplicaHost, font: Typeface,
    /** A tab that was pressed is told as it was before the press, not as selected. */
    private val tabsLate: Boolean,
) : View(context) {
    private fun load(name: String) = Capture.load(context, journey.app, name, screen.width(), screen.height())
    var page = first
        private set
    private var rest = load(page.capture)
    private var upwards = page.upwards?.let(::load)
    val window: Rect get() = rest.window

    private var goingUp = false
    private val capture get() = if (goingUp) upwards!! else rest
    private val list get() = lists.getOrPut(capture) { findList(capture) }
    private val lists = mutableMapOf<Capture, Shape?>()

    private var offset = 0
    /** How far each row that scrolls sideways has moved, such as the stories. */
    private val sideways = mutableMapOf<Shape, Int>()
    /** Counts swipes through videos, so that each one looks different. */
    private var video = 0
    private var slide = 0f
    private var placed = emptyList<Placed>()
    private var byKey = emptyMap<Int, Placed>()

    private val painter = Painter(resources.displayMetrics.density, font)
    private val background get() = if (page.isDark) Color.BLACK else journey.background(dark)
    private val ink get() = if (page.isDark || dark) Color.WHITE else Color.BLACK
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4 * resources.displayMetrics.density }
    private var mark: Pair<PointF, Int>? = null

    private val manager = context.getSystemService(AccessibilityManager::class.java)
    private val scroller = OverScroller(context)

    /** A playing video keeps reporting changes, such as its progress. In a feed it is only a part of the page. */
    private val playing = object : Runnable {
        override fun run() {
            reportChange(pageKey("clips_viewer_view_pager") ?: pageKey("media_group") ?: HOST_VIEW_ID)
            postDelayed(this, 500)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = page.hasKeyboard
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        place()
        playOn()
    }

    private fun playOn() {
        removeCallbacks(playing)
        if (page.plays) postDelayed(playing, 500)
    }

    /** Another page in the same view, because the app's tab bar stays as well and Dimmer may still ask for a pressed tab. */
    fun open(next: Page, nextBase: Int) {
        val hadKeyboard = page.hasKeyboard
        scroller.forceFinished(true)
        page = next
        base = nextBase
        rest = load(next.capture)
        upwards = next.upwards?.let(::load)
        lists.clear()
        sideways.clear()
        goingUp = false
        offset = 0
        video = 0
        slide = 0f
        mark = null
        flung = null
        drawn = false
        isFocusableInTouchMode = next.hasKeyboard
        place()
        requestLayout()
        playOn()
        if (hadKeyboard) context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
        if (hasWindowFocus()) showKeyboard()
        reportChange(HOST_VIEW_ID)
        settleSoon()
    }

    // Places

    /** The innermost list that fills a good part of the page. A pager that shows one video at a time isn't one. */
    private fun findList(of: Capture): Shape? = of.root.all.filter {
        it.visible && it.scrollable && it.at.height() > of.window.height() * 0.35 && it.at.width() > of.window.width() * 0.8 && it.children.size > 1 &&
            it.upwards.none { outer -> outer.id == "clips_viewer_view_pager" || outer.kind == "HorizontalScrollView" }
    }.lastOrNull { it.kind != "ViewPager" }

    /** A row that scrolls sideways. Its last child reaches past the edge of the page. */
    private val Shape.isRow get() = scrollable && visible && children.size > 1 && at.height() < screen.height() * 0.4 && at.width() > screen.width() * 0.8 &&
        kind == "RecyclerView" && children.last().at.left > children.first().at.left

    private fun place() {
        val out = mutableListOf<Placed>()
        val source = capture
        val room = 1_000
        val from = base + if (source === rest) 0 else 600 * room
        val hiding = if (offset > screen.height() / 12 && !goingUp) page.hides else emptyList()
        fun add(shape: Shape, parent: Placed?, clip: Rect, dy: Int, round: Int, dx: Int = 0) {
            val full = Rect(shape.at).apply { offset(dx - window.left, dy - window.top) }
            val shown = Rect(full)
            if (shape.visible && (!shown.intersect(clip) || shape.id in hiding)) shown.setEmpty()
            val item = Placed(shape, from + round * room + shape.index, round, full, shown)
            item.parent = parent
            // What scrolled out of a list is gone from it. A hidden bar is gone as well.
            if (shape.visible && shown.isEmpty && (dy != 0 || dx != 0 || shape.id in hiding)) return
            parent?.children?.add(item)
            out += item
            val across = sideways[shape] ?: 0
            if (across > 0) {
                val items = shape.children.dropLast(1)
                val period = shape.children.last().at.left - items.first().at.left
                for (turn in across / period..(across + shape.at.width()) / period) {
                    items.forEach { add(it, item, Rect(shown), dy, (round * 37 + turn) % 299, dx + turn * period - across) }
                }
                return
            }
            val inner = if (shape === list) Rect(shown) else clip
            if (shape !== list) return shape.children.forEach { add(it, item, inner, dy, round, dx) }
            val (first, again) = shape.children.partition { it.has(page.once) }
            first.forEach { add(it, item, inner, dy - offset, 0) }
            val (seen, hidden) = again.partition { it.visible }
            hidden.forEach { add(it, item, inner, dy, 0) }
            if (seen.isEmpty()) return
            val top = seen.minOf { it.at.top }
            val period = (seen.maxOf { it.at.bottom } - top).coerceAtLeast(1)
            // Only what is on screen. The list starts over again and again.
            var turn = (offset / period - 1).coerceAtLeast(0)
            while (top + turn * period - offset < shape.at.bottom) {
                val shift = turn * period - offset
                seen.forEach { if (it.at.bottom + shift > shape.at.top && it.at.top + shift < shape.at.bottom) add(it, item, inner, dy + shift, turn % 299) }
                turn++
            }
        }
        add(source.root, null, Rect(0, 0, window.width(), window.height()), 0, 0)
        placed = out
        byKey = out.associateBy { it.key }
        invalidate()
    }

    private fun pageKey(id: String) = placed.firstOrNull { it.shape.id == id && it.visible }?.key

    private val settle = Runnable { host.settled() }
    private fun settleSoon() { removeCallbacks(settle); postDelayed(settle, 250) }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        reportChange(HOST_VIEW_ID)
        settleSoon()
    }

    // Looks

    private var drawn = false

    override fun onDraw(canvas: Canvas) {
        if (!drawn) {
            drawn = true
            host.note("first frame of ${page.name}")
        }
        paintPage(canvas)
        mark?.let { (at, colour) ->
            marker.color = colour
            canvas.drawCircle(at.x, at.y, 22 * resources.displayMetrics.density, marker)
        }
    }

    fun paintPage(canvas: Canvas) {
        fun page(seed: Int, dy: Float) {
            canvas.save()
            canvas.translate(0f, dy)
            canvas.clipRect(0, 0, width, height)
            painter.draw(canvas, placed, background, ink, seed, screen)
            canvas.restore()
        }
        if (slide > 0) page(video - 1, (slide - 1) * height)
        page(video, slide * height)
    }

    fun paintMask(canvas: Canvas) = list?.let { painter.mask(canvas, placed, it) } ?: canvas.drawColor(Color.BLACK)

    // Touches

    private val touches = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        /** Set by the first move: a finger that starts on the stories scrolls them sideways, or the whole list up and down. */
        private var row: Shape? = null
        private var decided = false

        override fun onDown(event: MotionEvent): Boolean {
            scroller.forceFinished(true)
            row = null
            decided = false
            return true
        }
        override fun onSingleTapUp(event: MotionEvent): Boolean {
            val hit = placed.asReversed().firstOrNull { it.visible && it.shown.contains(event.x.toInt(), event.y.toInt()) && (page.leads(it.shape) || it.shape.isBar) }
            press(hit?.takeIf { page.leads(it.shape) }, PointF(event.x, event.y), "touch")
            return true
        }
        override fun onScroll(first: MotionEvent?, now: MotionEvent, dx: Float, dy: Float): Boolean {
            if (!decided && first != null) {
                decided = true
                if (abs(dx) > abs(dy)) row = placed.lastOrNull { it.visible && it.shape.isRow && it.shown.contains(first.x.toInt(), first.y.toInt()) }?.shape
                if (row == null && abs(dx) > abs(dy)) decided = false
            }
            if (row != null) moveRow(row!!, (sideways[row!!] ?: 0) + dx.toInt()) else if (decided) scrollTo(offset + dy.toInt())
            return true
        }
        override fun onFling(first: MotionEvent?, now: MotionEvent, vx: Float, vy: Float): Boolean {
            val moved = row
            flung = moved
            if (moved == null && !decided && vx < -1_000 && page.aside != null) host.follow(page.aside!!)
            else if (moved != null) {
                scroller.fling(sideways[moved] ?: 0, 0, -vx.toInt(), 0, 0, 20_000, 0, 0)
                postInvalidateOnAnimation()
            } else if (!decided) return true
            else if (list != null) {
                scroller.fling(0, offset, 0, -vy.toInt(), 0, 0, 0, 100_000)
                postInvalidateOnAnimation()
            } else if (vy < -1_000) swipeOn()
            return true
        }
    }).apply { setIsLongpressEnabled(false) }

    /** The row that still moves after a swipe, or null for the list. */
    private var flung: Shape? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent) = touches.onTouchEvent(event)

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            flung?.let { moveRow(it, scroller.currX) } ?: scrollTo(scroller.currY)
            postInvalidateOnAnimation()
        }
    }

    private fun press(item: Placed?, at: PointF, by: String) {
        mark = at to if (by == "touch") Color.BLUE else Color.RED
        invalidate()
        postDelayed({ mark = null; invalidate() }, 900)
        val link = item?.shape?.let(page::link)
        host.note("$by on ${item?.shape?.run { id ?: label ?: kind } ?: "nothing"}${link?.let { ", opens $it" }.orEmpty()}")
        val before = base
        if (link != null) host.follow(link)
        if (item == null || journey.isSilent || !(item.shape.clickable || item.shape.id?.endsWith("_tab") == true)) return
        // Tabs are the same elements on the next page.
        pressed = if (base == before) null else item.key to
            if (tabsLate) item else placed.firstOrNull { it.visible && it.shape.id == item.shape.id && it.full == item.full }
        // As Android does it: after the app has done what the press is for.
        send(AccessibilityEvent.TYPE_VIEW_CLICKED, item.key, item.shape.type) {}
    }

    /** The number of the element that was pressed last, and what it is on the page that this opened. */
    private var pressed: Pair<Int, Placed?>? = null
    private fun find(key: Int) = byKey[key] ?: pressed?.takeIf { it.first == key }?.second

    private fun moveRow(row: Shape, to: Int) {
        val by = to.coerceAtLeast(0) - (sideways[row] ?: 0)
        if (by == 0) return
        sideways[row] = to.coerceAtLeast(0)
        place()
        reportScroll(placed.firstOrNull { it.shape === row }?.key ?: return, by, across = true)
        settleSoon()
    }

    private fun scrollTo(to: Int) {
        val list = list ?: return
        val new = to.coerceAtLeast(0)
        val by = new - offset
        if (by == 0) return
        offset = new
        // The bars come back over the feed on the way up, except at the very top.
        goingUp = upwards != null && offset > screen.height() / 6 && if (abs(by) < 4) goingUp else by < 0
        place()
        reportScroll(placed.firstOrNull { it.shape === this.list }?.key ?: list.index, by)
        settleSoon()
    }

    /** From one video to the next. */
    private fun swipeOn() {
        page.next?.let { return host.follow(it) }
        if (!page.plays) return
        video++
        val start = SystemClock.uptimeMillis()
        post(object : Runnable {
            override fun run() {
                slide = (1 - (SystemClock.uptimeMillis() - start) / 250f).coerceAtLeast(0f)
                invalidate()
                if (slide > 0) postOnAnimation(this) else settleSoon()
            }
        })
        pageKey("clips_viewer_view_pager")?.let { reportScroll(it, height) } ?: reportChange(HOST_VIEW_ID)
    }

    // Events. Android's own views report at most every 100 ms, and the last change always.

    private var scrolledBy = 0
    private var scrolledAcross = 0
    private var scrolled = HOST_VIEW_ID
    private var changedKey = HOST_VIEW_ID
    private var reportedAt = 0L
    private val report = Runnable {
        reportedAt = SystemClock.uptimeMillis()
        // As a RecyclerView does it: only how far it moved, never where it is.
        if (scrolledBy != 0 || scrolledAcross != 0) send(AccessibilityEvent.TYPE_VIEW_SCROLLED, scrolled) {
            isScrollable = true
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                scrollDeltaX = scrolledAcross
                scrollDeltaY = scrolledBy
            }
        }
        scrolledBy = 0
        scrolledAcross = 0
        send(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, changedKey) { contentChangeTypes = AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE }
    }

    private fun reportSoon() {
        removeCallbacks(report)
        val wait = reportedAt + 100 - SystemClock.uptimeMillis()
        if (wait <= 0) report.run() else postDelayed(report, wait)
    }

    private fun reportScroll(key: Int, by: Int, across: Boolean = false) {
        scrolled = key
        if (across) scrolledAcross += by else scrolledBy += by
        changedKey = key
        reportSoon()
    }

    private fun reportChange(key: Int) {
        changedKey = key
        reportSoon()
    }

    @Suppress("DEPRECATION")
    private fun send(type: Int, key: Int, name: String = (byKey[key]?.shape ?: capture.root).type, fill: AccessibilityEvent.() -> Unit) {
        if (!manager.isEnabled || !isAttachedToWindow) return
        val event = AccessibilityEvent.obtain(type)
        event.packageName = context.packageName
        event.className = name
        event.setSource(this, key)
        event.fill()
        parent?.requestSendAccessibilityEvent(this, event)
    }

    // What Dimmer reads

    private val provider = object : AccessibilityNodeProvider() {
        private var asked = 0
        private var from = 0L
        private val finished = Runnable {
            host.note("a read of the page has ended, $asked questions in ${SystemClock.uptimeMillis() - 60 - from} ms")
            asked = 0
        }

        /** Tells when Dimmer looks. Android asks for several elements at once, so there are fewer questions than elements. */
        private fun noteRead() {
            if (asked++ == 0) {
                from = SystemClock.uptimeMillis()
                host.note("a read of the page starts")
            }
            removeCallbacks(finished)
            postDelayed(finished, 60)
        }

        @Suppress("DEPRECATION")
        override fun createAccessibilityNodeInfo(key: Int): AccessibilityNodeInfo? {
            noteRead()
            val item = if (key == HOST_VIEW_ID) placed.first() else find(key) ?: return null
            val host = item === placed.first()
            val view = this@ReplicaView
            val info = if (host) AccessibilityNodeInfo.obtain(view) else AccessibilityNodeInfo.obtain(view, key)
            if (host) onInitializeAccessibilityNodeInfo(info)
            else item.parent!!.let { if (it === placed.first()) info.setParent(view) else info.setParent(view, it.key) }
            val shape = item.shape
            info.packageName = context.packageName
            info.className = shape.type
            info.viewIdResourceName = shape.id?.let { if (journey.bareNames || ":id/" in it) it else "${journey.packageName}:id/$it" }
            if (shape.id == "title_text") info.text = shape.label else info.contentDescription = shape.label
            val origin = IntArray(2).also(::getLocationOnScreen)
            // The captured place of a hidden element can be upside down, and is given as it was.
            info.setBoundsInScreen(Rect(if (shape.visible) item.shown else item.full).apply {
                left += origin[0]; right += origin[0]; top += origin[1]; bottom += origin[1]
            })
            info.isVisibleToUser = item.visible
            info.isSelected = shape.selected
            info.isScrollable = shape.scrollable
            info.isClickable = shape.clickable
            info.isEnabled = true
            info.isImportantForAccessibility = true
            if (shape.kind in listOf("EditText", "AutoCompleteTextView")) {
                info.isEditable = true
                info.isFocusable = true
                info.isFocused = page.hasKeyboard && item.visible
            }
            if (shape.clickable) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            if (shape.scrollable) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            }
            item.children.forEach { info.addChild(view, it.key) }
            return info
        }

        override fun performAction(key: Int, action: Int, arguments: Bundle?): Boolean {
            val item = find(key) ?: return false
            return when (action) {
                AccessibilityNodeInfo.ACTION_CLICK -> item.shape.clickable.also {
                    // After the answer, as a real view does it.
                    if (it) post { press(item, PointF(item.shown.exactCenterX(), item.shown.exactCenterY()), "Dimmer's press") }
                }
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> {
                    val by = height / 2 * if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) 1 else -1
                    if (item.shape === list) scrollTo(offset + by) else if (item.shape.isRow) moveRow(item.shape, (sideways[item.shape] ?: 0) + by) else if (by > 0) swipeOn()
                    true
                }
                else -> false
            }
        }
    }

    override fun getAccessibilityNodeProvider() = provider

    // The keyboard

    override fun onCheckIsTextEditor() = page.hasKeyboard

    override fun onCreateInputConnection(info: EditorInfo): InputConnection {
        info.inputType = android.text.InputType.TYPE_CLASS_TEXT
        // Nothing that is typed is kept.
        return BaseInputConnection(this, false)
    }

    override fun onWindowFocusChanged(focused: Boolean) {
        super.onWindowFocusChanged(focused)
        if (focused) showKeyboard()
    }

    private fun showKeyboard() {
        if (!page.hasKeyboard) return
        requestFocus()
        postDelayed({ context.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, 0) }, 100)
    }

    /** Where to touch for each name, for tools/replica.sh. */
    fun targets(): Map<String, Point> = buildMap {
        for (item in placed) {
            if (!item.visible) continue
            val at = Point(item.shown.centerX() + window.left, item.shown.centerY() + window.top)
            item.shape.id?.let { putIfAbsent(it, at) }
            item.shape.label?.let { putIfAbsent("=$it", at) }
            item.shape.place?.let { putIfAbsent(it, at) }
        }
    }

    /** The page as Dimmer should read it now. */
    fun snapshot(): ScreenSnapshot {
        fun node(item: Placed): ScreenNode = ScreenNode(
            viewId = item.shape.id?.substringAfter(":id/"),
            className = item.shape.type,
            label = item.shape.label,
            bounds = (if (item.shape.visible) item.shown else item.full).run {
                Bounds(left + window.left, top + window.top, right + window.left, bottom + window.top)
            },
            visible = item.visible,
            selected = item.shape.selected,
            scrollable = item.shape.scrollable,
            clickable = item.shape.clickable,
            children = item.children.map(::node),
        )
        val bounds = Bounds(window.left, window.top, window.right, window.bottom)
        return ScreenSnapshot(journey.packageName, window = bounds, root = node(placed.first()))
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) = setMeasuredDimension(window.width(), window.height())
}

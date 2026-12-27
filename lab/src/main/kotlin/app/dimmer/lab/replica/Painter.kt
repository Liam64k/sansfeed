package app.dimmer.lab.replica

import android.graphics.*
import kotlin.math.min

/**
 * Draws a captured page so that a person can judge it. Captures have no pictures, so photos and videos are loud invented
 * ones: whatever is left of them next to a cover is seen at once. Words are neutral ones.
 */
internal class Painter(private val density: Float, private val font: Typeface) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val written = mutableListOf<Rect>()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val words = "A few plain words stand here instead of what somebody wrote on this page once upon a time".split(' ')

    fun draw(canvas: Canvas, placed: List<Placed>, background: Int, ink: Int, seed: Int, screen: Rect) {
        canvas.drawColor(background)
        written.clear()
        for (item in placed) if (item.shape.visible && !item.shown.isEmpty) {
            canvas.save()
            canvas.clipRect(item.shown)
            draw(canvas, item, background, ink, seed, screen)
            canvas.restore()
        }
    }

    private fun draw(canvas: Canvas, item: Placed, background: Int, ink: Int, seed: Int, screen: Rect) {
        val shape = item.shape
        val at = item.full
        val leaf = shape.children.none { it.visible }
        val name = shape.id.orEmpty()
        val share = at.width() * at.height() / (screen.width() * screen.height()).toFloat()
        val pictureSeed = seed * 7919 + shape.index * 31 + item.round * 977
        when {
            shape.id == "tab_bar" && floats(item) -> {
                val bar = pill(item)
                val clear = background and 0xffffff
                paint.color = Color.BLACK
                paint.shader = LinearGradient(0f, at.top.toFloat(), 0f, at.bottom.toFloat(), clear, clear or 0xbf000000.toInt(), Shader.TileMode.CLAMP)
                canvas.drawRect(at, paint)
                paint.shader = null
                // How much lighter is a guess.
                paint.color = if (Color.luminance(background) < 0.2f) lighter(background) else background
                paint.setShadowLayer(8 * density, 0f, 2 * density, 0x40000000)
                canvas.drawRoundRect(bar, bar.height() / 2, bar.height() / 2, paint)
                paint.clearShadowLayer()
            }
            shape.isBar -> { paint.shader = null; paint.color = background; canvas.drawRect(at, paint) }
            AVATAR.containsMatchIn(name) && leaf || leaf && shape.kind == "ImageView" && shape.upwards.take(3).any { AVATAR.containsMatchIn(it.id.orEmpty()) } ->
                avatar(canvas, at, pictureSeed)
            (shape.isMedia) && share > 0.01f || leaf && share > 0.02f && shape.kind in PICTURES ->
                if (shape.upwards.drop(1).none { it.isMedia && it.at == shape.at }) picture(canvas, at, pictureSeed)
            shape.kind == "EditText" || shape.kind == "AutoCompleteTextView" || FIELD.containsMatchIn(name) -> {
                field(canvas, at, ink)
                if (leaf) text(canvas, at, ink, pictureSeed)
            }
            !leaf -> Unit
            shape.kind == "ImageView" || shape.kind == "ImageButton" || ICON.containsMatchIn(name) -> icon(canvas, shape, at, ink)
            "Text" in shape.kind || shape.kind == "Button" || shape.label != null -> text(canvas, at, ink, pictureSeed)
        }
    }

    private fun pill(item: Placed): RectF {
        val buttons = item.children.filter { it.visible }.map { it.full }
        return RectF(buttons.minOf { it.left } - 8 * density, buttons.minOf { it.top } - 4 * density,
            buttons.maxOf { it.right } + 8 * density, buttons.maxOf { it.bottom } + 4 * density)
    }

    /** Red where nothing may be seen while this feed or grid is blocked: its list without the stories and without the bars. */
    fun mask(canvas: Canvas, placed: List<Placed>, list: Shape) {
        canvas.drawColor(Color.BLACK)
        paint.shader = null
        for (item in placed) if (item.visible) {
            paint.color = if (item.shape === list) Color.RED else Color.BLACK
            if (item.shape.id == "tab_bar" && floats(item)) {
                // Its shadow belongs to it.
                val bar = pill(item).apply { inset(-12 * density, -12 * density) }
                canvas.drawRoundRect(bar, bar.height() / 2, bar.height() / 2, paint)
            } else if (item.shape === list || item.shape.id == "reels_tray_container" || item.shape.isBar) canvas.drawRect(item.shown, paint)
        }
    }

    private fun lighter(colour: Int) = Color.rgb(Color.red(colour) + 16, Color.green(colour) + 16, Color.blue(colour) + 16)

    /** Since version 459 Instagram's page goes on behind the bar, except under Reels, where a line lies above it. */
    private fun floats(bar: Placed): Boolean = bar.children.any { it.visible } && bar.children.filter { it.visible }.minOf { it.full.left } > bar.full.left + 8 * density &&
        bar.parent?.children.orEmpty().none { it.shape.id == "tab_bar_shadow" && it.visible }

    private val Shape.isMedia get() = MEDIA.containsMatchIn(id.orEmpty()) || id == "layout_container" && parent?.id == "recycler_view"

    private fun picture(canvas: Canvas, at: Rect, seed: Int) {
        val hue = Math.floorMod(seed * 47, 360).toFloat()
        val box = RectF(at)
        paint.shader = LinearGradient(box.left, box.top, box.right, box.bottom, colour(hue, 0.55f, 0.95f), colour(hue + 70, 0.75f, 0.6f), Shader.TileMode.CLAMP)
        canvas.drawRect(box, paint)
        paint.shader = null
        val size = min(box.width(), box.height())
        paint.color = colour(hue + 180, 0.35f, 1f)
        canvas.drawCircle(box.left + box.width() * 0.7f, box.top + box.height() * 0.25f, size * 0.14f, paint)
        for ((i, height) in listOf(0.55f, 0.72f).withIndex()) {
            paint.color = colour(hue + 120 + i * 30, 0.7f, 0.65f - i * 0.25f)
            canvas.drawPath(Path().apply {
                moveTo(box.left, box.bottom)
                lineTo(box.left, box.top + box.height() * (height + 0.12f))
                lineTo(box.left + box.width() * (0.3f + i * 0.3f), box.top + box.height() * height)
                lineTo(box.right, box.top + box.height() * (height + 0.18f))
                lineTo(box.right, box.bottom)
                close()
            }, paint)
        }
    }

    private fun avatar(canvas: Canvas, at: Rect, seed: Int) {
        val hue = Math.floorMod(seed * 61, 360).toFloat()
        val radius = min(at.width(), at.height()) / 2f
        paint.shader = null
        paint.color = colour(hue, 0.6f, 0.9f)
        canvas.drawCircle(at.exactCenterX(), at.exactCenterY(), radius, paint)
        paint.color = colour(hue + 40, 0.25f, 1f)
        canvas.drawCircle(at.exactCenterX(), at.exactCenterY() - radius * 0.2f, radius * 0.35f, paint)
        canvas.drawArc(at.exactCenterX() - radius * 0.6f, at.exactCenterY() + radius * 0.2f, at.exactCenterX() + radius * 0.6f,
            at.exactCenterY() + radius * 1.2f, 180f, 180f, true, paint)
    }

    private fun colour(hue: Float, saturation: Float, value: Float) = Color.HSVToColor(floatArrayOf(hue % 360, saturation, value))

    private fun field(canvas: Canvas, at: Rect, ink: Int) {
        paint.shader = null
        paint.color = ink and 0xffffff or 0x1c000000
        val radius = min(at.height() / 2f, 12 * density)
        canvas.drawRoundRect(RectF(at), radius, radius, paint)
    }

    private fun text(canvas: Canvas, at: Rect, ink: Int, seed: Int) {
        if (at.height() < 6 * density || at.width() < 8 * density) return
        // Several elements can stand for the same words.
        if (written.any { Rect.intersects(it, at) }) return
        written += at
        paint.shader = null
        paint.typeface = font
        paint.color = ink
        val lines = (at.height() / (22 * density)).toInt().coerceIn(1, 4)
        paint.textSize = min(at.height() * 0.7f / lines, 14 * density)
        var word = Math.floorMod(seed, words.size)
        val step = at.height() / lines.toFloat()
        for (i in 0 until lines) {
            var row = words[word % words.size]
            while (paint.measureText(row + " " + words[(word + 1) % words.size]) < at.width() * (if (i == lines - 1) 0.7f else 1f)) row += " " + words[++word % words.size]
            word++
            canvas.drawText(row, at.left.toFloat(), at.top + step * i + step / 2 - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }

    private fun icon(canvas: Canvas, shape: Shape, at: Rect, ink: Int) {
        val size = min(min(at.width(), at.height()) * 0.8f, 24 * density)
        if (size < 4 * density) return
        val names = shape.upwards.take(3).joinToString(" ") { "${it.id.orEmpty()} ${it.label.orEmpty()}".lowercase() }
        val x = at.exactCenterX()
        val y = at.exactCenterY()
        val r = size / 2
        line.color = ink
        line.strokeWidth = 2 * density
        paint.shader = null
        paint.color = ink
        val bold = shape.upwards.take(3).any { it.selected }
        fun path(vararg points: Float, close: Boolean = true) = Path().apply {
            moveTo(x + points[0] * r, y + points[1] * r)
            for (i in 2 until points.size step 2) lineTo(x + points[i] * r, y + points[i + 1] * r)
            if (close) close()
        }.let { canvas.drawPath(it, if (bold && close) paint else line) }
        when {
            "back" in names || "header_left" in names -> path(0.3f, -0.7f, -0.4f, 0f, 0.3f, 0.7f, close = false)
            "logo" in names -> text(canvas, at, ink, 0)
            "feed_tab" in names || "home" in names -> path(-0.85f, -0.1f, 0f, -0.9f, 0.85f, -0.1f, 0.85f, 0.9f, -0.85f, 0.9f)
            "clips" in names || "reels" in names || "shorts" in names || "play" in names -> {
                canvas.drawRoundRect(x - r * 0.85f, y - r * 0.85f, x + r * 0.85f, y + r * 0.85f, r * 0.4f, r * 0.4f, line)
                path(-0.25f, -0.4f, 0.45f, 0f, -0.25f, 0.4f)
            }
            "search" in names || "explore" in names -> {
                canvas.drawCircle(x - r * 0.15f, y - r * 0.15f, r * 0.6f, line)
                path(0.3f, 0.3f, 0.85f, 0.85f, close = false)
            }
            "direct" in names || "share" in names -> path(-0.9f, -0.7f, 0.9f, -0.7f, 0f, 0.9f, -0.2f, 0f)
            "like" in names || "notification" in names -> path(0f, 0.85f, -0.9f, -0.1f, -0.75f, -0.7f, -0.3f, -0.8f, 0f, -0.4f, 0.3f, -0.8f, 0.75f, -0.7f, 0.9f, -0.1f)
            "comment" in names || "chat" in names -> canvas.drawCircle(x, y, r * 0.8f, line)
            "save" in names -> path(-0.55f, -0.85f, 0.55f, -0.85f, 0.55f, 0.85f, 0f, 0.35f, -0.55f, 0.85f)
            "more" in names || "option" in names -> for (i in -1..1) canvas.drawCircle(x, y + i * r * 0.55f, r * 0.13f, paint)
            "add" in names || "create" in names || "left_button" in names || "camera" in names -> {
                path(0f, -0.8f, 0f, 0.8f, close = false)
                path(-0.8f, 0f, 0.8f, 0f, close = false)
            }
            "profile" in names || "you" in names -> {
                canvas.drawCircle(x, y - r * 0.35f, r * 0.4f, line)
                canvas.drawArc(x - r * 0.8f, y + r * 0.2f, x + r * 0.8f, y + r * 1.6f, 180f, 180f, false, line)
            }
            else -> canvas.drawRoundRect(x - r * 0.7f, y - r * 0.7f, x + r * 0.7f, y + r * 0.7f, r * 0.3f, r * 0.3f, line)
        }
    }

    companion object {
        private val AVATAR = Regex("avatar|profile_pic|profile_image|faceswarm|channel_avatar")
        private val MEDIA = Regex("video_container|media_group|image_preview|image_button|grid_card|photo_imageview|carousel_(image|video)|thumbnail|player_view|reel_player|" +
            "reel_viewer_media|media_content|mapview|opera_viewer|content_video|watch_player|preview_image|video_layout")
        private val PICTURES = setOf("ImageView", "SurfaceView", "TextureView")
        private val FIELD = Regex("search_edit_text|search_row|search_box|composer_edittext")
        private val ICON = Regex("button_(like|comment|share|save)|(like|share|save|comment|dismiss)_button")
        /** What the app draws over its pages in its own background colour. */
        private val BAR = Regex("^(tab_bar|main_feed_action_bar|action_bar|action_bar_container|explore_action_bar|direct_inbox_action_bar|direct_thread_header|" +
            "message_composer_bar|overlay_stories_tray_container|pivot_bar|toolbar|toolbar_container|bottom_nav.*|reply_bar_container_and_title|" +
            "context_menu|bottom_sheet_container|home_navigation_bar.*|ngs_navigation_bar)$")
        val Shape.isBar get() = BAR.matches(id.orEmpty())
    }
}

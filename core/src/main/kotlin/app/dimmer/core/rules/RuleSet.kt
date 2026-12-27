package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.TapStep
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The screen rules for every app. They live in `rules.json`, so an app update means new data and not new code. */
class RuleSet private constructor(internal val apps: Map<SocialApp, AppRules>) {

    private val sections: Map<Section, SectionRules> =
        apps.values.flatMap { it.sections }.associateBy { it.section }

    /** True when there is a rule that can find [section]. */
    fun supports(section: Section): Boolean = section in sections

    /** True only when the rules for [section] were checked against the real app. */
    fun isProven(section: Section): Boolean = sections[section]?.proven == true

    companion object {
        private val json = Json

        /** The rules that ship with the app. */
        fun bundled(): RuleSet {
            val stream = checkNotNull(RuleSet::class.java.getResourceAsStream("/rules.json")) { "rules.json is missing" }
            return parse(stream.use { it.readBytes().decodeToString() })
        }

        /** Throws [IllegalArgumentException] when [json] isn't a valid rule file, including on unknown keys. */
        fun parse(json: String): RuleSet {
            val file = this.json.decodeFromString(RuleFile.serializer(), json)
            require(file.apps.map { it.app }.let { it.size == it.toSet().size }) { "an app is listed twice" }
            file.apps.forEach { it.validate() }
            return RuleSet(file.apps.associateBy { it.app })
        }
    }
}

@Serializable
internal data class RuleFile(val apps: List<AppRules>)

@Serializable
internal data class AppRules(
    val app: SocialApp,
    /** Added to the "unless" part of every rule for this app. */
    val unless: List<NodeMatch> = emptyList(),
    /** The app's own Home button, which is pressed to leave a page with [Escape.GO_BACK]. */
    val home: NodeMatch? = null,
    /** Home stays marked as selected under a page opened from it, and still leads out. */
    val homeWhenSelected: Boolean = false,
    val sections: List<SectionRules>,
) {
    fun validate() {
        unless.forEach { it.validate() }
        home?.validate()
        require(home == null || sections.any { entry -> entry.rules.any { it.escape == Escape.GO_BACK } }) { "$app has a Home button but no page to leave with it" }
        require(sections.map { it.section }.let { it.size == it.toSet().size }) { "$app lists a section twice" }
        sections.forEach { entry ->
            require(entry.section.app == app) { "${entry.section} doesn't belong to $app" }
            require(entry.rules.isNotEmpty()) { "${entry.section} has no rules" }
            require(entry.evidence.isNotEmpty()) { "${entry.section} doesn't say where its names come from" }
            entry.rules.forEach { it.validate() }
            entry.fromChat.forEach { it.validate() }
            entry.rules.forEach { rule ->
                val spared = rule.region?.spares ?: return@forEach
                require(rule.escape != Escape.GO_BACK) { "${entry.section} is left, so no row of it can stay" }
                require(spared.section.app == app && spared.section != entry.section && spared.section.kind == SectionKind.PAGE) { "${entry.section} can't spare a row of ${spared.section}" }
            }
            require(entry.fromChat.isEmpty() || entry.rules.any { it.escape == Escape.GO_BACK }) { "${entry.section} is not a page to go back from, so there is no chat to go back to" }
            if (entry.rules.any { it.escape == Escape.TAP }) {
                require(entry.section.kind == SectionKind.SUGGESTED) { "${entry.section} is not a suggested feed, so nothing is pressed to leave it" }
            }
            if (entry.section.kind == SectionKind.BUTTON) {
                require(entry.rules.all { it.escape == Escape.COVER }) { "${entry.section} is a button, so it can only be covered" }
            }
        }
    }
}

@Serializable
internal data class SectionRules(
    val section: Section,
    val proven: Boolean = false,
    /** Where the element names come from. */
    val evidence: List<String>,
    /** Any of these on screen means that the page was opened in a chat. Counts for the rules with [Escape.GO_BACK]. */
    val fromChat: List<NodeMatch> = emptyList(),
    /** The section is on screen when any of these matches. */
    val rules: List<Rule>,
)

/** Matches when every entry of [all] is found on screen and no entry of [unless] is. */
@Serializable
internal data class Rule(
    val escape: Escape,
    /** The last opened screen is one of these. It can be out of date, so [all] still has to match what is shown now. */
    val windowClasses: List<String> = emptyList(),
    val all: List<NodeMatch>,
    val unless: List<NodeMatch> = emptyList(),
    val region: RegionRule? = null,
    /** What to press to leave. The element itself or the one around it that takes the press. */
    val tap: NodeMatch? = null,
    val tapStep: TapStep = TapStep.ONLY,
    /** Only [unless] tells this page from one to leave alone, such as a video opened from a list. So it doesn't match when a part of the screen is missing. */
    val needsWhole: Boolean = false,
) {
    fun validate() {
        require((escape == Escape.TAP) == (tap != null)) { "a rule that taps, and no other, says what to tap" }
        require(tap != null || tapStep == TapStep.ONLY) { "a step of a tap needs something to tap" }
        tap?.validate()
        require(all.isNotEmpty() || windowClasses.isNotEmpty()) { "a rule must name something that has to be on screen" }
        require(escape != Escape.COVER || region != null) { "a rule that covers needs a region" }
        require(windowClasses.none { it.isBlank() }) { "blank window class" }
        (all + unless).forEach { it.validate() }
        region?.validate()
    }
}

/**
 * [tiles] are the pictures of a grid in the area. The cover shows them in black.
 * [floats] are the buttons of a bar that can float over the page, which then goes on behind and beside it.
 *
 * The area to cover: the largest element matching [of], cut off below and above other elements so that they
 * stay usable. There is no region when a [below] or [above] element is missing. The "IfShown" ones may be missing.
 */
@Serializable
internal data class RegionRule(
    val of: NodeMatch,
    val below: List<NodeMatch> = emptyList(),
    val above: List<NodeMatch> = emptyList(),
    val belowIfShown: List<NodeMatch> = emptyList(),
    val aboveIfShown: List<NodeMatch> = emptyList(),
    val spares: Spared? = null,
    val tiles: NodeMatch? = null,
    val floats: NodeMatch? = null,
    /** Floats over the area, such as a small player, and stays usable. The area around it is covered on all sides. */
    val around: List<NodeMatch> = emptyList(),
    /** The bars that lead out, when that isn't any of those above. Without them the area says that the bars are hidden. */
    val wayOut: List<NodeMatch> = emptyList(),
) {
    fun validate() {
        require(around.isEmpty() || floats == null) { "A cover goes around a small player or behind a bar, not both" }
        (below + above + belowIfShown + aboveIfShown + around + wayOut + of + listOfNotNull(spares?.row, tiles, floats)).forEach { it.validate() }
    }
}

/** A [row] at the top of the area, which is covered only below it, unless [section] is blocked too. Nothing may lie above the row that has to be covered. */
@Serializable
internal data class Spared(val section: Section, val row: NodeMatch)

/**
 * Describes one visible element. Every condition given has to hold. Sizes and positions are shares, from 0 to 1,
 * of the app's own window, and only the part of the element inside the window counts.
 */
@Serializable
internal data class NodeMatch(
    /** The element's name is one of these. */
    val ids: List<String> = emptyList(),
    val idContains: String? = null,
    val className: String? = null,
    /** Or one of these. */
    val classNames: List<String> = emptyList(),
    /** The whole accessibility label is one of these. */
    val labels: List<String> = emptyList(),
    /** The accessibility label starts with one of these. Depends on the phone's language, so a last resort. */
    val labelPrefixes: List<String> = emptyList(),
    val selected: Boolean? = null,
    val scrollable: Boolean? = null,
    val clickable: Boolean? = null,
    /** Position among its siblings, starting at 0. */
    val index: Int? = null,
    /** Or at least this one. */
    val minIndex: Int? = null,
    /** Whether it comes last among its siblings. */
    val last: Boolean? = null,
    val minChildren: Int? = null,
    val maxChildren: Int? = null,
    val minWidth: Double? = null,
    val maxWidth: Double? = null,
    val minHeight: Double? = null,
    val maxHeight: Double? = null,
    val maxLeft: Double? = null,
    val minRight: Double? = null,
    val minTop: Double? = null,
    val maxBottom: Double? = null,
    val parent: NodeMatch? = null,
    /** Some element around it matches. */
    val inside: NodeMatch? = null,
    /** No element around it matches. */
    val outside: NodeMatch? = null,
    /** For each of these, some element within it matches. */
    val has: List<NodeMatch> = emptyList(),
    /** It is drawn within the area of an element that matches, which doesn't have to be around it in the tree. */
    val over: NodeMatch? = null,
    /** It comes later in the tree than all of an element that matches, as a page does that opened on top of another. */
    val after: NodeMatch? = null,
    /** The element itself also matches at least one of these. */
    val any: List<NodeMatch> = emptyList(),
) {
    /** [says] is false inside [any], where the outer matcher already says what the element is. */
    fun validate(says: Boolean = true) {
        require(this != EMPTY) { "a matcher without conditions would match everything" }
        require(!says || saysWhatItIs) { "a matcher with only a size, place or \"not selected\" fits almost every screen" }
        require((ids + labelPrefixes + labels + classNames + listOfNotNull(idContains, className)).none { it.isBlank() }) { "blank text in a matcher" }
        require(listOfNotNull(index, minIndex).all { it >= 0 }) { "an index starts at 0" }
        require(listOfNotNull(minChildren, maxChildren).all { it > 0 }) { "a number of children starts at 1" }
        require(listOfNotNull(minWidth, maxWidth, minHeight, maxHeight, maxLeft, minRight, minTop, maxBottom).all { it in 0.0..1.0 }) { "sizes go from 0 to 1" }
        any.forEach { it.validate(says = false) }
        (has + listOfNotNull(parent, inside, outside, over, after)).forEach { it.validate() }
    }

    private val saysWhatItIs: Boolean
        get() = ids.isNotEmpty() || idContains != null || className != null || classNames.isNotEmpty() ||
            labels.isNotEmpty() || labelPrefixes.isNotEmpty() ||
            selected == true || scrollable == true || parent != null || inside != null || has.isNotEmpty() || over != null

    private companion object { val EMPTY = NodeMatch() }
}

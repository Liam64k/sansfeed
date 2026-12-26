package app.dimmer.ui

import app.dimmer.core.model.Section
import app.dimmer.data.SettingsStore
import app.dimmer.data.UnlockStore
import app.dimmer.data.UsageStore
import app.dimmer.greyscale.Greyscale

/** Which sections have detection rules. Matches `RuleSet` from Task 2. */
interface SectionSupport {
    /** False hides the section's line. */
    fun supports(section: Section): Boolean
    /** False shows "Not fully tested" under it. */
    fun isProven(section: Section): Boolean
}

/** Everything the interface needs from the rest of the app. */
class UiServices(
    val settings: SettingsStore,
    val usage: UsageStore,
    val unlocks: UnlockStore,
    val greyscale: Greyscale,
    val support: SectionSupport,
)

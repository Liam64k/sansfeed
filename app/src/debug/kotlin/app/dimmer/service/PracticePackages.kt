package app.dimmer.service

import app.dimmer.core.model.SocialApp

/** The practice apps in `lab/`, which stand in for the real ones on the virtual phone. */
internal fun practicePackages(app: SocialApp): List<String> = listOf("app.dimmer.lab." + app.name.lowercase())

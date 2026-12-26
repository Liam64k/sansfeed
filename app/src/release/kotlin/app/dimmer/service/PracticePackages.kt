package app.dimmer.service

import app.dimmer.core.model.SocialApp

/** Only debug builds know the practice apps. */
internal fun practicePackages(@Suppress("UNUSED_PARAMETER") app: SocialApp): List<String> = emptyList()

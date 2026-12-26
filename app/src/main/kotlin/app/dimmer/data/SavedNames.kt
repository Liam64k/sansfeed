package app.dimmer.data

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp

/** The `@SerialName`, which stays the same if the code is renamed. */
internal val SocialApp.savedName: String get() = SocialApp.serializer().descriptor.getElementName(ordinal)
internal val Section.savedName: String get() = Section.serializer().descriptor.getElementName(ordinal)

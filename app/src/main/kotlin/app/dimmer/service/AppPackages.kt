package app.dimmer.service

import app.dimmer.core.model.SocialApp

/** Which installed packages count as which app. */
internal object AppPackages {
    private val byPackage: Map<String, SocialApp> =
        SocialApp.entries.flatMap { app -> of(app).map { it to app } }.toMap()

    fun of(app: SocialApp): List<String> = app.packages + practicePackages(app)

    fun appOf(packageName: String?): SocialApp? = byPackage[packageName]

    /** The name the screen rules know. Only differs for a practice app. */
    fun realName(packageName: String): String {
        val app = appOf(packageName) ?: return packageName
        return if (packageName in app.packages) packageName else app.packages.first()
    }
}

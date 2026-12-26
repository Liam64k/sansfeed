package app.dimmer.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A social media app Dimmer can control. [packages] lists every package name it ships under. */
@Serializable
enum class SocialApp(val displayName: String, val packages: List<String>) {
    @SerialName("instagram") INSTAGRAM("Instagram", listOf("com.instagram.android")),
    @SerialName("tiktok") TIKTOK("TikTok", listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")),
    @SerialName("youtube") YOUTUBE("YouTube", listOf("com.google.android.youtube")),
    @SerialName("snapchat") SNAPCHAT("Snapchat", listOf("com.snapchat.android")),
    @SerialName("x") X("X", listOf("com.twitter.android")),
    @SerialName("facebook") FACEBOOK("Facebook", listOf("com.facebook.katana")),
    @SerialName("reddit") REDDIT("Reddit", listOf("com.reddit.frontpage")),
    @SerialName("threads") THREADS("Threads", listOf("com.instagram.barcelona")),
    @SerialName("pinterest") PINTEREST("Pinterest", listOf("com.pinterest"));

    val sections: List<Section> get() = Section.entries.filter { it.app == this }

    companion object {
        private val byPackage = entries.flatMap { app -> app.packages.map { it to app } }.toMap()
        fun fromPackage(packageName: String?): SocialApp? = byPackage[packageName]
    }
}

/** A part of an app that can be allowed, delayed or blocked on its own. */
@Serializable
enum class Section(val app: SocialApp, val displayName: String, val isShortVideo: Boolean = false) {
    @SerialName("instagram_feed") INSTAGRAM_FEED(SocialApp.INSTAGRAM, "Home feed"),
    @SerialName("instagram_reels") INSTAGRAM_REELS(SocialApp.INSTAGRAM, "Reels", isShortVideo = true),
    @SerialName("instagram_explore") INSTAGRAM_EXPLORE(SocialApp.INSTAGRAM, "Explore"),
    @SerialName("instagram_stories") INSTAGRAM_STORIES(SocialApp.INSTAGRAM, "Stories"),
    @SerialName("tiktok_feed") TIKTOK_FEED(SocialApp.TIKTOK, "Video feed", isShortVideo = true),
    @SerialName("youtube_shorts") YOUTUBE_SHORTS(SocialApp.YOUTUBE, "Shorts", isShortVideo = true),
    @SerialName("youtube_home") YOUTUBE_HOME(SocialApp.YOUTUBE, "Home feed"),
    @SerialName("snapchat_spotlight") SNAPCHAT_SPOTLIGHT(SocialApp.SNAPCHAT, "Spotlight", isShortVideo = true),
    @SerialName("snapchat_stories") SNAPCHAT_STORIES(SocialApp.SNAPCHAT, "Stories"),
    @SerialName("x_home") X_HOME(SocialApp.X, "Home feed"),
    @SerialName("x_for_you") X_FOR_YOU(SocialApp.X, "For You"),
    @SerialName("x_explore") X_EXPLORE(SocialApp.X, "Explore"),
    @SerialName("x_videos") X_VIDEOS(SocialApp.X, "Video feed", isShortVideo = true),
    @SerialName("facebook_feed") FACEBOOK_FEED(SocialApp.FACEBOOK, "Home feed"),
    @SerialName("facebook_reels") FACEBOOK_REELS(SocialApp.FACEBOOK, "Reels", isShortVideo = true),
    @SerialName("facebook_stories") FACEBOOK_STORIES(SocialApp.FACEBOOK, "Stories"),
    @SerialName("reddit_home") REDDIT_HOME(SocialApp.REDDIT, "Home feed"),
    @SerialName("reddit_popular") REDDIT_POPULAR(SocialApp.REDDIT, "Popular"),
    @SerialName("reddit_videos") REDDIT_VIDEOS(SocialApp.REDDIT, "Video feed", isShortVideo = true),
    @SerialName("threads_home") THREADS_HOME(SocialApp.THREADS, "Home feed"),
    @SerialName("pinterest_home") PINTEREST_HOME(SocialApp.PINTEREST, "Home feed"),
}

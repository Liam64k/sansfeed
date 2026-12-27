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

    /** What the user can choose. */
    val sections: List<Section> get() = allSections.filter { it.partOf == null }
    val allSections: List<Section> get() = Section.entries.filter { it.app == this }

    companion object {
        private val byPackage = entries.flatMap { app -> app.packages.map { it to app } }.toMap()
        fun fromPackage(packageName: String?): SocialApp? = byPackage[packageName]
    }
}

/** What blocking a [Section] means, and how it is offered. */
enum class SectionKind {
    /** A page of the app: Allow or Block. */
    PAGE,
    /** The suggested feed where the app also has one of people you follow. Offered as "Following only". */
    SUGGESTED,
    /** A button in the app's own bar. Offered as hiding it. */
    BUTTON,
}

/** A part of an app that can be blocked on its own. */
@Serializable
enum class Section(
    val app: SocialApp,
    val displayName: String,
    val isShortVideo: Boolean = false,
    val kind: SectionKind = SectionKind.PAGE,
    /** The page this button opens, if Dimmer can recognise that page. While the page is blocked the button does nothing. */
    val opens: Section? = null,
    /** Another place with the same content as this section. It is blocked together with it and never offered on its own. */
    val partOf: Section? = null,
) {
    @SerialName("instagram_feed") INSTAGRAM_FEED(SocialApp.INSTAGRAM, "Home feed"),
    @SerialName("instagram_suggested") INSTAGRAM_SUGGESTED(SocialApp.INSTAGRAM, "Suggested feed", kind = SectionKind.SUGGESTED),
    @SerialName("instagram_reels") INSTAGRAM_REELS(SocialApp.INSTAGRAM, "Reels", isShortVideo = true),
    @SerialName("instagram_reels_button") INSTAGRAM_REELS_BUTTON(SocialApp.INSTAGRAM, "Reels button", kind = SectionKind.BUTTON, opens = INSTAGRAM_REELS),
    @SerialName("instagram_explore") INSTAGRAM_EXPLORE(SocialApp.INSTAGRAM, "Explore"),
    @SerialName("instagram_stories") INSTAGRAM_STORIES(SocialApp.INSTAGRAM, "Stories"),
    @SerialName("instagram_live") INSTAGRAM_LIVE(SocialApp.INSTAGRAM, "Live"),
    @SerialName("instagram_shop") INSTAGRAM_SHOP(SocialApp.INSTAGRAM, "Shop"),
    @SerialName("tiktok_feed") TIKTOK_FEED(SocialApp.TIKTOK, "Video feed", isShortVideo = true),
    @SerialName("tiktok_suggested") TIKTOK_SUGGESTED(SocialApp.TIKTOK, "For You", kind = SectionKind.SUGGESTED),
    @SerialName("tiktok_explore") TIKTOK_EXPLORE(SocialApp.TIKTOK, "Explore"),
    @SerialName("tiktok_live") TIKTOK_LIVE(SocialApp.TIKTOK, "Live"),
    @SerialName("tiktok_shop") TIKTOK_SHOP(SocialApp.TIKTOK, "Shop"),
    @SerialName("youtube_home") YOUTUBE_HOME(SocialApp.YOUTUBE, "Home feed"),
    @SerialName("youtube_suggested") YOUTUBE_SUGGESTED(SocialApp.YOUTUBE, "Suggested videos", kind = SectionKind.SUGGESTED),
    @SerialName("youtube_shorts") YOUTUBE_SHORTS(SocialApp.YOUTUBE, "Shorts", isShortVideo = true),
    @SerialName("youtube_shorts_button") YOUTUBE_SHORTS_BUTTON(SocialApp.YOUTUBE, "Shorts button", kind = SectionKind.BUTTON, opens = YOUTUBE_SHORTS),
    @SerialName("snapchat_spotlight") SNAPCHAT_SPOTLIGHT(SocialApp.SNAPCHAT, "Spotlight", isShortVideo = true),
    @SerialName("snapchat_spotlight_button")
    SNAPCHAT_SPOTLIGHT_BUTTON(SocialApp.SNAPCHAT, "Spotlight button", kind = SectionKind.BUTTON, opens = SNAPCHAT_SPOTLIGHT),
    @SerialName("snapchat_stories") SNAPCHAT_STORIES(SocialApp.SNAPCHAT, "Stories"),
    @SerialName("snapchat_discover") SNAPCHAT_DISCOVER(SocialApp.SNAPCHAT, "Discover"),
    @SerialName("snapchat_discover_tiles") SNAPCHAT_DISCOVER_TILES(SocialApp.SNAPCHAT, "Discover", partOf = SNAPCHAT_DISCOVER),
    @SerialName("snapchat_map") SNAPCHAT_MAP(SocialApp.SNAPCHAT, "Map"),
    @SerialName("snapchat_map_button") SNAPCHAT_MAP_BUTTON(SocialApp.SNAPCHAT, "Map button", kind = SectionKind.BUTTON, opens = SNAPCHAT_MAP),
    @SerialName("x_home") X_HOME(SocialApp.X, "Home feed"),
    @SerialName("x_for_you") X_FOR_YOU(SocialApp.X, "For You", kind = SectionKind.SUGGESTED),
    @SerialName("x_explore") X_EXPLORE(SocialApp.X, "Explore"),
    @SerialName("x_explore_button") X_EXPLORE_BUTTON(SocialApp.X, "Explore button", kind = SectionKind.BUTTON),
    @SerialName("x_videos") X_VIDEOS(SocialApp.X, "Video feed", isShortVideo = true),
    @SerialName("facebook_feed") FACEBOOK_FEED(SocialApp.FACEBOOK, "Home feed"),
    @SerialName("facebook_reels") FACEBOOK_REELS(SocialApp.FACEBOOK, "Reels", isShortVideo = true),
    @SerialName("facebook_reels_button")
    FACEBOOK_REELS_BUTTON(SocialApp.FACEBOOK, "Reels button", kind = SectionKind.BUTTON, opens = FACEBOOK_REELS),
    @SerialName("facebook_stories") FACEBOOK_STORIES(SocialApp.FACEBOOK, "Stories"),
    @SerialName("facebook_marketplace") FACEBOOK_MARKETPLACE(SocialApp.FACEBOOK, "Marketplace"),
    @SerialName("reddit_home") REDDIT_HOME(SocialApp.REDDIT, "Home feed"),
    @SerialName("reddit_suggested") REDDIT_SUGGESTED(SocialApp.REDDIT, "For You", kind = SectionKind.SUGGESTED),
    @SerialName("reddit_popular") REDDIT_POPULAR(SocialApp.REDDIT, "Popular"),
    @SerialName("reddit_videos") REDDIT_VIDEOS(SocialApp.REDDIT, "Video feed", isShortVideo = true),
    @SerialName("threads_home") THREADS_HOME(SocialApp.THREADS, "Home feed"),
    @SerialName("threads_suggested") THREADS_SUGGESTED(SocialApp.THREADS, "For You", kind = SectionKind.SUGGESTED),
    @SerialName("pinterest_home") PINTEREST_HOME(SocialApp.PINTEREST, "Home feed"),
    @SerialName("pinterest_explore") PINTEREST_EXPLORE(SocialApp.PINTEREST, "Explore");

    /** Its sound would go on under a cover. */
    val playsVideo: Boolean get() = isShortVideo || this == TIKTOK_SUGGESTED
}

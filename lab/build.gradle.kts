plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "app.dimmer.lab"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0-lab"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets.getByName("main").assets.srcDir("../app/src/main/res/font")
    flavorDimensions += "social"
    productFlavors {
        create("instagram") { dimension = "social"; applicationId = "com.instagram.android" }
        create("tiktok") { dimension = "social"; applicationId = "com.zhiliaoapp.musically" }
        create("facebook") { dimension = "social"; applicationId = "com.facebook.katana" }
        create("snapchat") { dimension = "social"; applicationId = "com.snapchat.android" }
        create("x") { dimension = "social"; applicationId = "com.twitter.android" }
        create("reddit") { dimension = "social"; applicationId = "com.reddit.frontpage" }
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enable = false }
}

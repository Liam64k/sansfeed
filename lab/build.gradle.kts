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
        listOf("instagram", "youtube", "tiktok", "facebook", "snapchat", "x", "reddit", "pinterest", "threads").forEach { social ->
            create(social) {
                dimension = "social"
                applicationId = "app.dimmer.lab.$social"
                resValue("string", "lab_name", "Lab - " + social.replaceFirstChar { it.uppercase() })
            }
        }
    }
    buildFeatures { resValues = true }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.recyclerview:recyclerview:1.4.0")
}
androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enable = false }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Public GitHub releases the app checks for updates (no token). Override with
// -PupdateRepository=owner/repo, or pass an empty value to build without the updater.
val updateRepository = providers.gradleProperty("updateRepository").orElse("Leonwaar/TvSama").get()
    .also { require(it.isEmpty() || Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+").matches(it)) { "updateRepository invalide : $it" } }
val tmdbReadToken = providers.gradleProperty("tmdbReadToken")
    .orElse(providers.environmentVariable("TMDB_READ_TOKEN"))
    .orElse("")
    .get()
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

// Anonymous usage statistics (UsageStats.kt): the address stays out of the repository, in
// ~/.gradle/gradle.properties (statsEndpoint=https://…/ping) or STATS_ENDPOINT. Empty: nothing is sent.
val statsEndpoint = providers.gradleProperty("statsEndpoint")
    .orElse(providers.environmentVariable("STATS_ENDPOINT"))
    .orElse("")
    .get().trim()
    .also { require(it.isEmpty() || Regex("https://[A-Za-z0-9._~:/?&=%-]+").matches(it)) { "statsEndpoint invalide (https://… attendu)" } }

android {
    namespace = "fr.nekotv"
    compileSdk = 36

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    defaultConfig {
        applicationId = "fr.nekotv"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 23
        targetSdk = 36
        versionCode = 147
        versionName = "v2.0.4"
        buildConfigField("long", "BUILT_AT_MILLIS", "${System.currentTimeMillis()}L")
        buildConfigField("String", "UPDATE_REPOSITORY", "\"$updateRepository\"")
        buildConfigField("String", "TMDB_READ_TOKEN", "\"$tmdbReadToken\"")
        buildConfigField("String", "STATS_ENDPOINT", "\"$statsEndpoint\"")
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
            // Builds de développement : jamais confondus avec une release (v2.0.1-dev).
            versionNameSuffix = "-dev"
        }
        // Projector build: R8-optimised Compose/Media3 (far faster first frame than the
        // unoptimised debug build), unused resources removed, same signing key so it
        // upgrades a debug install in place.
        release {
            signingConfig = signingConfigs.getByName("debugConfig")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // Release: one APK per CPU family (armeabi-v7a/arm64-v8a for projectors and TV boxes,
    // x86_64 for Waydroid/emulators) plus app-universal-release.apk that installs on all of them.
    // Debug keeps the single app-debug.apk that scripts and the docs expect.
    splits {
        abi {
            isEnable = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    testOptions { unitTests.isIncludeAndroidResources = true }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation("org.jsoup:jsoup:1.21.2")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    // libtorrent4j via Maven Central - lecture de torrents en temps réel (local, sans serveur distant)
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-arm:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-x86:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-x86_64:2.1.0-39")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.1")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.08.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform("androidx.compose:compose-bom:2025.08.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test:runner:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(project(":streamflix"))
    implementation("androidx.room:room-runtime:2.7.0-rc01")
    implementation("androidx.room:room-ktx:2.7.0-rc01")
    implementation("com.github.bumptech.glide:glide:5.0.0-rc01")
    implementation("androidx.fragment:fragment-ktx:1.8.6")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation(platform("androidx.compose:compose-bom:2025.08.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.tv:tv-material:1.1.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.8.0+1")
    implementation("com.google.android.gms:play-services-cast-framework:21.4.0")
    implementation("com.google.zxing:core:3.5.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
// Opt-in network audits: ./gradlew ... -PnetworkAudit=true (see AGENTS.md).
tasks.withType<Test>().configureEach {
    systemProperty("tvsama.networkAudit", (project.findProperty("networkAudit") ?: "false").toString())
}

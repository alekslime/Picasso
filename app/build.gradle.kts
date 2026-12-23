// Google's public AdMob test IDs: they only ever serve test ads.
// https://developers.google.com/admob/android/test-ads
val testAdmobAppId = "ca-app-pub-3940256099942544~3347511713"
val testAdmobBannerId = "ca-app-pub-3940256099942544/6300978111"
val webClientIdPlaceholder = "REPLACE_WITH_WEB_CLIENT_ID"

/** A release setting from the environment (CI secrets) or ~/.gradle/gradle.properties. */
fun releaseValue(name: String): String? =
    (System.getenv(name) ?: providers.gradleProperty(name).orNull)?.takeIf { it.isNotBlank() }

val releaseAdmobAppId = releaseValue("PICASSO_ADMOB_APP_ID")
val releaseAdmobBannerId = releaseValue("PICASSO_ADMOB_BANNER_ID")
val releaseWebClientId = releaseValue("PICASSO_GOOGLE_WEB_CLIENT_ID")

/**
 * Version from a release tag like v1.2.3 (PICASSO_VERSION, which release.yml sets from the tag):
 * versionName 1.2.3, versionCode 10203, so every tagged release counts up for Play. Untagged
 * builds stay at 1.0.0 / 1.
 */
val releaseVersion = releaseValue("PICASSO_VERSION")?.removePrefix("v")
val releaseVersionParts = releaseVersion?.let {
    Regex("""(\d+)\.(\d+)\.(\d+)""").matchEntire(it)?.destructured?.toList()?.map(String::toInt)
        ?: throw GradleException("PICASSO_VERSION must look like v1.2.3, got $it")
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.picasso.tracer"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "app.picasso.tracer"
        minSdk = 26
        targetSdk = 36
        versionCode = releaseVersionParts?.let { (major, minor, patch) ->
            require(minor < 100 && patch < 100) { "Minor and patch must stay under 100 for versionCode" }
            major * 10_000 + minor * 100 + patch
        } ?: 1
        versionName = releaseVersion ?: "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // Release signing comes from the environment so no secrets live in the repo.
        // Local dev builds stay unsigned; CI injects PICASSO_KEYSTORE_* secrets.
        // One-time setup: see README "Play Store release signing".
        create("release") {
            val keystoreFile = System.getenv("PICASSO_KEYSTORE_FILE")
            if (!keystoreFile.isNullOrBlank()) {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("PICASSO_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PICASSO_KEY_ALIAS")
                keyPassword = System.getenv("PICASSO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // Debug builds always use test ads: real ad units must never serve to a development build.
        debug {
            manifestPlaceholders["admobAppId"] = testAdmobAppId
            resValue("string", "admob_banner_id", testAdmobBannerId)
            resValue("string", "google_server_client_id", releaseWebClientId ?: webClientIdPlaceholder)
        }
        release {
            // Real IDs come from the environment like the signing key (see docs/MONETIZATION.md).
            // Unsigned local release builds fall back to test IDs; a signed one refuses to
            // (see checkReleaseIds below).
            manifestPlaceholders["admobAppId"] = releaseAdmobAppId ?: testAdmobAppId
            resValue("string", "admob_banner_id", releaseAdmobBannerId ?: testAdmobBannerId)
            resValue("string", "google_server_client_id", releaseWebClientId ?: webClientIdPlaceholder)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Unsigned locally; CI signs with the upload key (see signingConfigs above).
            if (System.getenv("PICASSO_KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // Two editions that install side by side. "pro" ships with Pro already unlocked (no ads, no purchase)
    // under its own package ID; "base" is the normal app where Pro is an in-app purchase.
    flavorDimensions += "edition"
    productFlavors {
        create("base") {
            dimension = "edition"
            buildConfigField("boolean", "PRO_BUILD", "false")
        }
        create("pro") {
            dimension = "edition"
            applicationIdSuffix = ".pro"
            versionNameSuffix = "-pro"
            buildConfigField("boolean", "PRO_BUILD", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        // Monetization libs (billing, identity) ship newer Kotlin metadata than
        // this project's Kotlin 2.0 toolchain. Their APIs are stable plain
        // classes, so reading them is safe; revisit on the next Kotlin bump.
        freeCompilerArgs += "-Xskip-metadata-version-check"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Room writes each database version's schema here; keep them in git so migrations can be checked.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Pin stdlib to the project's Kotlin on EVERY configuration (including the
    // annotation-processor classpaths): monetization libs pull newer stdlibs
    // whose metadata Hilt's processor cannot read. kotlinc itself tolerates
    // the libs via -Xskip-metadata-version-check.
    configurations.all {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin" &&
                requested.name.startsWith("kotlin-stdlib")
            ) {
                useVersion("2.0.21")
                because("Hilt processor maxes out at Kotlin 2.1 metadata")
            }
        }
    }
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.animation)
    implementation(libs.navigation.compose)

    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.video)
    implementation(libs.camerax.view)

    // Timelapse: speeds a finished recording up on save (Transformer re-encodes it).
    implementation(libs.media3.common)
    implementation(libs.media3.effect)
    implementation(libs.media3.transformer)

    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.coil.compose)
    implementation(libs.exifinterface)
    implementation(libs.coroutines.core)
    implementation(libs.datastore.preferences)

    implementation(libs.arcore.core)

    implementation(libs.billing.ktx)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.play.services.ads)
    implementation(libs.user.messaging.platform)
    // Full Guava for ListenableFuture: monetization libs pull the empty
    // listenablefuture stub, which starves CameraX of the class.
    implementation(libs.guava.android)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.compose.ui.test.manifest)
}

// A signed release of the base edition is one headed for Play: stop it if it would ship Google's
// test ad IDs. Pro has no ads, so it doesn't need them.
val checkReleaseIds by tasks.registering {
    val signed = System.getenv("PICASSO_KEYSTORE_FILE") != null
    val missing = listOfNotNull(
        "PICASSO_ADMOB_APP_ID".takeIf { releaseAdmobAppId == null },
        "PICASSO_ADMOB_BANNER_ID".takeIf { releaseAdmobBannerId == null },
    )
    doLast {
        if (signed && missing.isNotEmpty()) {
            throw GradleException(
                "Signed base release would ship test ads. Set ${missing.joinToString()} " +
                    "(see docs/MONETIZATION.md).",
            )
        }
    }
}
tasks.matching { it.name == "preBaseReleaseBuild" }.configureEach { dependsOn(checkReleaseIds) }

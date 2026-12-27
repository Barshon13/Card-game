plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

// Release signing inputs (CI provides these from secrets; see workflow).
val keystorePath = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() } ?: "release-keystore.jks"
val releaseKeystoreFile = file(keystorePath)
val keystorePassword = System.getenv("KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("KEY_ALIAS")
val releaseKeyPassword = System.getenv("KEY_PASSWORD")
val hasReleaseSigning = releaseKeystoreFile.exists() &&
    !keystorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()
val hasGoogleServices = file("google-services.json").exists()

// A release build without signing or google-services.json must FAIL, not
// silently produce an unsigned / Firebase-less artifact that looks
// shippable. Local compile-only checks may opt out explicitly with
// -PallowUnsignedRelease=true (never use that artifact). Debug/unit-test
// tasks and the :admin module are unaffected (only :app Release tasks in
// the graph trigger the check); CI supplies both, so CI stays green.
val allowUnsignedRelease = providers.gradleProperty("allowUnsignedRelease")
    .map { it.toBoolean() }
    .getOrElse(false)
gradle.taskGraph.whenReady {
    val appReleaseTasks = allTasks.filter {
        it.project == project && it.name.contains("Release")
    }
    if (appReleaseTasks.isNotEmpty() && !allowUnsignedRelease) {
        val missing = mutableListOf<String>()
        if (!hasReleaseSigning) {
            missing += "release signing (keystore file + KEYSTORE_PASSWORD/KEY_ALIAS/KEY_PASSWORD)"
        }
        if (!hasGoogleServices) {
            missing += "google-services.json"
        }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Release build blocked: missing " + missing.joinToString(" and ") +
                    ". CI provides these from secrets. For a local compile-only " +
                    "check, re-run with -PallowUnsignedRelease=true (do not ship that artifact).",
            )
        }
    }
}

android {
    namespace = "com.barshon.dak"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.barshon.dak"
        minSdk = 24 // Android 7.0+ (was 26/Android 8; 21 failed CI manifest merge, a dependency needs >21)
        targetSdk = 36
        versionCode = 47
        versionName = "1.3.6"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = keystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            // Play Console native debug symbols (Unity libs): symbols
            // ride inside the AAB, no separate upload, no size cost
            // for users. Barshon's next-update request 2026-12-26.
            ndk {
                debugSymbolLevel = "FULL"
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // Real org.json for JVM unit tests (the Android stub throws); used by
    // RemoteAdsManagerTest to verify fail-closed config parsing (P0-5).
    testImplementation("org.json:json:20240303")

    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.datastore:datastore-preferences:1.1.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    // Firebase BoM, Analytics, Realtime Database, Cloud Messaging & Remote Config
    implementation(platform("com.google.firebase:firebase-bom:33.10.0"))
    implementation("com.google.firebase:firebase-analytics")
    implementation("com.google.firebase:firebase-database")
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-messaging-ktx")
    implementation("com.google.firebase:firebase-config-ktx")
    implementation("com.google.firebase:firebase-appcheck-playintegrity")
    debugImplementation("com.google.firebase:firebase-appcheck-debug")

    // Google Play In-App Updates API (Immediate & Flexible update flows)
    implementation("com.google.android.play:app-update-ktx:2.1.0")
    // app-update-ktx 2.1.0 pulls androidx.fragment:fragment:1.1.0 transitively,
    // which Play Console flags as an outdated SDK. Pin a current fragment so
    // Gradle resolves 1.8.9 in the release runtime instead.
    implementation("androidx.fragment:fragment:1.8.9")

    // Google Nearby Connections for 1-Tap Offline Bluetooth / Nearby (P2P_STAR) multiplayer
    implementation("com.google.android.gms:play-services-nearby:19.3.0")

    // Google Mobile Ads SDK & Google UMP Consent SDK. Real ads stay ON;
    // no test ad unit IDs anywhere in the app.
    implementation("com.google.android.gms:play-services-ads:23.6.0")
    implementation("com.google.android.ump:user-messaging-platform:3.1.0")

    // Unity Ads via AdMob mediation (Barshon approved 2026-12-26).
    // Versions are pinned to the pair Google built/tested against
    // play-services-ads 23.6.0 (adapter 4.13.1.0 / Unity Ads SDK 4.13.1);
    // do not bump one without the matching GMA SDK. No code or manifest
    // entry is needed: the adapter initializes from the Game ID +
    // Placement ID mapping configured in the AdMob mediation group.
    // Until that mapping exists this is inert and AdMob serves as before.
    // Setup steps: docs/UNITY_MEDIATION.md
    implementation("com.unity3d.ads:unity-ads:4.13.1")
    implementation("com.google.ads.mediation:unity:4.13.1.0")

    // Liftoff Monetize (Vungle) via AdMob mediation (Barshon approved
    // 2026-12-26). Adapter 7.4.3.0 is the version Google built/tested
    // against play-services-ads 23.6.0 (Vungle SDK 7.4.3, pulled
    // transitively); do not bump without the matching GMA SDK. No code
    // or manifest entry needed: initializes from App ID + Placement
    // Reference ID mapping in AdMob. Inert until mapping exists.
    implementation("com.google.ads.mediation:vungle:7.4.3.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}

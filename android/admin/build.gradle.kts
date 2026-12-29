plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Dak Admin (com.barshon.dak.admin) — Barshon's private control app.
// NOT for Play Store. Firebase config: add this package as an Android app
// in the Firebase console (project dak-be904), download the updated
// google-services.json (it will contain BOTH packages) and replace the
// GOOGLE_SERVICES_JSON GitHub secret; CI copies it here (see workflow).
// Until then the module still compiles and the app shows a setup screen.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.barshon.dak.admin"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.barshon.dak.admin"
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = "1.6"
    }

    // Reuse the Dak release keystore when CI provides it (decoded to
    // android/app/release-keystore.jks); otherwise debug signing.
    val keystorePassword = System.getenv("KEYSTORE_PASSWORD")
    val releaseKeyAlias = System.getenv("KEY_ALIAS")
    val releaseKeyPassword = System.getenv("KEY_PASSWORD")
    val keystoreCandidates = listOfNotNull(
        System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let { file(it) },
        file("../app/release-keystore.jks"),
        file("release-keystore.jks"),
    )
    val releaseKeystoreFile = keystoreCandidates.firstOrNull { it.exists() }
    val hasReleaseSigning = releaseKeystoreFile != null &&
        !keystorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile!!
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
            // Admin holds the GitHub token flow and Firebase admin
            // access; ship it minified/shrunk like :app instead of
            // plain bytecode. Broad keeps in proguard-rules.pro mirror
            // :app (Firebase reflection), so this is size/obfuscation
            // hardening, not a behaviour change.
            isMinifyEnabled = true
            isShrinkResources = true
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
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    implementation(platform("com.google.firebase:firebase-bom:33.10.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-database")
}

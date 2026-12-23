plugins {
    id("com.android.application")
}

android {
    namespace = "app.mapasenal"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.mapasenal"
        minSdk = 29
        targetSdk = 35
        versionCode = 12
        versionName = "2.0.1"
    }

    // Release signing key: read from environment variables (GitHub Actions secrets).
    // Without them, the release build is signed with the debug key so it can still be installed.
    val releaseKeystore = System.getenv("MAPASENAL_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("MAPASENAL_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MAPASENAL_KEY_ALIAS")
                keyPassword = System.getenv("MAPASENAL_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        encoding = "UTF-8"
    }

    lint {
        // Errors fail the build; warnings are reported but do not.
        abortOnError = true
        checkReleaseBuilds = false
        xmlReport = true
        htmlReport = true
    }
}

dependencies {
    implementation("com.google.ar:core:1.58.0")

    testImplementation("junit:junit:4.13.2")
    // Real org.json for unit tests (android.jar only has stubs).
    testImplementation("org.json:json:20250517")
}

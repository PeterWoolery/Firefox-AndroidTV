import java.util.Properties

plugins {
    id("com.android.application")
}

val versionProps = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}
val mozillaVersion = versionProps.getProperty("mozillaComponentsVersion")
    ?: error("Missing mozillaComponentsVersion in version.properties")
val appCode = versionProps.getProperty("appVersionCode")?.toInt()
    ?: error("Missing appVersionCode in version.properties")

android {
    namespace = "org.firefoxandroidtv.browser"

    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "org.firefoxandroidtv.browser"
        minSdk = 26
        targetSdk = 35
        versionCode = appCode
        versionName = mozillaVersion

        ndk {
            // Nvidia Shield Pro and modern 64-bit Android TV boxes use arm64-v8a
            abiFilters += "arm64-v8a"
        }

        buildConfigField("String", "FIREFOX_VERSION", "\"$mozillaVersion\"")
    }

    signingConfigs {
        val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
        if (!keystorePath.isNullOrBlank() && file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: ""
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseSigning = signingConfigs.findByName("release")
            signingConfig = releaseSigning ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    packaging {
        jniLibs {
            // Compress arm64 native libs inside APK for faster Wi-Fi ADB & GitHub Release downloads
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1"
            )
        }
    }
}

dependencies {
    // Official Mozilla Firefox Stable engine (GeckoView) & Android Components
    implementation("org.mozilla.components:browser-engine-gecko:$mozillaVersion")
    implementation("org.mozilla.components:browser-state:$mozillaVersion")
    implementation("org.mozilla.components:browser-session-storage:$mozillaVersion")
    implementation("org.mozilla.components:concept-engine:$mozillaVersion")
    implementation("org.mozilla.components:concept-fetch:$mozillaVersion")
    implementation("org.mozilla.components:feature-addons:$mozillaVersion")
    implementation("org.mozilla.components:feature-session:$mozillaVersion")
    implementation("org.mozilla.components:feature-tabs:$mozillaVersion")
    implementation("org.mozilla.components:support-ktx:$mozillaVersion")
    implementation("org.mozilla.components:support-webextensions:$mozillaVersion")

    // AndroidX & Kotlin
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}

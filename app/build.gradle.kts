plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.protonvpn"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.protonvpn"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "1.0.5"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    // Fixed debug keystore (app/debug.keystore, standard public debug
    // passwords android/android) so every Actions build signs with the
    // SAME key — a fresh APK then installs over the previous one instead
    // of failing with "package conflicts". This is NOT the release key.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // BuildConfig.VERSION_NAME is shown on the About screen, so the
        // installed app visibly proves which version it is.
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.okhttp)
    implementation(libs.okhttp.dnsoverhttps)
    implementation(libs.wireguard.tunnel)
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.bouncycastle.bcpg)
}

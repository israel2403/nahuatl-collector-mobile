plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "mx.edu.orizaba.nahuatlcorpus.collector"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    compileSdkMinor = libs.versions.android.compileSdkMinor.get().toInt()

    defaultConfig {
        applicationId = "mx.edu.orizaba.nahuatlcorpus.collector"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        manifestPlaceholders["apiBaseUrl"] = "https://nahuatl-api.duckdns.org"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        debug {
            // Local stack: ./gradlew :androidApp:assembleDebug -Pcollector.apiBaseUrl=http://localhost:8088 (after adb reverse tcp:8088 tcp:8088)
            providers.gradleProperty("collector.apiBaseUrl").orNull?.let { manifestPlaceholders["apiBaseUrl"] = it }
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    implementation(project(":composeApp"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.runtime)
}

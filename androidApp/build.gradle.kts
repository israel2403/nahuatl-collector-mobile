import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

val firebase = file("google-services.json").takeIf { it.isFile }?.let { file ->
    val config = JsonSlurper().parse(file) as Map<*, *>
    val project = config["project_info"] as Map<*, *>
    val client = (config["client"] as List<*>).filterIsInstance<Map<*, *>>().single {
        val info = it["client_info"] as Map<*, *>
        val android = info["android_client_info"] as? Map<*, *>
        android?.get("package_name") == "mx.edu.orizaba.nahuatlcorpus.collector"
    }
    val info = client["client_info"] as Map<*, *>
    val key = (client["api_key"] as List<*>).filterIsInstance<Map<*, *>>().first()
    mapOf("fcmAppId" to requireNotNull(info["mobilesdk_app_id"]).toString(),
        "fcmSender" to requireNotNull(project["project_number"]).toString(),
        "fcmProject" to requireNotNull(project["project_id"]).toString(),
        "fcmApiKey" to requireNotNull(key["current_key"]).toString())
}.orEmpty()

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
        for (key in listOf("fcmAppId", "fcmSender", "fcmProject", "fcmApiKey")) {
            manifestPlaceholders[key] = firebase[key] ?: "disabled"
        }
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

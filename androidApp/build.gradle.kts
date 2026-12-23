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

// Release signing: the permanent key lives outside the repo (~/.tepetl), and its path and password come
// from ~/.gradle/gradle.properties (tepetl.release.*). Every update must be signed with this same key.
val releaseStoreFile = providers.gradleProperty("tepetl.release.storeFile").orNull?.takeIf(String::isNotBlank)
val releaseStorePassword = providers.gradleProperty("tepetl.release.storePassword").orNull?.takeIf(String::isNotBlank)
val releaseKeyAlias = providers.gradleProperty("tepetl.release.keyAlias").orNull?.takeIf(String::isNotBlank)

android {
    namespace = "mx.edu.orizaba.nahuatlcorpus.collector"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    compileSdkMinor = libs.versions.android.compileSdkMinor.get().toInt()

    defaultConfig {
        applicationId = "mx.edu.orizaba.nahuatlcorpus.collector"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 3
        versionName = "0.2.1"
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
    signingConfigs {
        if (releaseStoreFile != null && releaseStorePassword != null && releaseKeyAlias != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseStorePassword  // PKCS12: one password
            }
        }
    }
    buildTypes {
        debug {
            // Local stack: ./gradlew :androidApp:assembleDebug -Pcollector.apiBaseUrl=http://localhost:8088 (after adb reverse tcp:8088 tcp:8088)
            providers.gradleProperty("collector.apiBaseUrl").orNull?.let { manifestPlaceholders["apiBaseUrl"] = it }
        }
        release {
            // Shrinking stays off until a release build with R8 has been tested on a phone (serialization, Room).
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Never fall back to the debug key: an APK signed with another key could not update the installed app.
            signingConfig = signingConfigs.findByName("release")
        }
    }
}

gradle.taskGraph.whenReady {
    if (allTasks.any { it.project == project && it.name.contains("Release") && it.name.startsWith("package") } &&
        (releaseStoreFile == null || releaseStorePassword == null || releaseKeyAlias == null)
    ) {
        throw GradleException("Release signing is not configured: set tepetl.release.storeFile, storePassword " +
            "and keyAlias in ~/.gradle/gradle.properties.")
    }
}

dependencies {
    implementation(project(":composeApp"))
    implementation(libs.androidx.activity.compose)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.compose.runtime)
}

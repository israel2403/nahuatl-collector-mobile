rootProject.name = "nahuatl-collector-mobile"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

// Local development against an unreleased nahuatl-shared:
//   ./gradlew <task> -Pnahuatl.shared.local=../../libs/nahuatl-shared
providers.gradleProperty("nahuatl.shared.local").orNull?.let { includeBuild(it) }

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Until GitHub Packages is set up, nahuatl-shared comes from `publishToMavenLocal`.
        mavenLocal { content { includeGroup("mx.edu.orizaba.nahuatlcorpus") } }
        maven {
            name = "nahuatlShared"
            url = uri("https://maven.pkg.github.com/israel2403/nahuatl-shared")
            credentials {
                username = providers.gradleProperty("gpr.user").orElse(providers.environmentVariable("GPR_USER")).orNull
                password = providers.gradleProperty("gpr.key").orElse(providers.environmentVariable("GPR_KEY")).orNull
            }
            content { includeGroup("mx.edu.orizaba.nahuatlcorpus") }
        }
    }
}

include(":composeApp", ":androidApp")

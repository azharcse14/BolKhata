pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("com.android.settings") version "9.5.3" // keep in step with agp in libs.versions.toml
}

// SDK levels for every module.
android {
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    minSdk { version = release(30) }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "BolKhata"
include(":app", ":core:models", ":core:speech", ":core:reply", ":core:session", ":feature:ledger")

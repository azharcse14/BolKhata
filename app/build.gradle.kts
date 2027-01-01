plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.bolkhata.app"

    defaultConfig {
        applicationId = "com.bolkhata.app"
        targetSdk { version = release(37) }
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += "arm64-v8a" }
    }

    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core:models"))
    implementation(project(":core:speech"))
    implementation(project(":core:reply"))
    implementation(project(":core:session"))
    implementation(project(":feature:ledger"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
}

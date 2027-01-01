plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.bolkhata.core.session"
}

dependencies {
    api(project(":core:speech"))

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}

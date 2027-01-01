plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.bolkhata.core.speech"
}

dependencies {
    implementation(libs.tinyasr)
}

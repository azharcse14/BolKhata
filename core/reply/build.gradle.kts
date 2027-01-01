plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.bolkhata.core.reply"
}

dependencies {
    implementation(libs.litertlm)
}

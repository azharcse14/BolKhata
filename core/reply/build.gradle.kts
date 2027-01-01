plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.bolkhata.core.reply"
}

dependencies {
    api(libs.coroutines.android)
    implementation(libs.litertlm)
}

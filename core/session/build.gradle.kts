plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.bolkhata.core.session"
}

dependencies {
    api(project(":core:speech"))
    api(project(":core:reply"))
}

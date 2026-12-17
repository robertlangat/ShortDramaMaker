plugins {
    alias(libs.plugins.sdm.android.library)
    alias(libs.plugins.sdm.android.compose)
}
android { namespace = "com.shortdramamaker.ai.core.media" }
dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    api(libs.media3.exoplayer)
    api(libs.media3.ui)
    implementation(libs.okhttp)
    implementation(libs.androidx.core.ktx)
}

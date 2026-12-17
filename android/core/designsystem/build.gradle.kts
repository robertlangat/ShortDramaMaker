plugins {
    alias(libs.plugins.sdm.android.library)
    alias(libs.plugins.sdm.android.compose)
}
android { namespace = "com.shortdramamaker.ai.core.designsystem" }
dependencies {
    api(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
}
dependencies { androidTestImplementation(libs.androidx.junit) }

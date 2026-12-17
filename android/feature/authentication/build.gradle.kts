plugins { alias(libs.plugins.sdm.android.feature) }
android { namespace = "com.shortdramamaker.ai.feature.authentication" }
dependencies {
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
}

plugins { alias(libs.plugins.sdm.android.feature) }
android { namespace = "com.shortdramamaker.ai.feature.billing" }
dependencies {
    implementation(libs.play.billing)
    implementation(libs.play.ads)
}

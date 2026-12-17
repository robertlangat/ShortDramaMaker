plugins {
    alias(libs.plugins.sdm.android.library)
    alias(libs.plugins.sdm.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}
android {
    namespace = "com.shortdramamaker.ai.core.network"
    buildFeatures.buildConfig = true
}
dependencies {
    api(project(":core:model"))
    implementation(project(":core:common"))
    api(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    api(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.kotlinx.coroutines.play.services)
    testImplementation(libs.okhttp.mockwebserver)
}

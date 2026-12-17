plugins {
    alias(libs.plugins.sdm.android.feature)
    alias(libs.plugins.kotlin.serialization)
}
android { namespace = "com.shortdramamaker.ai.feature.editor" }
dependencies { implementation(project(":core:media")) }

plugins {
    alias(libs.plugins.sdm.android.library)
    alias(libs.plugins.kotlin.serialization)
}
android { namespace = "com.shortdramamaker.ai.core.model" }
dependencies { api(libs.kotlinx.serialization.json) }

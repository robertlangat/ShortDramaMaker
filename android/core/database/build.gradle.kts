plugins {
    alias(libs.plugins.sdm.android.library)
    alias(libs.plugins.sdm.android.hilt)
    alias(libs.plugins.room)
}
android { namespace = "com.shortdramamaker.ai.core.database" }
room { schemaDirectory("$projectDir/schemas") }
dependencies {
    implementation(project(":core:model"))
    api(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    api(libs.datastore.preferences)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.androidx.junit)
}

plugins { alias(libs.plugins.sdm.android.library) }
android { namespace = "com.shortdramamaker.ai.core.domain" }
dependencies {
    api(project(":core:model"))
    api(project(":core:common"))
    implementation("javax.inject:javax.inject:1")
}

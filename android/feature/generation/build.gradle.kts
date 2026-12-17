plugins { alias(libs.plugins.sdm.android.feature) }
android { namespace = "com.shortdramamaker.ai.feature.generation" }
dependencies { implementation(project(":core:media")) }

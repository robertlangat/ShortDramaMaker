plugins { alias(libs.plugins.sdm.android.feature) }
android { namespace = "com.shortdramamaker.ai.feature.characters" }
dependencies { implementation(project(":core:media")) }

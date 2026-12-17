plugins { alias(libs.plugins.sdm.android.feature) }
android { namespace = "com.shortdramamaker.ai.feature.projects" }
dependencies { implementation(project(":core:media")) }

plugins { alias(libs.plugins.sdm.android.feature) }
android { namespace = "com.shortdramamaker.ai.feature.storyboard" }
dependencies { implementation(project(":core:media")) }

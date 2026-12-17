plugins { alias(libs.plugins.sdm.android.feature) }
android { namespace = "com.shortdramamaker.ai.feature.script" }
dependencies { implementation(project(":core:media")) }

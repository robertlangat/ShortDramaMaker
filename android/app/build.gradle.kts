import java.util.Properties

plugins {
    alias(libs.plugins.sdm.android.application)
    alias(libs.plugins.sdm.android.compose)
    alias(libs.plugins.sdm.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

// Firebase config is optional: without google-services.json the app builds and runs in
// developer mode (local sign-in against a dev backend) instead of crashing.
val hasFirebase = file("google-services.json").exists()
if (hasFirebase) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

val signingProps = Properties().apply {
    val f = rootProject.file("keystore.properties") // never committed; see docs/PLAY_PUBLISHING.md
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.shortdramamaker.ai"
    defaultConfig {
        applicationId = "com.shortdramamaker.ai"
        versionCode = 1
        versionName = "1.0.0"
        vectorDrawables.useSupportLibrary = true
        buildConfigField("boolean", "HAS_FIREBASE", hasFirebase.toString())
        // AdMob app id: Google's public sample id until a production id is supplied.
        manifestPlaceholders["admobAppId"] = (findProperty("SDM_ADMOB_APP_ID") as String?)
            ?: "ca-app-pub-3940256099942544~3347511713"
    }
    signingConfigs {
        if (signingProps.isNotEmpty()) create("release") {
            storeFile = file(signingProps.getProperty("storeFile"))
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            // 10.0.2.2 is the host machine from the Android emulator.
            buildConfigField("String", "API_BASE_URL",
                "\"${(findProperty("SDM_API_BASE_URL") as String?) ?: "http://10.0.2.2:8000"}\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "API_BASE_URL",
                "\"${(findProperty("SDM_API_BASE_URL") as String?) ?: "https://api.example.com"}\"")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    buildFeatures.buildConfig = true
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:domain"))
    implementation(project(":core:data"))
    implementation(project(":core:network"))
    implementation(project(":core:database"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:media"))
    listOf("authentication", "home", "script", "characters", "storyboard", "generation", "editor",
        "templates", "projects", "series", "profile", "billing").forEach { implementation(project(":feature:$it")) }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)
    implementation(libs.work.runtime.ktx)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.crashlytics)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso)
}

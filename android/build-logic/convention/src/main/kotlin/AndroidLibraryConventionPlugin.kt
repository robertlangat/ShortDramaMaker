import com.android.build.gradle.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        pluginManager.apply("org.jetbrains.kotlin.android")
        extensions.configure<LibraryExtension> {
            configureKotlinAndroid(this)
            defaultConfig.consumerProguardFiles("consumer-rules.pro")
            testOptions.unitTests.isReturnDefaultValues = true
        }
        dependencies {
            add("implementation", lib("kotlinx-coroutines-android"))
            add("testImplementation", lib("junit"))
            add("testImplementation", lib("kotlinx-coroutines-test"))
            add("testImplementation", lib("mockk"))
            add("testImplementation", lib("turbine"))
        }
    }
}

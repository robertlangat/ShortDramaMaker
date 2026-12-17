import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/** Feature modules: Compose UI + Hilt ViewModels + the core layers they may use. */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("sdm.android.library")
        pluginManager.apply("sdm.android.compose")
        pluginManager.apply("sdm.android.hilt")
        dependencies {
            add("implementation", project(":core:common"))
            add("implementation", project(":core:model"))
            add("implementation", project(":core:domain"))
            add("implementation", project(":core:designsystem"))
            add("implementation", lib("hilt-navigation-compose"))
            add("implementation", lib("androidx-navigation-compose"))
            add("implementation", lib("androidx-lifecycle-runtime-compose"))
            add("implementation", lib("androidx-lifecycle-viewmodel-compose"))
            add("implementation", lib("coil-compose"))
            add("implementation", lib("androidx-activity-compose"))
            add("implementation", lib("androidx-core-ktx"))
            add("androidTestImplementation", lib("androidx-junit"))
        }
    }
}

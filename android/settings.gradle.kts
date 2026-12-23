pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Offline-CBDC"
include(":app")
// Keep network permissions and provider libraries out of the offline simulator.
if (providers.gradleProperty("checkout").isPresent) include(":checkout")

pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Dayflow"
include(":app")
// generates the app's baseline profile and measures start-up (P7); never part of the APK
include(":baselineprofile")

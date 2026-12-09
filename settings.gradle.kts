pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Maven Central throttles Robolectric's very large runtime jars per IP address, which
        // breaks builds on shared CI runners. Google's mirror of Central serves the same files.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            name = "MavenCentralGoogleMirror"
            content { includeGroupByRegex("org\\.robolectric.*") }
        }
        mavenCentral()
    }
}

rootProject.name = "Lucent"
include(":app")

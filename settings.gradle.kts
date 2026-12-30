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
        mavenCentral()
        maven("https://jitpack.io")
    }
}

rootProject.name = "BoomingMusic"
include(":app")
// Moduli di AntennaPod, copiati senza modifiche: vedi docs/podcast.md
include(
    ":antennapod:model",
    ":antennapod:event",
    ":antennapod:system",
    ":antennapod:parser:feed",
    ":antennapod:parser:media",
    ":antennapod:storage:database",
    ":antennapod:storage:preferences",
    ":antennapod:storage:importexport",
    ":antennapod:net:common",
    ":antennapod:net:ssl",
    ":antennapod:net:sync:service-interface",
    ":antennapod:net:download:service-interface",
    ":antennapod:ui:app-start-intent"
)

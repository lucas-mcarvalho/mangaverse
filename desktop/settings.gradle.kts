pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google()
        // stub do Android usado pelo AndroidCompat (publicado pelo próprio projeto Suwayomi)
        maven(url = "https://github.com/Suwayomi/Suwayomi-Server/raw/android-jar/") {
            content { includeModule("com.github.Suwayomi", "android-jar") }
        }
        maven(url = "https://www.jitpack.io")
    }
}
rootProject.name = "MangaVerseDesktop"
include(":androidcompat", ":app")

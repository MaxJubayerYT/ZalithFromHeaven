pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
    }
}

// Auto-provision the Java 8 toolchain required by :jre_lwjgl3glfw when no
// local JDK 8 is installed (e.g. CI runners that only provide JDK 17).
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.8.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

rootProject.name = "Zalith Launcher"
include(":jre_lwjgl3glfw")
include(":ZalithLauncher")

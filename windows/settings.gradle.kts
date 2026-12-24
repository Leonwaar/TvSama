// TvSama pour Windows : build autonome, sans le plugin Android. Il compile les mêmes sources
// Kotlin que l'application (../app) et que ses fournisseurs (../streamflix), avec une couche
// de compatibilité Android pour le bureau (src/main/kotlin/android, androidx…).
pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "TvSama-Windows"

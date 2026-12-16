pluginManagement {
    repositories {
        google()
        mavenCentral()
        // Tesseract4Android 4.9.0 is published through JitPack.
        maven {
            url = uri("https://jitpack.io")
        }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Runtime libraries are resolved here; pluginManagement repositories do not apply.
        maven {
            url = uri("https://jitpack.io")
        }
    }
}

rootProject.name = "Chaldea-OCR"
include(":chaldea-ocr", ":chaldea-ocr-paddle", ":chaldea-ocr-demo", ":chaldea-translation")

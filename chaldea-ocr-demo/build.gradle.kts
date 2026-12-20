plugins { id("com.android.application") }

android {
    namespace = "dev.chaldea.ocr.demo"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.chaldea.ocr.demo"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.2.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":chaldea-ocr-paddle"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

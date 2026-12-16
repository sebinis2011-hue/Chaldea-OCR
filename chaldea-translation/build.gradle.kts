plugins { id("com.android.library") }

android {
    namespace = "dev.chaldea.translation"
    compileSdk = 36
    ndkVersion = "27.2.12479018"
    defaultConfig {
        minSdk = 26
        aarMetadata { minCompileSdk = 26 }
        consumerProguardFiles("consumer-rules.pro")
        // First device-test target is the user's ARM64 Android phone.
        // Avoid duplicating the large llama.cpp native build for an emulator ABI.
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild {
            cmake { cppFlags += "-std=c++17" }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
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
    api(project(":chaldea-ocr"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

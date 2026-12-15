plugins {
    id("com.android.library")
}

android {
    namespace = "dev.chaldea.ocr.mlkit"
    compileSdk = 36

    defaultConfig {
        minSdk = 23
        aarMetadata {
            minCompileSdk = 23
        }
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":chaldea-ocr"))
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
    implementation("com.google.android.gms:play-services-tasks:18.2.0")
}

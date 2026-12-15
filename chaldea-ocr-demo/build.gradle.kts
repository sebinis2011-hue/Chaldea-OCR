plugins { id("com.android.application") }

android {
    namespace = "dev.chaldea.ocr.demo"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.chaldea.ocr.demo"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    // This signed release variant is a CI/device-test artifact only. It uses the\n    // debug certificate so it can be installed without a maintainer release key.\n    buildTypes {\n        getByName("release") {\n            signingConfig = signingConfigs.getByName("debug")\n            isMinifyEnabled = false\n        }\n    }\n\n    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":chaldea-ocr-paddle"))
    implementation(project(":chaldea-translation"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

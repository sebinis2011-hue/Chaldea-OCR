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
        // The first installable build targets the ARM64 Android device.
        // This avoids packaging a duplicate x86_64 native runtime.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // CI/device-test artifact only: use the debug certificate, not a release key.
    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}


dependencies {
    implementation(project(":chaldea-ocr-paddle"))
    implementation(project(":chaldea-translation"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

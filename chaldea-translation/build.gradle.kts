plugins { id("com.android.library") }

android {
    namespace = "dev.chaldea.translation"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        aarMetadata { minCompileSdk = 26 }
        consumerProguardFiles("consumer-rules.pro")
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

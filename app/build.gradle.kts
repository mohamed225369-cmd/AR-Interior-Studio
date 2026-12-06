plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.interior.studio"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.interior.studio"
        minSdk = 29
        targetSdk = 35
        versionCode = 8
        versionName = "0.6.1"
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    lint { abortOnError = true; checkReleaseBuilds = true }
}
dependencies {
    implementation("com.google.ar:core:1.48.0")
    implementation("androidx.core:core:1.15.0")
    implementation("com.google.ai.edge.litert:litert:1.4.2")
    testImplementation("junit:junit:4.13.2")
}

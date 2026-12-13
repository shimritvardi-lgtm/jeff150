plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.jeff.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jeff.assistant"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "JEFF_WEB_URL", "\"https://ais-dev-xpxhjjkdoyz7u24yfdexx3-1033570669393.europe-west2.run.app\"")
        buildConfigField("String", "JEFF_WS_URL", "\"wss://ais-dev-xpxhjjkdoyz7u24yfdexx3-1033570669393.europe-west2.run.app/ws/jeff\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}

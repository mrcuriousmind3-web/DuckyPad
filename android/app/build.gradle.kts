plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    dependencies {
        implementation("com.squareup.okhttp3:okhttp:4.12.0")
    }
}

android {
    namespace = "com.mrcuriousmind.duckypad"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mrcuriousmind.duckypad"
        minSdk = 23
        targetSdk = 34
        versionCode = 2
        versionName = "1.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

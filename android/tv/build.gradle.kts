plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val sharedResDir = layout.buildDirectory.dir("generated/sharedRes")

val syncSharedIcons by tasks.registering(Copy::class) {
    from("../app/src/main/res/drawable-nodpi/duckypad_icon.png") {
        into("drawable-nodpi")
    }
    from("../app/src/main/res/mipmap-nodpi/ic_launcher.png") {
        into("mipmap-nodpi")
    }
    into(sharedResDir)
}

android {
    namespace = "com.mrcuriousmind.duckypad.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mrcuriousmind.duckypad.tv"
        minSdk = 24
        targetSdk = 34
        versionCode = 2
        versionName = "2.3.0"

        externalNativeBuild {
            cmake {
                cFlags("-O2", "-Wall", "-Wextra")
            }
        }
    }

    buildFeatures {
        aidl = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    sourceSets {
        getByName("main") {
            assets.srcDirs("src/main/assets", "../../wwwroot")
            res.srcDirs("src/main/res", sharedResDir)
        }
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
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}

tasks.configureEach {
    if (name == "preBuild" || name.endsWith("SourceSetPaths") || name.endsWith("Resources")) {
        dependsOn(syncSharedIcons)
    }
}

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
        minSdk = 23
        targetSdk = 34
        versionCode = 1
        versionName = "2.0.0"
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

tasks.configureEach {
    if (name == "preBuild" || name.endsWith("SourceSetPaths") || name.endsWith("Resources")) {
        dependsOn(syncSharedIcons)
    }
}

import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
}

val signingProps = Properties().apply {
    val f = rootProject.file("../signing/wristhub.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// agconnect-services.json lives in git-ignored ../signing; copy it next to the module for the build.
val agc = rootProject.file("../signing/agconnect-services.json")
if (agc.exists()) agc.copyTo(file("agconnect-services.json"), overwrite = true)

android {
    namespace = "ua.wristhub"
    compileSdk = 35

    defaultConfig {
        applicationId = "ua.wristhub"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }

    signingConfigs {
        create("hub") {
            storeFile = rootProject.file("../signing/" + signingProps.getProperty("storeFile", "wristhub.jks"))
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("hub") }
        getByName("release") {
            signingConfig = signingConfigs.getByName("hub")
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core"))
    implementation("com.huawei.hms:wearengine:5.0.3.302")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("androidx.work:work-runtime:2.9.1")
}

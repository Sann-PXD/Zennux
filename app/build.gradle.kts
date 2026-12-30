import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Font pixel diunduh otomatis saat build
val pixel = file("src/main/assets/pixel.ttf")
if (!pixel.exists()) {
    pixel.parentFile.mkdirs()
    val bytes = URI("https://cdn.jsdelivr.net/gh/IdreesInc/Monocraft@main/dist/Monocraft-ttf/Monocraft.ttf")
        .toURL().readBytes()
    pixel.writeBytes(bytes)
}

android {
    namespace = "com.zenn.zennmux"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.zenn.zennmux"
        minSdk = 24
        targetSdk = 28
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = property("VERSION_NAME") as String
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        create("stable") {
            storeFile = file("zenn-release.jks")
            storePassword = "zennmanager"
            keyAlias = "zenn"
            keyPassword = "zennmanager"
        }
    }
    buildTypes { release { signingConfig = signingConfigs.getByName("stable") } }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { jniLibs { useLegacyPackaging = true } }
    lint { checkReleaseBuilds = false }
}
dependencies {
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.material3:material3:1.2.1")
    implementation("com.github.termux.termux-app:terminal-view:v0.118.0")
    implementation("com.github.termux.termux-app:terminal-emulator:v0.118.0")
}
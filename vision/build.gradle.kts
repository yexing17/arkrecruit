plugins {
    alias(libs.plugins.android.library)
    // AGP 9 内置 Kotlin，无需 kotlin-android 插件
}

android {
    namespace = "com.arkrecruit.vision"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core"))
    implementation(libs.mlkit.text.recognition.chinese)
    testImplementation(libs.junit)
}

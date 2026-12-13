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
    // M4 实时帧分析直接消费 CameraX 的 ImageProxy（Y 平面检测 + toBitmap OCR 快照）
    implementation(libs.androidx.camera.core)
    testImplementation(libs.junit)
}

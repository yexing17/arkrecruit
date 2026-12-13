plugins {
    alias(libs.plugins.android.application)
    // AGP 9 内置 Kotlin，不再需要 org.jetbrains.kotlin.android；
    // compose 编译器插件仍然需要，它的版本同时锚定 KGP 版本
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.arkrecruit.camera"
    // minor API level 写法（AGP 8.13+）：compose 1.13 要求 compileSdk >= 37.1
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.arkrecruit.camera"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-m0"

        // 只打 arm64：ML Kit 模型 + CameraX 已占大头，控制体积
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        // jvmTarget 自动跟随 targetCompatibility，无需另配
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf("META-INF/DEPENDENCIES")
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":vision"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
}

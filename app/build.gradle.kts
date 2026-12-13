import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    // AGP 9 内置 Kotlin，不再需要 org.jetbrains.kotlin.android；
    // compose 编译器插件仍然需要，它的版本同时锚定 KGP 版本
    alias(libs.plugins.kotlin.compose)
}

// 签名配置，按优先级取（都没有则 release 不签名，贡献者也能完整构建）：
//   1. 环境变量 ARKRECRUIT_SIGNING_PROPERTIES 指向的 properties 文件
//   2. 仓库根的 signing.properties（已 gitignore，可以是符号链接）
// properties 内容：storeFile / storePassword / keyAlias / keyPassword
// 注意：脚本里 `java` 会被 Gradle 的 JavaPluginExtension 遮蔽，
// 不能用 java.io.File 全限定名 —— 用 kotlin 的 File（kotlin.io 默认导入）。
val signingPropsFile: java.io.File? = sequenceOf(
    System.getenv("ARKRECRUIT_SIGNING_PROPERTIES")?.takeIf { it.isNotBlank() }?.let(::File),
    rootProject.file("signing.properties"),
).firstOrNull { it != null && it.exists() }
val signingProps = Properties().apply {
    signingPropsFile?.inputStream()?.use { load(it) }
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
        versionCode = 7
        versionName = "0.4.0-m4"

        // 只打 arm64：ML Kit 模型 + CameraX 已占大头，控制体积
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (signingPropsFile != null) {
            create("release") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (signingPropsFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    implementation(libs.androidx.exifinterface)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
}

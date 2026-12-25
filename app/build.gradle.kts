plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 发布签名从环境变量读取；未配置时（例如本地或未加 secrets 的 CI）退回 debug 签名，
// 确保 assembleRelease 仍能产出可安装的 APK。
val keystorePath = System.getenv("SITRIGHT_KEYSTORE_PATH")
val keystorePassword = System.getenv("SITRIGHT_KEYSTORE_PASSWORD")
val keyAliasEnv = System.getenv("SITRIGHT_KEY_ALIAS")
val keyPasswordEnv = System.getenv("SITRIGHT_KEY_PASSWORD")
val hasReleaseKeystore = listOf(keystorePath, keystorePassword, keyAliasEnv, keyPasswordEnv)
    .all { !it.isNullOrBlank() }

val appVersionName = providers.gradleProperty("appVersionName").orElse("0.1.0")
val appVersionCode = providers.gradleProperty("appVersionCode").orElse("1")

android {
    namespace = "com.sitright.app"
    compileSdk = 37
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.sitright.app"
        minSdk = 29
        targetSdk = 37
        versionCode = appVersionCode.get().toInt()
        versionName = appVersionName.get()
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(keystorePath!!)
                storeType = System.getenv("SITRIGHT_STORE_TYPE") ?: "PKCS12"
                storePassword = keystorePassword
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                logger.warn("SITRIGHT_KEYSTORE_* is not configured; release APK falls back to the debug keystore.")
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.mediapipe.tasks.vision)

    testImplementation(libs.junit)
}
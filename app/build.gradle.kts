plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.wwmm.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.wwmm.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "2.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    // Compose（版本由 BOM 统一管理）
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.documentfile)

    // mod.json 与配置的 JSON 序列化
    implementation(libs.kotlinx.serialization.json)

    // root shell（topjohnwu libsu）
    implementation(libs.libsu.core)

    // zip / 7z 解压（commons-compress 及其必需依赖；7z LZMA2 需要 xz）
    implementation(libs.commons.compress)
    implementation(libs.commons.io)
    implementation(libs.commons.lang3)
    implementation(libs.commons.codec)
    implementation(libs.lzma.xz)

    // RAR 解压（junrar 8.x，纯 Java，支持 RAR4/RAR5；加密 RAR 不支持——导入无密码输入）
    implementation(libs.junrar)

    // MOD 预览图 preview.png
    implementation(libs.coil.compose)

    // Xposed API（仅编译期，运行时由 LSPosed 提供，不打包进 APK）。
    // 注意：api:82 的 jar 不含 de.robv.android.xposed.AndroidAppHelper（CI 编译已验证，
    // 其余 XposedBridge/XposedHelpers/XC_MethodHook 等均在），因此 MainHook 用
    // ActivityThread 反射自行实现 currentApplication()，不再引用该类。
    compileOnly("de.robv.android.xposed:api:82")
}

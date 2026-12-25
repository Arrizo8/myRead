import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/**
 * 发布签名：从根目录 keystore.properties 读取（不入库，见 .gitignore）。
 * 缺失时 release 仍然可构建（未签名），因此不影响日常 debug 开发。
 *
 * keystore.properties 内容：
 *   storeFile=myread-release.jks
 *   storePassword=***
 *   keyAlias=myread
 *   keyPassword=***
 */
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

val updateRepository = providers.gradleProperty("myread.updateRepository").orElse("").get().trim()
require(updateRepository.isEmpty() ||
    updateRepository.matches(Regex("[A-Za-z0-9][A-Za-z0-9-]*/[A-Za-z0-9_-][A-Za-z0-9_.-]*"))
) {
    "myread.updateRepository 应为 GitHub 的 owner/repo"
}
val updateFeed = if (updateRepository.isEmpty()) "" else
    "https://github.com/$updateRepository/releases/latest/download/update.json"
val updateMirrors = providers.gradleProperty("myread.updateManifestMirrors").orElse("").get()
    .split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
require(updateMirrors.size <= 8 && updateMirrors.all {
    val uri = URI(it)
    uri.scheme == "https" && !uri.host.isNullOrEmpty() && uri.userInfo == null && uri.fragment == null
}) { "myread.updateManifestMirrors 最多支持 8 个 HTTPS 清单地址" }

android {
    namespace = "com.huqp.read"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.huqp.read"
        // htmlunit-core-js（Rhino fork）使用 MethodHandle.invoke，D8 要求 minSdk >= 26（legadoT 同款约束）
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateFeed\"")
        buildConfigField("String", "UPDATE_MANIFEST_MIRRORS", "\"${updateMirrors.joinToString(",")}\"")
    }

    signingConfigs {
        if (keystoreProps.getProperty("storeFile").isNullOrBlank()) {
            logger.lifecycle("[signing] 未找到 keystore.properties，release 构建不签名")
        } else {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8 代码瘦身 + 资源收缩；keep 规则见 proguard-rules.pro（底本 legadoT）
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            // engine 依赖（hutool 等）与既有依赖的 jar 元数据在合并时冲突
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/*.SF"
            excludes += "META-INF/*.DSA"
            excludes += "META-INF/*.RSA"
            excludes += "META-INF/AL2.0"
            excludes += "META-INF/LGPL2.1"
        }
    }
}

dependencies {
    implementation(project(":engine"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.okhttp)
    implementation(libs.gson)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.room.runtime)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

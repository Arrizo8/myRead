plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.ksp)
}

android {
    namespace = "io.legado.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // htmlunit-core-js 需要 MethodHandle.invoke（API 26+），见 app 同款注释
        minSdk = 26
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

// Room schema 导出（classic 同款 KSP 参数）
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.expandProjection", "true")
}

dependencies {
    // JS 引擎（com.script JSR-223 包装层 + htmlunit Rhino fork）
    implementation(project(":rhino"))

    // 规则解析（jsoup 必须锁 1.16.2，新版破坏性变更见 legadoT toml 注释）
    implementation(libs.engine.jsoup)
    implementation(libs.engine.json.path)
    implementation(libs.engine.jsoupxpath)

    // 网络 + 序列化
    implementation(libs.okhttp)
    implementation(libs.gson)

    // 协程
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    // Room（独立 legado.db 存储）
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // 其他
    implementation(libs.commons.text)
    implementation(libs.kotlin.reflect)
    implementation(libs.hutool.crypto)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.preference.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidsvg)
    implementation(libs.quick.chinese.transfer.core)
    implementation(libs.renderscript.toolkit)

    testImplementation(libs.junit)
}

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.script"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // htmlunit-core-js 需要 MethodHandle.invoke（API 26+）
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    // HtmlUnit 维护的 Rhino fork（ES6+ 支持），版本对齐 legadoT（其 -legado.3 定制版未公开发布，取基础版 5.3.0）
    api(libs.mozilla.rhino)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.okhttp)
    implementation(libs.androidx.collection)
}

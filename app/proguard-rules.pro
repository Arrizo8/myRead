# ============================================================================
# myRead R8 混淆规则
# 底本来自 E:\Projects\Read\legadoT\app\proguard-rules.pro（engine 模块与其同源），
# 按本工程实际类目裁剪：
#   - 删除本工程不存在的类：AnalyzeRuleAndroidDelegate / AnalyzeUrlAndroidDelegate、
#     HighlightStyle、CachedExploreBooks、BottomWebViewDialog、SourceCallbackJsExtensions、
#     TaskCookieStore、api.ReturnData、fr.acinq.secp256k1
#   - 删除未引入依赖的规则：LiveEventBus、markwon、ExoPlayer、Cronet、MCP SDK、ktor、
#     documentfile 反射构造、okhttp/okio 整包 keep（okhttp 5.x 自带 consumer 规则）
# ============================================================================

# ---------- 通用 ----------
-dontusemixedcaseclassnames
-verbose
-keepattributes *Annotation*,InnerClasses,Signature
# 保留行号，配合 mapping.txt 线上崩溃可还原到源码行
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-flattenpackagehierarchy

# release 包剔除 Log 调用
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int i(...);
    public static int w(...);
    public static int d(...);
    public static int e(...);
}

# ---------- JS 引擎反射调用面（书源 JS 脚本按名调用这些类，不可改名/删除） ----------
-keep class * extends io.legado.app.help.JsExtensions {*;}
-keep class io.legado.app.help.JsExtensions { *; }
-keep class io.legado.app.help.JsExtensions$* { *; }
-keep class io.legado.app.help.JsEncodeUtils { *; }
-keep class io.legado.app.help.JsEncodeUtils$* { *; }
-keep class io.legado.app.help.crypto.** { *; }
-keep class io.legado.app.utils.MD5Utils { *; }
-keep class io.legado.app.help.CacheManager { *; }
-keep class io.legado.app.help.CacheManager$* { *; }
-keep class io.legado.app.help.http.CookieStore { *; }
-keep interface io.legado.app.help.http.api.CookieManagerInterface { *; }
-keep class io.legado.app.model.analyzeRule.AnalyzeRule { *; }
# Gson 按字段名解析 UrlOption JSON（纯反射 DTO）
-keep class io.legado.app.model.analyzeRule.AnalyzeUrl$UrlOption { *; }
-keep class **.help.http.StrResponse {*;}

# ---------- Rhino（htmlunit-core-js fork）+ JSR-223 包装层 ----------
-keep class !org.htmlunit.corejs.javascript.ast.**,
    !org.htmlunit.corejs.javascript.xml.**,
    !org.htmlunit.corejs.javascript.commonjs.**,
    !org.htmlunit.corejs.javascript.optimizer.**,
    !org.htmlunit.corejs.javascript.serialize.**,
    !org.htmlunit.corejs.javascript.tools.**,
    org.htmlunit.corejs.javascript.** { *; }
-keep class com.script.** { *; }
-dontwarn org.htmlunit.corejs.javascript.engine.RhinoScriptEngineFactory
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**

# ---------- 解析库 ----------
# jsoup：书源 JS 可能经 Packages.org.jsoup.* 按名调用，整包保留
-keep class org.jsoup.** {*;}
-dontwarn org.jspecify.annotations.NullMarked
# json-path：规则引擎与脚本使用
-keep class com.jayway.jsonpath.* {*;}
# JsoupXpath：实现类经 ServiceLoader 反射发现，保留类型但允许改名
-keep,allowobfuscation class * implements org.seimicrawler.xpath.core.AxisSelector{*;}
-keep,allowobfuscation class * implements org.seimicrawler.xpath.core.NodeTest{*;}
-keep,allowobfuscation class * implements org.seimicrawler.xpath.core.Function{*;}

# ---------- 数据模型（Gson 按字段名反序列化 / Room 实体） ----------
-keep class **.data.entities.** {*;}
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# ---------- JNI（renderscript-toolkit 按符号静态绑定，防改名） ----------
-keepclasseswithmembernames class * { native <methods>; }

# ---------- 堆栈可读性 ----------
-keepnames class * extends java.lang.Throwable
-keepclassmembernames,allowobfuscation class * extends java.lang.Throwable{*;}

# ---------- 可选依赖 dontwarn ----------
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn cn.hutool.**

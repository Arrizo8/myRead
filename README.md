# MyRead · 黄金屋

黄金屋是一款使用 Kotlin 和 Jetpack Compose 开发的 Android 阅读器。可以在书架导入本地 TXT、搜索在线小说和漫画，在书源页导入、管理和校验 Legado 书源。阅读在线小说时可以切换书源。

## 项目结构

[settings.gradle.kts](settings.gradle.kts) 注册了三个模块，依赖关系为 `app → engine → rhino`。

| 路径 | 用途 |
| --- | --- |
| [app/](app/) | Android 应用，包含书架、阅读器、本地导入、书源管理和应用内更新 |
| [engine/](engine/) | Legado 书源引擎，负责搜索、规则解析、网络请求、章节缓存和 Room 数据库 |
| [rhino/](rhino/) | 封装 Rhino，执行书源规则中的 JavaScript 脚本 |
| [gradle/](gradle/) | Gradle Wrapper、构建用 JVM 配置和依赖版本管理 |

开发进度、技术约定和历史验收记录见 [READER_PLAN.md](READER_PLAN.md)。

### 应用源码

以下路径相对于 [app/src/main/java/com/huqp/read/](app/src/main/java/com/huqp/read/)。

| 路径 | 用途 |
| --- | --- |
| `MyReadApp.kt` | 应用启动时初始化书源引擎 |
| `MainActivity.kt`、`MainScreen.kt` | 管理全屏页面跳转和书架、书源、设置三个主标签页 |
| `bookshelf/`、`bookdetail/` | 书架、搜书、搜索结果和书籍详情 |
| `source/` | 书源管理、校验结果、书源广场及内置合集列表 |
| `localimport/` | 选择并导入本地 TXT 文件 |
| `reader/library/` | 本地书库、TXT 编码检测与分章、在线书籍加载和换源 |
| `reader/model/`、`reader/pagination/` | 阅读数据模型、正文排版和分页 |
| `reader/ui/` | 小说与漫画阅读页面、目录、翻页动画和换源面板 |
| `reader/prefs/` | 通过 DataStore 保存阅读进度和偏好 |
| `settings/` | 应用设置页面 |
| `ui/` | 公共组件、配色、主题和字体样式 |
| `update/` | 检查新版本、下载和校验 APK、调用系统安装器 |

应用图标和名称等资源位于 [app/src/main/res/](app/src/main/res/)。本地 TXT 由 [BookLibrary.kt](app/src/main/java/com/huqp/read/reader/library/BookLibrary.kt) 和 [TxtImporter.kt](app/src/main/java/com/huqp/read/reader/library/TxtImporter.kt) 处理。在线书籍通过 [LegadoEngine.kt](engine/src/main/java/io/legado/app/LegadoEngine.kt) 调用书源引擎。

## 构建与测试

构建需要 JDK 17 和 Android SDK Platform 37，应用最低支持 Android 8.0（API 26）。可用 Android Studio 打开项目根目录并同步 Gradle。本机 SDK 路径可在 `local.properties` 中通过 `sdk.dir` 指定。

在项目根目录用 PowerShell 构建调试包。

```powershell
.\gradlew.bat :app:assembleDebug
```

调试包输出到 `app/build/outputs/apk/debug/app-debug.apk`。

| 测试 | PowerShell 命令 | 覆盖内容 |
| --- | --- | --- |
| [本地单元测试](app/src/test/) | `.\gradlew.bat :app:testDebugUnitTest` | 搜索状态、换源章节匹配、TXT 读取、分页和阅读位置 |
| [设备测试](app/src/androidTest/) | `.\gradlew.bat :app:connectedDebugAndroidTest` | 章节缓存、旧版 TXT 目录索引和书源启用状态，需连接设备或启动模拟器 |

## 正式构建与应用内更新

发布新版本前，在 [app/build.gradle.kts](app/build.gradle.kts) 中递增 `versionCode` 并更新 `versionName`。应用内更新地址 `myread.updateManifestUrl` 默认为空。如需启用更新，请在 [gradle.properties](gradle.properties) 中填写更新清单地址后重新构建。清单示例见 [UpdateManifest.kt](app/src/main/java/com/huqp/read/update/UpdateManifest.kt)。

```powershell
.\gradlew.bat :app:assembleRelease
```

Release 构建从根目录的 `keystore.properties` 读取签名配置，产物位于 `app/build/outputs/apk/release/`。

- 签名配置有效时生成 `app-release.apk`。
- 配置文件缺失或 `storeFile` 为空时生成 `app-release-unsigned.apk`。
- 已指定 `storeFile` 但签名库或密码无效时，构建会失败。

## 版本管理与本机文件

- 保留源码、资源、测试和 [Gradle Wrapper](gradle/wrapper/)（含 JAR）。[engine/schemas/](engine/schemas/) 保存各版本的 Room 数据库结构快照，迁移代码见 [DatabaseMigrations.kt](engine/src/main/java/io/legado/app/data/DatabaseMigrations.kt)。
- **正式签名库 `1myread` 和 `keystore.properties` 请妥善保管并单独备份，切勿提交到 Git。** 后续覆盖升级需要沿用原签名。
- [`.gitignore`](.gitignore) 已排除本机 SDK 配置、签名文件、各模块的 `build/`、`.gradle/`、`.gradle-home/`、`.kotlin/` 和个人 IDE 状态等文件。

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
| [`update/`](app/src/main/java/com/huqp/read/update/) | 检查版本、下载安装包、校验文件和签名、调用 Android 安装器 |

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
| [本地单元测试](app/src/test/) | `.\gradlew.bat :app:testDebugUnitTest` | 搜索状态、换源章节匹配、TXT 读取、分页、阅读位置及应用更新 |
| [设备测试](app/src/androidTest/) | `.\gradlew.bat :app:connectedDebugAndroidTest` | 章节缓存、旧版 TXT 目录索引和书源启用状态，需连接设备或启动模拟器 |

## 正式构建

正式版通过 [Arrizo8/myRead 的 GitHub Releases](https://github.com/Arrizo8/myRead/releases) 分发。发布后续版本前，在 [app/build.gradle.kts](app/build.gradle.kts) 中递增 `versionCode` 并更新 `versionName`。仅构建带更新地址的正式包可运行以下命令，准备发版时则直接使用下方的发布脚本。

```powershell
.\gradlew.bat :app:assembleRelease '-Pmyread.updateRepository=Arrizo8/myRead'
```

Release 构建从根目录的 `keystore.properties` 读取签名配置，产物位于 `app/build/outputs/apk/release/`。

- 签名配置有效时生成 `app-release.apk`。
- 配置文件缺失或 `storeFile` 为空时生成 `app-release-unsigned.apk`。
- 已指定 `storeFile` 但签名库或密码无效时，构建会失败。

## 应用内更新与发布

**更新地址在构建时传入。** 发布脚本默认使用 `Arrizo8/myRead`，应用从 `https://github.com/Arrizo8/myRead/releases/latest/download/update.json` 检查更新。首次发布包含 `update.json` 的正式 Release 后，该地址才可用。

安装过未配置更新地址的版本时，请先用同包名（`com.huqp.read`）、同正式签名的新包手动覆盖安装一次，保留应用数据。此后可在「设置 → 检查更新」中升级。

直接用 Gradle 构建时如省略 `-Pmyread.updateRepository`，应用不会自动检查更新，手动检查会提示未配置。可在正式构建命令中追加 `'-Pmyread.updateManifestMirrors=https://cdn.example.org/myread/update.json'`，多个备用清单地址用英文逗号分隔。

### 生成发布文件

[发布脚本](tools/publish-update.ps1) 可以直接完成构建和打包。默认只在本地准备文件，无需 GitHub CLI。

```powershell
.\tools\publish-update.ps1 -Changelog '优化阅读体验，修复部分书源问题'
```

脚本会核对签名、包名、版本和更新地址。已构建相同配置的正式包时可用 `-SkipBuild`。同一版本号已有不同内容的 APK 时脚本会停止，避免误覆盖。多行说明可改用 `-ChangelogFile .\changelog.txt` 读取 UTF-8 文件。若自行分发，可用 `-Repository 'owner/repo'` 同时覆盖构建时的更新源和发布目标，仓库附件需支持匿名下载。

| 文件 | 内容 |
|---|---|
| `dist/myread-<versionCode>.apk` | 签名正式包，最多 256 MiB |
| `dist/update.json` | UTF-8 清单，最多 64 KiB，包含 `versionCode`、`versionName`、版本固定的 `apkUrl`、`sha256`、字节数 `size`、`changelog` 及备用地址数组 `mirrors` |

如需国内镜像，可在发版脚本中同时传入两类备用地址。请先把示例替换为可用的 HTTPS 直链，并自行同步相同文件。每类最多 8 个，不在应用里预设第三方镜像。

```powershell
.\tools\publish-update.ps1 -ChangelogFile .\changelog.txt `
    -ManifestMirrors @('https://cdn.example.org/myread/update.json') `
    -Mirrors @('https://cdn.example.org/myread/myread-2.apk')
```

`-ManifestMirrors` 随构建写入应用，供下载清单失败时使用。`-Mirrors` 写入本版清单，供 APK 下载中断或校验失败时使用。新版本的 APK 和镜像应先就绪，再更新镜像清单。

### 发布与验收

在 [Arrizo8/myRead 的发布页](https://github.com/Arrizo8/myRead/releases/new) 选择与 APK 对应的源码提交，创建 `v<versionName>` 标签的正式 Release，将两个文件按原名上传并设为 Latest。例如 1.1 版、版本号 2 对应 `v1.1` 和 `myread-2.apk`。

也可以安装 GitHub CLI，登录有权限的账号，对前面的脚本命令显式追加 `-Publish`。自动发版会在远端默认分支的最新提交上创建标签，请先确认该提交与打包源码一致。脚本不会推送源码，只有加上 `-Publish` 才会向 GitHub 发版。请勿将 GitHub 令牌或签名密码放入地址和清单。

先手动安装带地址的低版本并记录阅读进度。发布同签名高版本后，在低版本的「设置 → 检查更新」中查看说明，下载并验证文件大小、SHA-256、包名、签名和版本号。授权安装未知应用后返回，点「继续安装」并确认系统弹窗。常规安装使用 PackageInstaller，会话失败时可以重试或选择「用系统安装器打开」。升级后核对版本、书架和阅读进度，再检查一次应显示已是最新版。

已配置更新地址的包默认每天自动检查一次，可在设置中关闭。「稍后提醒」保留后续提示，「跳过此版本」只影响自动检查，仍可手动查看同一版本。

## 版本管理与本机文件

- 保留源码、资源、测试和 [Gradle Wrapper](gradle/wrapper/)（含 JAR）。[engine/schemas/](engine/schemas/) 保存各版本的 Room 数据库结构快照，迁移代码见 [DatabaseMigrations.kt](engine/src/main/java/io/legado/app/data/DatabaseMigrations.kt)。
- **正式签名库 `1myread` 和 `keystore.properties` 请妥善保管并单独备份，切勿提交到 Git。** 后续覆盖升级需要沿用原签名。
- [`.gitignore`](.gitignore) 已排除本机 SDK 配置、签名文件、各模块的 `build/`、`.gradle/`、`.gradle-home/`、`.kotlin/` 和个人 IDE 状态等文件。

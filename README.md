<div align="center">

# MyRead · 黄金屋

**一款使用 Kotlin 与 Jetpack Compose 打造的 Android 沉浸式阅读器**

支持本地 TXT、Legado 书源在线小说与漫画阅读，专注纸书级排版质感与轻盈克制的阅读体验。

[![Release](https://img.shields.io/github/v/release/Arrizo8/myRead?label=Release&color=2f6f4e)](https://github.com/Arrizo8/myRead/releases/latest)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)](https://github.com/Arrizo8/myRead/releases/latest)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)

[核心特性](#核心特性) · [下载安装](#下载安装) · [从源码构建](#从源码构建) · [项目架构](#项目架构) · [发布指南](docs/RELEASE.md) · [开源致谢](#开源致谢)

</div>

---

## 核心特性

### 沉浸式纸书阅读
- **精排正文**：使用思源宋体排版，支持两端对齐、首行缩进、字号与行距实时重排。
- **双翻页模式**：支持**仿真卷页**与**水平平移**两种翻页动画，左右点击、边缘滑动与中间呼出工具栏。
- **纸感视觉定制**：内置 **6 档阅读背景**（净白、纸质书、舒缓古纸、茶青护眼、暖炭深色、纯黑夜间），搭配 **3 档深浅色调微调**、**程序化纸张纹理**（无纹 / 轻柔纸纹 / 实体书纸）与**书页边晕**，支持跟随系统深色模式自动切换。
- **高效目录导航**：目录抽屉自动定位当前章节，右侧支持可拖拽快速进度条。

### Legado 书源生态与在线阅读
- **书源兼容**：内置基于经典架构与 HtmlUnit Rhino 的书源解析引擎，兼容常见 Legado 书源规则。
- **便捷导入与管理**：支持书源广场一键导入、网络链接、JSON 粘贴、本地文件与剪贴板识别；提供在架书籍关联展示、状态筛选、响应时间排序与批量启停/删除。
- **书源可用性校验**：支持四步链路实测（搜索 → 详情 → 目录 → 正文），自动记录响应耗时与失败原因。
- **聚合搜索、追更与换源**：多源并发流式搜索并按相关度实时排序；支持书架一书一条去重、自动与下拉追更、按最新总章数动态重算进度，以及阅读中一键换源并自动迁移阅读进度。

### 漫画阅读与本地书库
- **漫画阅读器**：自动识别漫画书源，支持竖屏连续滚动、按需缓存、离线重读、目录跳转与双击/捏合缩放。
- **零权限本地 TXT 导入**：采用 Android SAF 目录树授权，仅访问所选文件夹，无需申请「管理所有文件」权限；内置编码自动识别与多套目录分章规则。

### 应用内更新
- 支持通过 GitHub Releases 自动（每日一次，可在设置关闭）或手动检查更新。
- 下载前后严格校验文件大小、SHA-256、包名、签名证书与递增版本号，优先通过 Android `PackageInstaller` 安装，异常时可一键回退系统安装器。

---

## 下载安装

1. 前往 [Releases 页面](https://github.com/Arrizo8/myRead/releases/latest) 下载最新的 `myread-*.apk`。
2. 要求系统版本为 **Android 8.0（API 26）及以上**。
3. 安装完成后可在 **设置 → 检查更新** 中获取后续版本升级；同签名正式包覆盖安装会自动保留书架、书源与阅读进度。

> [!NOTE]
> 如果你此前安装过未内置更新源的早期版本，先手动用最新的正式签名包覆盖安装一次，之后即可直接在应用内检测并升级。

---

## 从源码构建

### 环境要求
- **JDK 17**
- **Android SDK Platform 37**（在根目录 `local.properties` 中配置 `sdk.dir`）

### 常用命令（PowerShell）

```powershell
# 构建调试包（输出至 app/build/outputs/apk/debug/app-debug.apk）
.\gradlew.bat :app:assembleDebug

# 运行本地单元测试（搜索、换源、TXT 解析、分页、进度、主题与更新模块）
.\gradlew.bat :app:testDebugUnitTest

# 运行设备仪器测试（需连接设备或模拟器）
.\gradlew.bat :app:connectedDebugAndroidTest

# 构建带更新源配置的正式包
.\gradlew.bat :app:assembleRelease '-Pmyread.updateRepository=Arrizo8/myRead'
```

正式签名配置、发版脚本 [tools/publish-update.ps1](tools/publish-update.ps1)、备用镜像配置与发布验收流程请查看 **[发布与维护指南](docs/RELEASE.md)**。

---

## 项目架构

项目由三个 Gradle 模块组成，依赖关系为 `app → engine → rhino`：

| 模块 | 职责 |
| --- | --- |
| [`app/`](app/) | Android 主应用，基于 Jetpack Compose 实现书架、搜索、本地导入、小说/漫画阅读器、书源管理、设置与应用内更新 |
| [`engine/`](engine/) | Legado 书源引擎，负责规则解析、网络请求、章节与图片缓存、书源校验及 Room 数据库 |
| [`rhino/`](rhino/) | 封装 `htmlunit-core-js`，为书源规则提供纯 Java 零 NDK 的 JavaScript 执行环境 |

完整的阶段演进记录、设计约定与源码文件索引见 [READER_PLAN.md](READER_PLAN.md)。

---

## 开源致谢

本项目在实现过程中参考或使用了以下优秀开源项目：

- **Legado（阅读 3.0）** —— 书源规则体系、引擎设计与 TXT 分章规则参考
- **legadoT** —— 经典结构与 Rhino 独立模块封装参考
- **htmlunit-core-js** —— 书源 JavaScript 执行引擎
- **ICU4J (`CharsetDetector`)** —— 本地 TXT 文件编码自动检测
- **Jetpack Compose / Room / DataStore / OkHttp / Coil / Jsoup / Gson** —— UI、持久化、网络与解析基础设施

## 免责声明

黄金屋仅是一款本地阅读工具与规则解析器，**不内置也不提供任何小说、漫画内容或商业服务**。所有在线内容均来自用户自行导入的第三方书源，请合理合法使用，尊重原作者与版权方权益。

# 发布与维护指南

本文档面向项目维护者，说明正式签名构建、应用内更新源配置、[tools/publish-update.ps1](../tools/publish-update.ps1) 发版脚本以及本机敏感文件的管理规范。

## 正式签名与构建

正式版通过 [Arrizo8/myRead 的 GitHub Releases](https://github.com/Arrizo8/myRead/releases) 分发。发布新版本前，先在 [app/build.gradle.kts](../app/build.gradle.kts) 中递增 `versionCode` 并更新 `versionName`。

仅构建带更新地址的正式包可运行以下命令；准备发版时建议直接使用下方的发布脚本：

```powershell
.\gradlew.bat :app:assembleRelease '-Pmyread.updateRepository=Arrizo8/myRead'
```

Release 构建从根目录的 `keystore.properties` 读取签名配置，产物位于 `app/build/outputs/apk/release/`：

- 签名配置有效时生成 `app-release.apk`。
- 配置文件缺失或 `storeFile` 为空时生成 `app-release-unsigned.apk`。
- 已指定 `storeFile` 但签名库或密码无效时，构建会直接失败。

> [!CAUTION]
> **正式签名库 `1myread` 和 `keystore.properties` 切勿提交到 Git，请务必单独妥善备份。** 后续覆盖升级依赖同一签名，丢失后老版本将无法平滑升级。

## 应用内更新机制

**更新地址在构建时注入。** 发布脚本默认使用 `Arrizo8/myRead`，应用从以下地址拉取最新清单：

```text
https://github.com/Arrizo8/myRead/releases/latest/download/update.json
```

- 直接用 Gradle 构建时如省略 `-Pmyread.updateRepository`，应用不会自动检查更新，手动检查会提示未配置更新源。
- 如需配置备用清单镜像，可在构建命令中追加 `'-Pmyread.updateManifestMirrors=https://cdn.example.org/myread/update.json'`（多个 HTTPS 地址用英文逗号分隔，最多 8 个）。
- 已配置更新源的正式包默认每天自动检查一次，可在「设置 → 自动检查更新」关闭；「稍后提醒」保留后续提示，「跳过此版本」仅影响自动检查，仍可手动检查同一版本。

## 生成发布文件

[tools/publish-update.ps1](../tools/publish-update.ps1) 会自动完成构建、校验与打包，默认仅在本地生成文件，无需 GitHub CLI：

```powershell
.\tools\publish-update.ps1 -Changelog '优化阅读体验，修复部分书源问题'
```

常用参数说明：

- `-ChangelogFile .\changelog.txt`：从 UTF-8 文件读取多行更新说明。
- `-SkipBuild`：复用已构建好的同配置正式包，仅执行校验并生成 `dist/` 产物。
- `-Repository 'owner/repo'`：自行分发时同时覆盖构建注入的更新源与发布目标（仓库 Releases 需支持匿名下载）。
- `-ManifestMirrors` / `-Mirrors`：分别配置备用清单地址（写入 APK）与备用 APK 下载地址（写入 `update.json`），每类最多 8 个 HTTPS 直链，不在应用内预设第三方镜像：

```powershell
.\tools\publish-update.ps1 -ChangelogFile .\changelog.txt `
    -ManifestMirrors @('https://cdn.example.org/myread/update.json') `
    -Mirrors @('https://cdn.example.org/myread/myread-2.apk')
```

脚本会依次校验 Release 元数据、正式签名证书（拒绝 Debug 证书）、包名/版本号/非 debuggable 标志以及 DEX 中内嵌的更新地址；若同版本号下已存在内容不同的 APK，脚本会中止以防止误覆盖。

输出产物位于 `dist/`（已被 `.gitignore` 排除）：

| 文件 | 规范 |
| --- | --- |
| `dist/myread-<versionCode>.apk` | 正式签名包，上限 256 MiB |
| `dist/update.json` | 无 BOM UTF-8 清单，上限 64 KiB，含 `versionCode`、`versionName`、`apkUrl`、`sha256`、`size`、`changelog`、`mirrors` |

> [!TIP]
> 如配置了国内镜像，请先同步新版本 APK 与镜像文件，再更新镜像侧的 `update.json`。

## 发布到 GitHub Releases

### 方式一：网页手动发布
1. 打开 [新建 Release 页面](https://github.com/Arrizo8/myRead/releases/new)，Target 选择与打包源码一致的提交。
2. 创建 `v<versionName>` 标签（例如 1.1 版、版本号 2 对应 `v1.1` 和 `myread-2.apk`）。
3. 将 `dist/myread-<versionCode>.apk` 和 `dist/update.json` 按原名上传为附件，保持正式版（非 Pre-release）并设为 Latest，点击发布。

### 方式二：GitHub CLI 自动发布
安装 [GitHub CLI](https://cli.github.com/) 并完成 `gh auth login` 后，可在脚本命令后显式追加 `-Publish`：

```powershell
.\tools\publish-update.ps1 -ChangelogFile .\changelog.txt -Publish
```

> [!IMPORTANT]
> 自动发版会在远端默认分支的最新提交上创建标签，执行前请确保本地源码已推送并与打包代码一致。脚本不会推送源码，也请勿将 GitHub 令牌或签名密码写入地址或清单。

## 升级验收清单

1. 先手动安装带更新源的低版本并保留书架与阅读进度。
2. 发布同签名高版本后，在低版本进入「设置 → 检查更新」，确认更新说明显示正常。
3. 下载后自动通过文件大小、SHA-256、包名、签名与版本号校验；按提示开启「安装未知应用」权限后返回，点「继续安装」并确认系统安装弹窗（常规走 `PackageInstaller`，异常可重试或「用系统安装器打开」）。
4. 升级重启后核对版本号、书架和阅读进度均完整保留，再次点击「检查更新」应提示「已是最新版本」。

## 仓库版本管理约定

- 仓库保留源码、资源、测试与 [Gradle Wrapper](../gradle/wrapper/)（含 JAR）。
- [engine/schemas/](../engine/schemas/) 保存各版本 Room 数据库结构快照，迁移代码见 [DatabaseMigrations.kt](../engine/src/main/java/io/legado/app/data/DatabaseMigrations.kt)。
- [.gitignore](../.gitignore) 已排除 `1myread`、`keystore.properties`、`local.properties`、`dist/`、各模块 `build/`、`.gradle/`、`.gradle-home/`、`.kotlin/` 等本机文件。

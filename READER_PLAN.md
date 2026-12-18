# MyRead（黄金屋）阅读器执行清单（P0–P8 ✅ · P9 待立项）

> 下次对话直接说："读 READER_PLAN.md，从 P8 待办（签名发版）或 P9 立项开始"。
> 每完成一步：勾选 `- [x]` → `./gradlew assembleDebug` 构建验证 → 给用户看效果确认 → 再进下一步。

## 项目状态

- P0 主题基座 ✅ / P1 书城首屏 ✅ / P2 四页骨架+导航 ✅ / P3 本地 TXT 导入+阅读 ✅
- P4 书源引擎 ✅ / P5 UI 审美打磨 ✅ / P6 漫画阅读 ✅ / P7 书源校验 ✅ / **P8 应用内更新 + 搜索/书架补强 ✅**
- 技术栈：Compose（`com.huqp.read`），minSdk **26**（htmlunit-core-js 用 MethodHandle.invoke，D8 硬性要求），compileSdk 37
- 应用名「黄金屋」（`res/values/strings.xml` 的 `app_name`）
- 当前三页：**书架 / 书源 / 设置**（书城页已下线，搜书并入书架页，见 P8·V2）
- 构建：`cd E:/Projects/Read/myRead && ./gradlew assembleDebug`（Git Bash 里用 `./gradlew`，不要 `cmd //c`）
- 产物：`app/build/outputs/apk/debug/app-debug.apk`；签名 release 产物 `app/build/outputs/apk/release/app-release.apk`（无 `keystore.properties` 时退回 `app-release-unsigned.apk`）
  - 注意别拿错：`app/release/app-release.apk` 是 Android Studio「Generate Signed APK」向导的默认输出（一次性、易过期，`.gitignore` 已加 `/app/release/`），**发版只用 `app/build/outputs/` 下的**
- **发版状态：签名链路已打通，更新链路已真机验证，尚未对外发版**。2026-12-01 用 `1myread` 产出签名包 `app/build/outputs/apk/release/app-release.apk`（9.46 MB，sha256 `f8cf25e6…d31510`），并在雷电模拟器（Android 9）完成 v1 → v2 覆盖升级端到端验证；`versionCode = 1` / `versionName = "1.0"`（对外发包前要 +1），`myread.updateManifestUrl` 仍为空（现包不带更新能力）。详见 P8·V6 与 P8 待办
  - 2026-11-30 实测复核（签名前）：`apksigner verify app-release-unsigned.apk` → `DOES NOT VERIFY / Missing META-INF/MANIFEST.MF`
  - 2026-12-01 签名后复核：`apksigner verify --print-certs` → `Verifies`（v2 scheme，v1/v3 未开）；证书 `C=CN, O=myRead, CN=myRead`，SHA-256 `f7c7b356…7fe4027`，RSA 2048；`zipalign -c 4` 通过；`aapt2 dump badging` 确认 `com.huqp.read` / versionCode 1 / minSdk 26 / targetSdk 36
  - **签名库：根目录 `1myread`（2568 字节，PKCS#12）就是既定的正式签名库**（用户 2026-11-30 确认）。它是 release 覆盖升级的唯一依据：
    **不要移动 / 改名 / 重新生成 / 删除**，也不要对它执行任何写操作；需要用时只读引用（`storeFile=1myread`）。密码与 alias 由用户保管
  - `keystore.properties` 已于 2026-12-01 建立（`.gitignore` 已排除），构建脚本「storeFile 非空即启用签名」；注意它只判断 `storeFile`，密码留空时构建会直接失败而不是退回未签名

## 已锁定的 iOS 图书对标决策（用户已确认，勿再问）

- 翻页动画：**仿真卷页**（R3 单独攻坚；R2 先用简单切页占位跑通）
- 点击交互：**iOS 同款** —— 左右点击翻页 + 中间点击唤起/隐藏工具栏 + 边缘手势滑动
- 正文排版：**思源宋体（BookSerifFamily）+ 两端对齐 + 首行缩进 2 字符 + 适中段距**
- 背景主题三档：**纸白 / 米黄护眼 / 纯黑夜间**（跟随系统深色自动切夜间）

## 风格约束（全项目统一，新增页面必须遵守）

- 栅格：左右边距 `PagePadding = 20.dp`，模块间距 `ModuleSpacing = 28.dp`（见 `ui/components/AppComponents.kt`）
- 色板：`AppTheme.colors`（`ui/theme/Color.kt`），字阶：`AppType`（`ui/theme/Type.kt`）
- 卡片 18dp 圆角，书封 3:4 + 6dp 圆角（用共享组件 `BookCover`，投影仅焦点位开启）；圆角一律用 `AppShapes.Small/Medium/Large`，不写裸数字
- 可点击图标用 `IconButton`（≥40dp 点击区），不要直接给 24dp Icon 加 clickable
- 衬线只用于书名/作者/正文，界面文字一律无衬线

## 执行步骤

- [x] **R0 · 数据与偏好基座**（不动 UI）
  - 书籍/章节/正文数据模型（`reader/` 包下）
  - 内置样章假数据：1~2 本书，各 5~10 章短文
  - DataStore 阅读偏好：`fontSize / lineSpacing / backgroundTheme / pageTurnMode`，提供 Flow 读取 + 挂起写入
  - 依赖：加 `androidx.datastore:datastore-preferences`
  - 验收：数据层编译通过，单元/日志验证读写

- [x] **R1 · 文本静态分页引擎**（核心难点）
  - 输入：章节正文 + 字号/行距/屏幕宽高 → 输出：List<页>（每页为行集合）
  - 两端对齐、首行缩进 2 字符、段距
  - 验收：临时预览页能把一章正确分页并显示第一页

- [x] **R2 · 沉浸式阅读页**
  - 全屏正文，隐藏系统栏；页眉小字章节名，页脚页码/进度
  - 左右点击翻页 + 中间点击唤起/隐藏工具栏（先用最简切页动画）
  - 章节首尾衔接（翻到章末进下一章）
  - 验收：能完整读完一章并跨章

- [x] **R3 · 仿真卷页动画**
  - iOS 图书同款卷页（从角落卷起），替换 R2 的占位切页
  - 实现重，允许单独花一整步

- [x] **R4 · 工具栏 + 阅读设置面板**
  - 顶部：返回、章节名；底部：进度条、目录/字号/主题入口
  - 设置面板：字号滑杆、行距、三档背景主题（写回 DataStore，阅读页实时重排）

- [x] **R5 · 目录抽屉**（`reader/ui/ReaderCatalogDrawer.kt`，已替换 R4 的临时弹层）
  - 章节列表、当前章高亮（底色+加粗+「当前」角标）、点击跳章；打开自动定位当前章，遮罩点击关闭

- [x] **R6 · 进度记忆 + 书籍详情页**
  - 记住每本书读到第几章第几页；书架"正在阅读"进度条接真实数据
  - 书籍详情页：大书封 + 衬线书名 + 简介 + 目录入口 + "立即阅读"胶囊按钮
  - 打通链路：书城/书架 → 详情 → 阅读器（`MainActivity.kt` 内 Route 状态栈 + BackHandler）

- [x] **R7 · 本地 TXT 导入（照搬 legado）**
  - 书架头部「+」→ SAF 选 `text/plain` 文件 → 原样存到 `files/library/<id>.txt`，索引 `index.json`
  - 分章器照搬 legado：`TextFile`（512KB 采样竞选目录规则 + 字节区间分章 + 无目录 10KB 兜底）
  - 目录规则照搬 legado 官方 27 条 `txtTocRule.json`（含各自的启用开关）
  - 编码检测照搬 legado 的 icu4j `CharsetDetector`（源码级引入 `library/icu4j/`，零新依赖）
  - 导入书无封面 → 文字封面 `TextBookCover`；长按书架格子可删除（连进度一起清）
  - 书籍查找改为「内置样章同步命中 + 本地书库异步加载」；详情页目录改逐章懒加载

- [x] **R8 · 本地导入页重做（借鉴 legado ImportBookScreen）**
  - 书架「+」不再直拉系统 SAF 选文件器，改为进入「本地导入」全屏页（`localimport/LocalImportScreen.kt`）
  - 直读文件系统浏览目录树（MANAGE_EXTERNAL_STORAGE，Android 11+ 跳「所有文件访问」设置页授权；低版本运行时 READ 权限；manifest 加 requestLegacyExternalStorage）
  - 界面：面包屑路径 + 操作提示行 + 文件夹/TXT 列表（复选框、TXT·大小·日期副信息、已在书架标记）+ 顶栏排序（名称/大小/时间）+ 底部「全选 / 加入书架(N)」操作栏 + 导入中 2dp 进度条 + 空态/不可读提示
  - 未授权时展示说明卡片（图标 + 一句话说明 + 「去授权」按钮），授权返回自动刷新
  - `BookLibrary` 新增 `importFile(File)` / `importedNames()`；`MainActivity` 路由栈加 `LocalImport`，导入完成经 `importTick` 通知书架刷新
  - 子目录内系统返回 = 回上级目录，根目录再返回才退出导入页

- [x] **R9 · 本地导入权限改 SAF 目录树（去「管理所有文件」）**
  - 用户担心 MANAGE_EXTERNAL_STORAGE 太吓人 → 全部移除，manifest 恢复**零存储权限**
  - 改用 `OpenDocumentTree`：首次只授权一个文件夹（系统弹「允许访问此文件夹的内容」），`takePersistableUriPermission` 持久化（SharedPreferences 存 tree uri，启动时校验授权仍有效）
  - 浏览改 `DocumentsContract` 单次查询列目录（documentId/名字/类型/大小/日期），无新依赖；导入走现成的 `library.import(uri, name)`
  - 未选文件夹时卡片文案强调「只授权这一个文件夹，应用无法访问其他内容」；顶栏「更换文件夹」按钮；面包屑 = 文件名 + 子目录栈
  - 子目录内系统返回 = 回上级；BookLibrary 删掉 `importFile(File)`

## P4 · 书源引擎（经典版 Rhino 方案，2026-11-01 重新定案）

> 旧 P4（QuickJS/KMP/provider 接线路线）已废弃。
> 定案依据（实测）：官方 legado3.apk（v1/v2/v3 同一证书、结构自洽、21.8MB）的 JS 引擎为 **HtmlUnit 维护的 Rhino fork**（`org.htmlunit.corejs.javascript`，含 Promise/ES6 支持），dex 与 native lib 均无 quickjs —— 官方生态即 Rhino，兼容性有背书。
> fork 现状：官方 gedoor/legado 仓库 main 分支与 tag 已清空；huajideshutiao/legado（KMP 重构，324★，即本地 `E:\Projects\Read\legado-master`）、skybbk1001/legadoT（151★，经典结构，Rhino 已抽成 `modules/rhino` 独立模块）、821938089/legado（官方经典快照，analyzeRule 全套 11 文件原样）。

### 已确认决策（2026-11-01 用户拍板，勿再问）

- **JS 引擎：Rhino fork**（对应 legadoT toml 的 `rhino = "5.3.0-legado.3"`），纯 Java 零 NDK。个别重度 ES6+ 源可能失败，遇到再评估是否回退 QuickJS 路线。
- **代码落点**：新建 `:engine` 普通 android library（非 KMP），包名保持 `io.legado.app.*` 便于对照上游；myRead 本体不引 KMP、不上 NDK、不升 Kotlin。
- **存储**：`:engine` 自带 Room 2.7.2（独立 `legado.db` 文件，自动获得搜索/排序/Flow 查询），与项目现有 JSON 存储并存互不干扰。
- **功能范围：最小闭环** —— 导入/管理书源 → 多源搜索 → 详情 → 目录 → 正文（复用现有阅读器/卷页/进度记忆）。不含源编辑器、调试器、发现页、登录/验证码、换源、RSS/音频/漫画源。
- 预计工作量：A 段 1~2 天 + B 段 1 天。

### 执行步骤

- [x] **A0 · 拉源 + 建模块**（2026-11-01 完成）
  - 已克隆：`E:\Projects\Read\legado-classic`（821938089/legado 经典快照）+ `E:\Projects\Read\legadoT`（参照仓），均 --depth 1
  - `settings.gradle.kts` include `:engine`；`engine/` 普通 android library：minSdk 24、namespace `io.legado.app`、compileSdk 37，AGP 9 内置 Kotlin（无需 kotlin-android/compose 插件）；占位 `LegadoEngine.kt` 验证工具链
  - **环境修复**：本机 Google Maven（dl.google.com）直连不可达，`com.android.library` 9.2.1 marker 拉取失败 → `settings.gradle.kts` 两处 `google()` 前加阿里云镜像 `https://maven.aliyun.com/repository/google`（仅限 com.android/com.google/androidx 组，google() 保留兜底）；A1 的 Room 等依赖同样走此镜像
  - A2 素材确认：legado-classic `app/src/main/assets/defaultData/` 下 10 个 JSON 齐全（bookSources/txtTocRule/coverRule/dictRules/httpTTS 等），可直接复制，无需再解 legado3.apk
  - 验收：`./gradlew assembleDebug` 通过（:app + :engine）

- [x] **A1 · 依赖（一次配齐）**（2026-11-01 完成）
  - **:rhino 模块**：legadoT `modules/rhino` 源码拷入 `rhino/`（17 个 kt，expect/actual 的 AndroidExpectations 合并为普通声明，namespace `com.script`，minSdk 24）；依赖公共版 `org.htmlunit:htmlunit-core-js:5.3.0`（legado 私有 `-legado.3` 未公开发布）
  - ** Rhino fork 缺口**：私有 fork 的 `FEATURE_LEGADO_DYNAMIC_DEFAULT_THIS / FEATURE_LEGADO_DYNAMIC_EVAL_REALM`（裸调用 this 绑定当前作用域、间接 eval 可见运行时绑定）公共版没有，`RhinoScriptEngine.hasFeature` 中两死分支已删并注释说明；B 段实测遇 `this.java` 惯用法源不兼容再评估引入 patched fork
  - **engine 依赖**（版本全按 legadoT toml）：jsoup 锁 1.16.2 / json-path 2.10.0 / JsoupXpath 2.5.3 / okhttp 5.3.2 / gson 2.13.2 / coroutines 1.10.2 / room 2.7.2（runtime+ktx+compiler）+ KSP 2.2.10-2.0.2 / commons-text 1.13.1 / kotlin-reflect
  - **icu4j**：不用 legadoT 的独立模块，classic 的 `app/.../lib/icu4j/` 8 个 java 文件（CharsetDetector 等，包名 `io.legado.app.lib.icu4j` 正好匹配 classic 代码 import）直接拷进 `engine/src/main/java`
  - **engine manifest** 已加 INTERNET（经 manifest 合并进 app）
  - **环境坑两枚**（已修，勿回退）：① Gradle JVM 网络只有阿里云镜像可达（central/portal/dl.google.com 直连超时，curl 能通但 JVM 不行）→ settings 两处补齐 `aliyun/public`（Central 镜像）+ `aliyun/gradle-plugin`，且 public 必须排在 google() 前（com.google.* 过滤会把 gson 等 Central 库送进 google 链撞墙超时 6 分钟）；② KSP 2.2.10-2.0.2 与 AGP 9 内置 Kotlin 冲突（google/ksp#2615）→ gradle.properties 加 `android.disallowKotlinSourceSets=false`，**A2 Room 实体落地时必须验证 codegen 产物真编译进 APK**
  - **A3 缝合预告**：classic 代码走 JSR-223 风格静态调用（`RhinoScriptEngine.getScriptContext/getRuntimeScope/eval`，约 8 处），legadoT 包装层是 Kotlin 原生新 API，按 legadoT app 源码对应改写；classic `BookExtensions` 用的 `SimpleBindings` 包装层没有，缺则补 shim
  - 验收：`./gradlew assembleDebug` 通过（:app + :engine + :rhino，`:engine:kspDebugKotlin` 实际执行）

- [x] **A2 · 拷贝清单（整目录复制 → 编译收敛）**（2026-11-01 完成，8 轮迭代 584 错误 → 0）
  - 拷入 `engine/src/main/java/io/legado/app/`：`model/analyzeRule` + `model/webBook` + `model/Debug.kt/SharedJsScope.kt`、`exception/`、`data/`（含 71 版 schema JSON 拷自 classic `app/schemas/`）、`constant/`、`utils/`、`help/`（剔除 exoplayer/glide/storage/ReadBookConfig/ThemeConfig/TTS/webdav/CrashHandler 等）；`assets/defaultData` 10 个 JSON；`lib/icu4j`、`lib/permission`（后裁）、`ui/book/search/SearchScope.kt`（单文件，裁掉 LiveData）
  - **JS 引擎缝合提前完成（原 A3 内容）**：BaseSource/AnalyzeRule/AnalyzeUrl/BookExtensions/BookChapterList 共 6 处经典 JSR-223 调用全部改写为 legadoT API（`buildScriptBindings` + `chainTo(sharedScope)` + `sealObject`）；`SharedJsScope` 重写为 ScriptBindings 版；ContentProcessor 按定案精简为直通（段首全角缩进 2 字符）；JsExtensions 的 startBrowser/startBrowserAwait/getVerificationCode stub 抛「未实现」
  - **parcelize 剥离**：AGP 9 内置 Kotlin 与 kotlin-parcelize 插件不兼容（KGP 子插件挂不上），21 个实体/规则文件脚本化剥掉 `@Parcelize/@IgnoredOnParcel/Parcelable`（engine 实体不做 Bundle 传递，无实际损失）
  - **裁剪记录**：AnalyzeUrl 的 getGlideUrl/getMediaItem（Glide/ExoPlayer）；DefaultData 的 readConfigs/themeConfigs/coverRule；Book.kt 的 ReadBook/ReadBookConfig 引用；AppConfig 的 ReadBookConfig 分支 + Cronet_Main_Version（UA 里改字面量）；UriExtensions 的 Activity/Fragment readUri（连 lib/permission 一起删）；Cronet.kt（HttpHelper 仅走 OkHttp）；Debug.kt 的 rss 调试分支；零引用 UI utils（Toast 旧版/Snackbars/ConstraintModify/QRCode/ToolBarExtensions/NavigationView/WebView 扩展/Trie/FileDocExtensions→后恢复/TrieExtensions）；LibArchiveUtils stub（rar/7z 抛错，zip 走 ZipUtils）
  - **新增依赖**：jitpack 接入（本机可达）→ quick-chinese-transfer 0.2.16 + renderscript-toolkit；androidsvg-aar 1.4；hutool-crypto 5.8.22；core-ktx/preference/documentfile；engine 开 `buildFeatures.buildConfig`（AGP 9 默认关）
  - **shim**：`splitties.init.appCtx`（LegadoEngine.init 填充，A4）+ `splitties.systemservices` 8 项；EventBusExtensions 改 SharedFlow 直发（LiveEventBus 弃）；`SimpleBindings` Map shim（:rhino 内）；ToastUtils 最小版（String/Int 重载）
  - **OkHttp 5 适配**：ObsoleteUrlFactory 的 `okhttp3.internal.wait/notifyAll` 已移除 → 本文件私有 `javaWait/javaNotifyAll`（java.lang.Object 转型）
  - **Room codegen 验证 ✓**：`android.disallowKotlinSourceSets=false` 开关下 KSP 2.2.10-2.0.2 正常产出（AutoMigration *_Impl 全套 + 71.json 实时导出），ksp 参数照搬 classic（schemaLocation/incremental/expandProjection）
  - 验收：`./gradlew assembleDebug` 全绿（:app + :engine + :rhino，Room codegen 实跑）

- [x] **A3 · 缝合点（编译报错按此处理，属预期内小改）**（2026-11-01 完成于 A2 收敛期）
  - JsExtensions 浏览器/验证码 3 方法 stub ✅、ContentProcessor 直通 ✅（均已在 A2 完成）
  - 原 App.onCreate 初始化收敛到 `LegadoEngine.init(context)` ✅（随 A4 门面落地）

- [x] **A4 · 对外门面**（2026-11-01 完成）
  - `LegadoEngine`（`engine/src/main/java/io/legado/app/LegadoEngine.kt`）单例，全 suspend/sync 混合 API：
    - `init(context)`：填充 `splitties.appCtx`（AppContextHolder）+ `DefaultData.upVersion()` 默认数据导入，未 init 时所有 API 抛 IllegalStateException
    - 阅读主链路（内部走 WebBook Await 四件套）：`searchBook(key, page)`（全启用源并发，Semaphore=AppConfig.threadCount，按 书名::作者 去重合并补字段）/ `getBookInfo(book)` / `getChapterList(book)`（Result.getOrThrow）/ `getContent(book, chapter, nextChapterUrl?, needSave)`
    - 书源管理（超出计划清单的补充，B 段 SourceScreen 必需）：`getEnabledSources` / `searchSources` / `getSourceCount` / `importSources(jsonText)`（数组或单对象，返回导入数）/ `importSourcesFromUrl(url)` / `setSourceEnabled` / `deleteSources` / `applicationContext()`
  - 返回类型为引擎实体（Book/BookChapter/SearchBook/BookSource），B 段映射到 myRead 模型；`appDb`/WebBook/Room 细节不外泄
  - 验收：`./gradlew assembleDebug` 通过

- [x] **B · myRead 接线**（2026-11-01 代码与构建完成；真机验收待用户执行）
  - **初始化**：新增 `MyReadApp : Application`（manifest 注册），onCreate 调 `LegadoEngine.init(this)`
  - **模型扩展**：`ReaderBook` 增 `coverUrl`（coil 网络封面）+ `contentLoader: suspend (index) -> String?`（在线书按章懒取正文）+ `isOnline`；`isImported` 语义收紧为 cover==0 且无网络封面无加载器
  - **ReaderScreen 复用**：仅改 `paginateChapter`（loader 存在时走懒取，失败给占位提示段）+ 在线书跳过全书预分页（避免上千次网络请求，页脚退化为本章页码）——卷页/目录/工具栏/进度记忆全复用
  - **OnlineLibrary 桥**（`reader/library/OnlineLibrary.kt`）：id 约定 `online:<bookUrl>`；`listShelf / addToShelf / load / remove`；load 首次拉详情+目录（引擎落库），再次打开走 Room 缓存秒开；阅读进度仍用 myRead DataStore
  - **引擎门面补充**：`getShelfBooks/getBook/getChapterCount/getLocalChapters/addSearchBookToShelf/removeBook/getContentAt`
  - **SourceScreen 实体化**：引擎 Room 实数据（启用计数卡 + 启停开关 + 长按删除 + 「+」导入对话框：JSON 粘贴或 http URL）
  - **BookstoreScreen**：点搜索栏进搜索态（输入 → `searchBook` 多源聚合 → 结果行：书名/作者/最新章/来源名）；点击结果 → addToShelf → 进详情；推荐位内容保留
  - **BookshelfScreen**：在线书（网络封面）+ 本地 TXT + 内置样章并列，在线书可长按移出书架
  - **BookDetailScreen**：来源标签三态（在线书源/本地导入/内置样章）
  - **两处构建级适配**：① **app minSdk 24→26**（htmlunit-core-js 用 MethodHandle.invoke，D8 硬性要求，legadoT 同款约束；engine/rhino 同步 26）；② app `packaging.resources.excludes` 加 META-INF/INDEX.LIST 等（hutool jar 元数据合并冲突）
  - **验收状态**：`./gradlew assembleDebug` 通过；本机无设备/模拟器，完整链路（导入 3~5 个真实书源 → 搜索 → 详情/目录/正文 → 翻页/重启续读）待真机验证——已知简化：在线书加载失败时详情页直接退出（无错误页）

- [x] **C · 书源广场（内置 gx.html 全部内容）**（2026-11-01 完成）
  - 数据：`source/SourceMarketData.kt` —— 完整内置 yuedu.miaogongzi.net/gx.html 的 11 个书源合集（名称/标签/更新时间/数量与站点一致，url 取自站点 `yuedu://booksource/importonline?src=` 深链里的 JSON 直链，11 条全部实测可下载）；含站方公告与免责声明；广告位（B站/流量卡/支付宝红包）不内置
  - 页面：`source/SourceMarketScreen.kt` —— 公告卡 + 合集列表卡（行内标签 chips + 更新/数量副标题 + 「一键导入」胶囊按钮）+ 免责声明卡；导入走 `LegadoEngine.importSourcesFromUrl`（引擎 HttpHelper 已带 gzip 手动解压与 60s callTimeout，实测 yiove 慢源 47s 可兜住）；按钮三态（一键导入/导入中…/已导入 N），成功/失败 Toast，失败可重试
  - 接线：SourceScreen 概览卡下方新增「书源广场」入口卡 → `MainScreen(onOpenMarket)` → `Route.SourceMarket` 全屏推入
  - 验收：`./gradlew assembleDebug` 通过；真机导入链路（含 yiove 慢源、nyasama gzip 源）待用户验证

### P4 风险与对策

- Rhino 对个别重度 ES6+ 源兼容性有限（官方生态同样如此）；先跑最小闭环，目标源跑不动再评估 QuickJS（回退存档方案路线）
- 经典快照比官方停更早约一年：个别新特性（如段评 ruleReview）没有，最小闭环用不到
- jsoup 必须锁 1.16.2；Rhino fork 坐标/版本以 legadoT toml 为准，A1 第一个验证
- `help/` 闭包牵扯面广，A2 编译收敛多轮迭代属预期

## P5 · UI 审美打磨（2026-11-11 立项）

> 下次对话直接说：「读 READER_PLAN.md，继续 P5 未完成项」。
> 来源：一次整体 UI 审查，按「显眼程度 × 改动成本」排序。每项做完勾选并 `./gradlew assembleDebug` 验证。

### 已完成（2026-11-11）

- [x] **U1 · 书封兜底 + 崩溃隐患**（`ui/components/AppComponents.kt` → `BookCoverAuto`）
  - 网络封面加载中显示 `groupBackground` 占位色块，失败（`onError`）回退文字封面
  - 修复：原先用 `!isImported` 判断走内置封面，无封面的在线书（有 contentLoader、cover=0）会 `painterResource(0)` 崩溃 → 改为 `cover != 0`；空串 coverUrl 视同无封面
- [x] **U2 · 书架书名改衬线**：`ShelfCell` 书名 `bookTitle`(15sp)、作者 `bookAuthor`(12sp)，落实「衬线只用于书名/作者」规则
- [x] **U3 · 设置页去假数据**（`settings/SettingsScreen.kt` 重写）
  - 阅读偏好直连 DataStore：字号步进器（−/+）、行距下拉（紧凑/适中/宽松，与 Aa 面板同档）、阅读背景下拉、跟随系统夜间 Switch
  - 版本号读 PackageInfo；删掉 128MB/检查更新/「Apple Books 风格阅读实验」等假条目；行尾箭头改 `KeyboardArrowRight` 图标
  - 翻页方式未展示：`PageTurnMode` 在 ReaderScreen 中尚无任何分支实现（见 U9）
- [x] **U4 · 书架头部精简 + 点击区域**
  - `PageHeaderRow` 图标改 `IconButton`（40dp 圆形波纹，整体 +8dp 偏移让视觉右缘对齐页边距）
  - 书架头部只留「+」；放大镜删除（与搜索胶囊重复）；刷新改 `PullToRefreshBox` 下拉刷新（自动检查时也显示指示器）
- [x] **U5 · 更新角标降噪**：橙底「更新 +N」文字块 → 右上角强调色圆形数字徽标（>99 显示 99+）；封面下「更新至…」改强调色（橙底白字对比度仅约 2:1）
- [x] **U6 · 检查结果提示 3 秒自动消失**（`LaunchedEffect(checkMessage)`）
- [x] **U7 · 圆角令牌**：`AppShapes.Small 6 / Medium 10 / Large 18`（AppComponents.kt），全 app 裸数字已替换；胶囊类按钮/Chip 用 `RoundedCornerShape(50)`；抽屉/面板单侧圆角保留 18dp 写法
- [x] **U8 · 顺带完成**
  - TabBar 背景去掉无效的 0.94 透明度（它不覆盖内容，半透明没有意义）
  - 文字封面「像本书」：纵向轻微压暗渐变 + 左侧 6dp 书脊阴影 + 折痕高光线 + 书名上下装饰短线，作者改衬线
  - 书架空状态：图标 + 标题 + 说明 + 「导入本地书 / 搜索在线书」两个按钮

### 已完成（2026-11-16，U9–U16 全部）

- [x] **U9 · 翻页方式**：新增 `reader/ui/SlidePageTurn.kt`（`SlidePageState` + `SlidePageStack`，整页水平平移，与 CurlPageState 同一套 hasNext/hasPrev/onCommit 契约）；ReaderScreen 按 `settings.pageTurnMode` 二选一装配（手势闭包以 `useCurl` 为 key 重启）；Aa 面板加「翻页：卷页/平移」Chip，设置页「阅读偏好」加「翻页方式」下拉
- [x] **U10 · 阅读器文字样式走字阶**：`AppType` 补 `readerChrome`(13)/`readerMeta`(12)/`readerTabLabel`(10)；ReaderScreen/ReaderToolbar/ReaderCatalogDrawer 内全部 13/12/10 裸写已替换（其余 11/15/17/20 不在计划范围保留）
- [x] **U11 · 阅读背景加档**：`BackgroundTheme` 末尾追加 `SoftDark`(#1C1C1E/#A1A1A6) 与 `EyeGreen`(#C7EDCC/#2E3B30)；`ReaderPalette.paletteFor` 同步；Aa 面板色卡加两档并改横向滚动（5 色卡小屏放不下）；底部栏主题循环改为五档循环（纸白→米黄→豆沙绿→柔黑→纯黑）；设置页下拉加「豆沙绿护眼/柔和暗黑」
- [x] **U12 · 页面转场动画**：`MainActivity.AppNavHost` 的 `when(stack.last())` 换 `AnimatedContent(targetState = stack)`；按栈深增减判方向：push 新页右滑入+旧页 1/3 视差左移，pop 反向；进阅读器整段淡入
- [x] **U13 · 空状态补全**：AppComponents 新增共享 `EmptyState`（图标+标题+说明+0~2 按钮，`EmptyStateAction(isPrimary/enabled)`）；书架空态改走共享组件；书源页零书源空态改图标式 +「去书源广场」主按钮（替换旧文字卡）；搜索无结果、本地导入空目录/不可读目录同步套用（FolderOpen/FolderOff 图标）
- [x] **U14 · 书架空状态加「去书源广场」**：`onOpenMarket` 从 MainScreen 透传到 BookshelfScreen，书架空态第三按钮「书源广场」
- [x] **U15 · 设置页「清除缓存」+「开源致谢」**：新增「通用」组——统计引擎章节缓存（`LegadoEngine.chapterCacheSize()`，走引擎 `BookHelp.cachePath` 目录求和）+ coil 图片磁盘缓存（`SingletonImageLoader.diskCache.directory` 求和，无 diskCache 兜底 `cacheDir/image_cache`），确认弹窗后清引擎缓存（`BookHelp.clearCache`）+ 删 coil 缓存目录内容；「关于」组加「开源致谢」弹窗（legado / legadoT / htmlunit-core-js / icu4j）
- [x] **U16 · 在线书加载失败页**：`rememberBook` 区分异常（`BookResult.Error`）与书不存在（`NotFound`）；Detail/Reader 路由挂 `BookLoadErrorPage`（原因 + 返回 + 换源占位禁用按钮 + 重试重触发加载）；不再静默 pop

### 待办

- [ ] **U17 · 真机走查**：深色模式下各页对比度、下拉刷新与 LazyColumn 手势冲突、IconButton 偏移后的右边距、文字封面在小屏 3 列时的标题截断；U9 平移翻页拖动手感（25% 阈值）；U11 两档新背景下的阴影观感；U12 转场与阅读器淡入衔接
  - 2026-11-30 复核：仍未做，已归并到 **P9 · 待立项** 统一排序
- [ ] **构建环境注意**（2026-11-16 记录）：DSH 会话沙箱拒绝 Gradle 独占锁文件（`.gradle/*/fileHashes.lock`、`jvms`），agent 会话内构建需 full-access 授权跑 `./gradlew assembleDebug`；已把 `C:\Users\HQP\.gradle` 整体迁移到工作区 `.gradle-home/` 并留目录联接（junction）指向，IDE/终端手动构建不受影响

## P6 · 漫画（图片书）阅读（2026-11-20 完成）

> 起因：导入的书源里有一批 `bookSourceType=2` 的漫画源（漫画台 / 如漫画 / 嗨皮漫画 / 皮皮漫画…），原阅读器是纯文本，正文里的 `<img>` 会被当文字显示。
> 方案：引擎侧复用 legado 图片书约定（`Book.type` 含 `BookType.image`、正文走 `HtmlFormatter.formatKeepImg`、图片由 `BookHelp.saveImage` 落盘），UI 侧新增一个竖滚阅读器。

### 已完成

- [x] **M1 · 引擎解析层**：新增 `engine/.../model/comic/ComicContent.kt`（`ComicPage`/`ComicChapter`/`ComicContentParser`）
  - 三级解析：`<img>` 标签（含 `data-src/data-original/data-lazy-src/data-echo/data-url` 懒加载，`src` 是占位图时优先取 `data-*`）→ 裸 URL 行 → 整串 JSON 递归扫 `src/url/img/pic` 键
  - **踩坑**：引擎取正文会把换行压成空格（`　　url1 　　url2` 一行），按 `\n` 切只得到 1 页 → 行内再按空白切一次（`url,{"headers":…}` 这类无空格的选项不受影响）
  - 相对地址绝对化保留 `,{…}` 选项（`jsonOptionPrefix` 只切逗号，`{` 原样拼回）；`MAX_PAGES=200` 兜底
- [x] **M2 · 引擎门面**：`LegadoEngine` 新增 `isImageBook(bookUrl)`（`Book.type` 或书源 `bookSourceType`）、`getComicChapter(bookUrl, index, prefetch)`、`fetchComicPage(bookUrl, imageUrl)`
  - 章节正文走 `BookHelp.getContent` 缓存 / `WebBook.getContentAwait(needSave=false)` + `BookHelp.saveText`，**首帧不等整章下载**；图片在 `Semaphore(4)` 限流下后台预下载
  - `fetchComicPage` 首次打开撞上"预下载进行中"时会等不到文件 → 加了 2 轮重试 + 6 次轮询兜底
- [x] **M3 · UI 接线**：`ReaderBook` 增 `format: BookFormat`、`comicLoader`、`comicPageLoader`；`OnlineLibrary.load()` 按 `LegadoEngine.isImageBook` 分流（漫画书不装 `contentLoader`）；`MainActivity` Reader 路由按 `format` 分发 `ComicReaderScreen`
  - **踩坑**：`ReaderBook.id` 是 `online:<bookUrl>`，直接当书号传给引擎会"找不到书籍" → 取图闭包在 `OnlineLibrary` 里绑定真实 `bookUrl`（`comicPageLoader`）
- [x] **M4 · 漫画阅读器**：`app/.../reader/ui/ComicReaderScreen.kt`
  - 竖屏连续滚动 + 页码浮标、沉浸式工具栏（点按切换）、目录抽屉（复用 `ReaderCatalogDrawer`，带「当前」标记）、上一章/下一章 + 尾章提示、双击缩放对话框（`detectTransformGestures` 捏合/拖动）
  - 每页按需取图（引擎缓存优先，coil 磁盘缓存 `CachePolicy.DISABLED` 避免双份占用），失败显示"第 N 页加载失败 / 点击重试"
  - **踩坑**：进度恢复会把 `chapterIndex` 从 0 改到存档章，第 1 章的加载被取消后 `runCatching` 把 `CancellationException` 当错误显示成 "The coroutine scope left the composition" → 等 `progressRestored` 再拉，并显式忽略取消
- [x] **M5 · 标签可见性**：书架封面左上「漫画」角标、详情页「在线漫画源」、书源列表按 `bookSourceType` 打「漫画/音频/文件」标签；`AndroidManifest` 开 `usesCleartextTraffic`（多数漫画源是 http）

### 联调验证（emulator-5554，本地夹具 `http://127.0.0.1:8765`，`adb reverse` 打洞）

夹具：`/book/1` 详情 + `/book/1/c1.html`（`<img>` + `data-src` 懒加载 + 绝对地址混排）+ `/book/1/c2.html`（裸 URL 行，引擎会压成一行）+ 三张测试图（800×1200 / 800×600 / 800×3000 长条）。

- [x] 书架「漫画」角标、详情页「共 2 章 · 在线漫画源」
- [x] 冷启动首开：第 2 话 2 页全部下载并渲染（并发下载竞态已修）
- [x] 滚动翻页页码 1/3 → 3/3，长条图（800×3000）正常整页显示
- [x] 目录抽屉跳「第1话」：3 页（含 `data-src` 懒加载页 + 绝对地址页）全部出图
- [x] 点按切换工具栏（隐藏到只剩页码浮标）；上一章/下一章与「已是本书最后一章」
- [x] 进度写入 DataStore：书架显示 16%/75%，重开阅读器直接落在存档章
- [x] 离线重读：关掉夹具服务 + `adb reverse --remove-all` 后重开，仍能从磁盘缓存出图
- [x] 文本书回归：同源 `type=0` 的书仍进 `ReaderScreen`（显示自己的错误页，未被漫画分支抢走）
- [ ] 待验：双击缩放（`adb input tap` 双击间隔不够，自动化点不出来）；真实漫画源（设备侧对 `m.manhuatai.com` 等 https 源解析失败，本机网络也不通，需用户在可用网络下自测）

### 未做（V2 候选）

> 2026-11-30 复核：仍未做，已归并到 **P9 · 待立项** 统一排序。

- 横向翻页模式、章节间无缝衔接、超长 webtoon 分块渲染（当前 3000px 长条整图解码）、书架封面走漫画首图、离线整本下载

## P7 · 书源可用性校验（2026-11-20 完成）

> 起因：P4 定案时把「调试器」排除在最小闭环外，结果是**书源能不能用完全靠猜**——搜索失败的源只写一条
> `Debug.log`（logcat 里才看得到），书源页只有「启用/禁用」开关。用户问「使用时怎么才能知道书源的可用性」，
> 于是把上游 legado 的校验器搬成本地最小版。

### 已完成

- [x] **S1 · 引擎校验器**：`engine/.../model/SourceCheck.kt`（照 legadoT `model/CheckSource` + `service/CheckSourceService` 的判定逻辑，去掉前台 Service）
  - 单源四步：搜索（`searchUrl`+`ruleSearch`）→ 详情（`ruleBookInfo`）→ 目录（`ruleToc`）→ 正文（`ruleContent`）；任何一步异常/取空即判该步失效
  - 状态 `SourceCheck.State`（running/stage/ok/timeout/elapsedMs/message/detail/checkedAt）经 `StateFlow` 暴露，阶段迁移实时刷新
  - 单源预算 60s（`withTimeout`），并发 3 源；取消协程即中止（在跑的源恢复成非 running）
  - `respondTime` 按上游语义落库：成功 = 实测耗时、失败 = 180000 + 耗时（书架/源列表按响应时间排序时坏源自然后沉）
  - 终态用 `CacheManager` 落 JSON（`sourceCheckStates`）→ 跨重启可见；关键词同样记忆（默认「我的」）
- [x] **S2 · 门面**：`LegadoEngine.sourceCheckStates` / `sourceCheckKeyword` / `checkSources(urls=null → 全部启用, keyword, timeoutMs)` / `clearSourceChecks()`；`init()` 里 `SourceCheck.restore()`
- [x] **S3 · UI（SourceScreen）**
  - 顶栏新增校验图标（`AutoMirrored.Outlined.FactCheck`，排在「+」「批量」之前）→ 校验对话框：关键词输入 + 四步链路说明 + 开始/停止 + 清除记录
  - 行内徽标：`校验中·搜索/详情/目录/正文`（灰）、`可用 0.2s`（绿）、`超时`（橙）、`失效`（红）；点徽标 Toast 出「失败阶段 · 原因 · 耗时」或「书名 · N 章 · 耗时」
  - 统计卡状态行复用为进度/总览：校验中 `校验中 3/19`、完成后 `校验完成 1/19 可用`、重启后 `上次校验 1 可用 / 18 失效`

### 复查与加固（同日，模拟器上发现的三个问题）

- [x] **并发丢更新**：`update()` 原本 `_states.value = _states.value.toMutableMap().apply{...}`，3 源并发收尾时读-改-写互相覆盖——现象是某个源超时了却一个徽标都不显示。改用 `MutableStateFlow.update {}`（CAS 重试），`clearRunningFlags()` 同步改掉；复测两个同时超时的源现在都有「失效」
- [x] **停止 ≠ 全灭**：中途停止原本落到「校验完成 0/21 可用」，看着像整池书源全坏。改为 `已停止 已验 12/21，可用 1`（`checkStopped` 只由用户点停止置位，正常跑完不受影响）
- [x] **失败文案压成一句**：`friendlyMessage()` 把 `failed to connect to /10.255.255.1 (port 80) from /172.16.1.15` 压成「连接失败（站点不通或已换域名）」，另含 连接超时 / 域名解析失败 / 明文 HTTP 被系统拦截 / 证书校验失败；规则解析类异常仍透出原始结论

### 联调验证（emulator-5554，本地夹具 `http://127.0.0.1:8766` + `adb reverse`）

夹具与操作步骤见 `tools/source-check-fixture/`（`fixture.py` + `seed.sql` + README），截图在 `screenshots/source-check/`。

- [x] 弹窗文案/关键词默认值正确；开始后统计卡转「校验中 N/19」，行内出现「校验中·搜索」
- [x] 夹具源四步全通 → 「可用 0.2s」，点徽标 Toast「夹具之书 · 5 章 · 0.2s」
- [x] 真实站点（本机网络不通）→ 「失效」，点徽标 Toast「失败阶段：搜索 · Connection reset · 2.3s」
- [x] `respondTime` 落库正确（夹具源 210ms）
- [x] 杀进程重启 → 徽标与「上次校验 1 可用 / 18 失效」仍在（持久化生效）
- [x] 校验中点「停止」→ 徽标立刻不再转「校验中」，统计卡显示 `已停止 已验 19/21，可用 1`，弹窗回到「开始校验」
- [x] 两个同时超时的源（`10.255.255.1` 连不通 + `127.0.0.1:8767` 只连不回）都有独立结论，不再互吞状态（并发丢更新已修）
- [x] 失败点按 Toast：`失败阶段：搜索 · 连接失败（站点不通或已换域名） · 15s`、`失败阶段：搜索 · 连接超时 · 15s`

### 待办（V2 候选）

> 2026-11-30 复核归并到 **P9 · 待立项**；2026-12-18 核对已补齐部分项。

- [ ] 真实网络下对书源广场导入的源跑一轮批量校验，按结论清理失效源
- [x] 批量模式底栏加「校验所选」，只测勾选的源（`SelectionBar.onCheckSelected` 已落地）
- [x] 源列表支持按 `respondTime` 排序（2026-12-18 `SourceListModel` / `SourceSortSheet` 已落地，含默认 / 在架本数 / 响应时间三档排序）
- [ ] 超时/失效的源自动移入「校验超时/失效」分组（上游 `BookSource.getInvalidGroupNames()` 已具备识别能力，本版故意不动用户分组）

### 同期补齐、此前未入册（2026-11-19 ~ 11-20）

- [x] **书源批量管理**（`source/SourceScreen.kt`）：顶栏 `Checklist` 图标进入批量模式 → 行尾勾选框、单击/长按切换选中、全选/取消全选 → 吸底 `SelectionBar`（禁用 / 启用 / 删除，删除带确认）；批量模式隐藏书源广场入口卡、列表底部预留 132dp 防遮挡（截图 `screenshots/batch/`）
- [x] **书名/作者栏导入三入口**（`ImportMenuSheet`）：网络导入（http 链接）/ JSON 粘贴 / **剪贴板一键识别**；JSON 对话框还支持「从本地文件选择…」；失败留在弹窗内提示
- [x] **书源行内启停乐观更新**：开关即时反馈（先改本地列表实例再落库刷新），不必等 Room 往返

## P8 · 应用内更新 + 搜索/书架补强（2026-11-23 ~ 11-24 完成，2026-11-30 补记）

> 起因：两件事撞在一起 —— ① 想把包发给朋友用，sideload 分发的 App 没有商店更新通道，必须自带「发现新版本」能力；
> ② 实际用起来发现三个体验硬伤：搜索结果是按书源完成顺序上屏（看起来像按源分组，精确命中的书反而排在下面）、
> 搜索到的书必须先加书架才能读、同书多源时书架会出现重复行。
> 本轮全部代码已落地；最后一次 `assembleDebug` 产物为 11-24 16:46（晚于最后一次源码改动 11-23 22:31），**唯一未做的是签名与发版**（见待办）。

### V1 · 应用内更新（APK 自更新）

- [x] **V1.1 · 更新模块**（`app/src/main/java/com/huqp/read/update/`，7 个文件）
  - `UpdateConfig`：清单 URL 由 `gradle.properties` 的 `myread.updateManifestUrl` 经 BuildConfig 注入；空值 = 该包不带更新能力；24h 自动检查间隔、10s 连接 / 20s 读取超时
  - `UpdateManifest`：`update.json` 解析，字段名 camelCase / snake_case 双认（`versionCode`/`version_code`、`apkUrl`/`apk_url`/`download_url`…），支持 `force` 与 `minSupportedVersionCode`
  - `UpdateChecker`：比 versionCode → 流式下载到 `cacheDir/update/myread-<versionCode>.apk`（先写 `.part` 再改名，100ms 节流上报进度）→ 三段校验（sha256 / 包名 / versionCode 与清单一致），任一不过即删包报错
  - `ApkInstaller`：`canInstall()` 查「安装未知应用」授权 + `openInstallPermissionSettings()` 跳本 App 的授权页（老系统回落安全设置）+ FileProvider 交系统安装器；`res/xml/update_file_paths.xml` **只开放 `cacheDir/update/`** 一个目录
  - `UpdateController`：状态机 `Idle → Checking → Available → Downloading → NeedInstallPermission → (安装)`，失败带 `RetryAction`（CHECK/DOWNLOAD/INSTALL）供对话框给重试按钮；`autoCheck()` 24h 节流 + 「稍后」过的版本不再自动弹
  - `UpdatePrefs`：上次检查时间、「稍后」版本号（SharedPreferences）
  - `UpdateDialog`：发现新版本 / 下载进度 / 权限申请 / 失败重试 / 已是最新；`force = true` 时无「稍后」且不可点外部关闭
- [x] **V1.2 · 接线**
  - `MainActivity.AppNavHost`：`rememberUpdateController()` + 冷启动 `LaunchedEffect { updater.autoCheck() }`；`UpdateDialogHost(updater)` 挂在根组合上（任何页面含阅读器都能弹）
  - `MainScreen(onCheckUpdate)` → `SettingsScreen(onCheckUpdate)` → 设置页「关于 · 检查更新」
  - `AndroidManifest` 加 `REQUEST_INSTALL_PACKAGES` + FileProvider（`${applicationId}.fileprovider`）
- [x] **V1.3 · 发版工具与文档**
  - `tools/publish-update.ps1` + `.bat`（纯 ASCII 规避 PowerShell 5.1 的 GBK 解析问题）：读 `versionCode`/`versionName` → `assembleRelease` → `apksigner` 验签 → `aapt2 dump badging` 校验 APK 的 versionCode 与清单一致（防止「永远提示没有更新」）→ 复制到 `dist/` + 算 size/sha256 + 写 `dist/update.json`
  - `docs/应用内更新-发版与更新清单.md`：原理链路图、签名硬约束、发版三步、`update.json` 字段表、直链要求（90% 的坑）、托管方案对比、本地联调步骤、常见坑
- [x] **V1.4 · 本地联调跑通**（模拟器 + `python -m http.server`，夹具在 `.tmp/updserve/`）
  - `update.json`（versionCode 2 / 1.1 / sha256 已填）→ 冷启动弹「发现新版本 1.1 · 当前版本 1.0 → 1.1 · 更新说明 · 安装包 34.0 MB」（`.tmp/shot5.png`）
  - 点「立即更新」→ 下载 → 系统安装器确认页（`.tmp/s_t5.png`，包名与图标正确，说明包名/版本校验通过）

### V2 · 搜索相关度排序

- [x] **S1 · 引擎侧排序**（`LegadoEngine.sortByRelevance` / `relevanceScore`）
  - 旧行为：结果按书源完成顺序上屏，一个源的结果连着出现，观感像「按书源分组」
  - 新行为：命中强度分档（书名完全相等 1000 > 作者完全相等 900 > 书名前缀 820 > 书名包含 640 > 作者前缀 520 > 作者包含 380 > 兜底），同档内按「关键词在书名中出现位置越靠前越高」微调，多源命中 +6/源（最多 5 源，只做同层微调不跨档）
  - 兜底档：书源返回的模糊结果（搜「神通者」带出「龙者」「神魂至尊」）按「关键词字符覆盖率 + 书名/作者开头连续命中长度」给分，仍低于「书名包含」整词一档
  - 流式搜索的每个快照也走同一排序（不是只在最终结果排），所以先到的那批结果上屏就是有序的
- [x] **S2 · UI 侧**（`bookshelf/BookSearch.kt`）
  - 书城页下线，搜索整体迁进书架页：`BookSearchBar` 胶囊栏（替换原「我的书架」栏）+ 全屏 `BookSearchView`
  - 搜索态由路由壳层 `AppNavHost` 持有（点结果进详情再返回，结果不丢）
  - 结果行：文字封面 + 衬线书名 + 作者 + 最新章 + 来源名；流式搜索时底部提示「正在搜索其余书源…」；「没有搜到」空态只在真正点过搜索后出现（`hasSearched`）
  - 调试入口：`am start --es q 关键词` 注入关键词并自动开搜（仅 debuggable 包，模拟器/CI 输入不了中文）
- [x] **S3 · 验证截图**（`screenshots/search-rank/01`、`02`）
  - 01：搜「神通者」—— 精确同名置顶，其后依次是包含「神通者」的书（背叛人间的神通者 / 神通寺 / 神通不朽），不再是按书源成块
  - 02：同一批前缀命中（神通渡世 / 神通纪元 / 神通如意传 / 神通异世录 / 神通镇万界）按书名长度与字典序稳定排列

### V3 · 阅读器内「加入书架」

- [x] **B1 · 数据层**：`Book.onShelf` 字段（`@ColumnInfo(defaultValue = "1")`）+ Room **71 → 72 AutoMigration**（老数据默认 1 = 已在书架，不改变既有书架）
  - `BookDao`：`webBooks` / `hasUpdateBooks` 查询加 `onShelf = 1` 过滤；新增 `getWebBookByNameAuthor` / `listWebBooksByNameAuthor`
  - `LegadoEngine`：`setBookOnShelf` / `isOnShelf` / `getCachedSearchBook`
- [x] **B2 · 门面**：`OnlineLibrary.isOnShelf` / `addToShelfFromReader`
  - 书通常已在库里（只是 `onShelf = false`），直接置位；记录被换源/删除带走时用搜索缓存 `SearchBook` 重建；缓存也没了才返回 false（UI 提示「书源信息已失效，请回书架重新搜索」）
- [x] **B3 · UI**：`ReaderToolbar.ReaderTopBar` 右侧三态 —— `null` 不占位 / `false` 可点的「加入书架」胶囊 / `true` 灰字「已加书架」
- [x] **B4 · 验证截图**（`screenshots/search-rank/05`、`06`、`07`）

### V4 · 书架「一本书一条」

- [x] **D1 · 入架去重**（`LegadoEngine.addSearchBookToShelf`，返回 `ShelfAddResult`）
  - 同 bookUrl 已存在 → **只补空字段**（封面/简介/最新章节/字数/kind/wordCount），绝不整行覆盖 —— 否则会把 `totalChapterNum` / `durChapter*` / `lastCheckCount` 冲成 0，下次检查更新会把整本都算成新章节、书架角标全亮
  - 同名同作者已在别的书源 → 视为**换源**：删旧行 + 删旧目录缓存 + 按新源重建，`carryOverUserData` 搬过分组/排序/自定义封面简介标签/阅读位置，返回旧 `bookUrl` 供调用方迁移阅读进度
  - 都没有 → 直接插入
- [x] **D2 · 换源进度迁移**（`OnlineLibrary.addToShelf`）：旧 id 的 DataStore 进度写到新 id 并清掉旧 id；返回 `switchedFromOrigin` 供 UI Toast「已换源：旧源 → 新源」
- [x] **D3 · 书名/作者归一化**：书源常把「第N章 …」塞进书名（`神通者\n第227章 白玉门户`），`normalizeBookText()` 只留第一行；`BookDao` 另加 `trimNewlineInName` / `trimNewlineInAuthor` 历史数据清洗 SQL，由 `LegadoEngine.init` 丢到 IO 作用域跑一次（Room 不允许主线程访问，失败不影响启动）
- [x] **D4 · 删除连带**：`removeBook` 把同名同作者的**多源残留一起删**（书架只保留一条，删就删干净），返回全部 `bookUrl` 供调用方清进度
- [x] **D5 · 验证截图**：`screenshots/search-rank/04`（书架一行、无重复）、`08`（加入书架后回到书架）

### V5 · 追更（检查书源更新）

- [x] **W1 · 引擎**：`LegadoEngine.checkBookUpdate(bookUrl)` → `BookUpdateInfo`（章节总数 / 新增数 / 最新章节标题与时间 / 检查时间）
  - 目录拉取失败返回 null（不写库不清缓存，书架静默忽略）
  - **首次拉目录只建立基线**（`beforeCount <= 0` 时 `newCount = 0`），否则刚入架/刚换源的书会被算成「整本都是新章节」
  - `BookChapterList` 同步加同款基线判断
- [x] **W2 · 角标语义**：`markUpdateSeen` 在进入阅读器时清 `lastCheckCount`（保留 `lastCheckTime`）；书架封面右上角强调色圆形数字徽标（>99 显示 99+，U5 已定的降噪样式），封面下「更新至 …」用强调色
- [x] **W3 · 触发方式**：进书架自动检查一次（`STALE_CHECK_MS = 30 分钟` 限流，只查超期的书）+ 下拉刷新（`PullToRefreshBox`）全量检查；结果提示 3 秒自动消失

### V6 · 真机端到端验证（2026-12-01，雷电模拟器）

设备：`emulator-5554`（model 25102RKBEC），**Android 9 / SDK 28**，1080×1920 @480dpi。
夹具：`.tmp/e2e/`（`update.json` + v2 的 `myread-1.1.apk`），`python -m http.server 8000` + `adb reverse tcp:8000`。
截图：`.tmp/verify/01-shelf.png` ~ `09-latest.png`。

- [x] **签名包可装可跑**：`adb install -r app-release.apk` → Success；冷启动 3.0s，书架空态 / 搜索胶囊 / 三页签渲染正常
- [x] **空清单地址兜底**：清单为空的包点「检查更新」→ 弹「更新失败 · 当前安装包未配置更新源（myread.updateManifestUrl 为空）」，**不崩**
- [x] **冷启动静默检查**：v1（注入 `myread.updateManifestUrl`）重启后服务端收到 `GET /update.json`，弹「发现新版本 1.1 · 当前版本 1.0 → 1.1」+ 更新说明 + 安装包 9.5 MB
- [x] **下载 + 校验**：点「立即更新」→ `GET /myread-1.1.apk` 流式下载 → sha256 / 包名 / versionCode 三段校验通过
- [x] **拉起系统安装器**：Android 9 上直接弹出「你确定需要安装此应用吗」（说明 `REQUEST_INSTALL_PACKAGES` + FileProvider 路径正确，未额外拦「未知来源」）
- [x] **覆盖升级成功**：安装后 `versionCode=2 / versionName=1.1`；`firstInstallTime=22:49` 未变、`lastUpdateTime=22:57` → **确认是覆盖安装，数据未清**
- [x] **升级后可用**：启动正常，设置页底部显示 `MyRead 1.1`
- [x] **已是最新**：对 versionCode=2 的包手动检查 → 弹「已是最新版本 · 当前版本 1.1 已是最新」
- [x] **24h 节流**：再次冷启动，服务端 `GET /update.json` 计数 3 → 3（未重复请求）

未覆盖：书架当时为空，**「书架/进度/书源内容保留」只验证了机制（firstInstallTime 未变），没验证实际数据**；`force=true`、`minSupportedVersionCode`、「稍后」后不弹未单独测（复用同一节流/状态开关）。

> 测试用的 `versionCode=2` 是临时改在 `app/build.gradle.kts` 里的，**测完已还原为 1 / "1.0"**；设备上留的是 v2 测试包。`AGP 9` 不认 `-Pandroid.injected.version.code` 注入，要改版本只能改 build.gradle.kts。

### P8 待办

- [x] **签名（2026-12-01 完成）**
  - 签名库：根目录 **`1myread`**（用户确认，**只读使用，不要移动/改名/重生成/删除**）
  - `keystore.properties` 已建（`storeFile=1myread` + 密码/alias），`.gitignore` 已排除；`assembleRelease` 产出 `app-release.apk`，v2 签名校验通过，证书 `CN=myRead`
  - 注意：`1myread` 没有 `.jks` 扩展名，原来的 `*.jks` 规则盖不住它 —— 已在 `.gitignore` 补一条 `/1myread`（只加忽略规则，签名库本身原样未动）
- [ ] **发版（签名已通，差三件事）**
  - `versionCode` 从 1 改成 2（**唯一硬要求**：不 +1 的话装了 v1 的机器永远收不到更新提示），`versionName` 同步改号
  - `myread.updateManifestUrl` 填上托管地址（Gitee raw / OSS / 自己的域名），否则包内更新功能等于关闭
  - 跑 `tools/publish-update.bat -ApkBaseUrl <直链前缀> -ChangelogFile changelog.txt` 生成 `dist/` 的 APK + `update.json` 并上传
  - 首次对外发包前定死 keystore：换库 = 老用户必须先卸载（数据全丢），`applicationId` 也不能变
- [x] **真机/模拟器验收（2026-12-01 完成，见 P8·V6）**
  - 旧 release 包 → 新 release 包覆盖安装链路（下载 → 校验 → 系统安装器 → 覆盖成功）已在 Android 9 模拟器跑通
  - 冷启动静默检查、24h 节流、「已是最新」、空清单地址兜底均已验证
  - 剩余未覆盖：书架有数据时的「进度/书源保留」、`force=true`、「稍后」后不弹
- [ ] **已知简化**
  - 更新下载无断点续传/差分（30MB 级当前没必要）
  - 用 `ACTION_VIEW` 拉起安装器而非 `PackageInstaller` Session API（拿不到精确安装进度）
  - `.tmp/updserve/myread-1.1.apk` 与 `.tmp/e2e/myread-1.1.apk` 都是**测试包**（后者是 release 签名但版本号是临时改的），**不能对外发**

## P9 · 待立项

> 候选来源：P5/P6/P7 的 V2 遗留 + 已写好方案但未动工的部分。排序按「用户可感知收益 ÷ 工作量」。

- [ ] **立体书架（3D shelf）**：`docs/立体书架-机制拆解与Compose移植方案.md` 已写完机制级方案（伪 3D 斜投影 + 惯性吸附 + 无限循环 carousel + 焦点书抬升），代码里**零实现**（`BookshelfScreen.ShelfGrid` 目前是 `chunked(3)` 普通 Row）。估 1~2 周，值得单独立项
- [ ] **U17 真机走查**（P5 遗留）：深色模式各页对比度、下拉刷新与 LazyColumn 手势冲突、IconButton 偏移后右边距、小屏 3 列书名截断、U9 平移翻页 25% 阈值手感、U11 两档新背景阴影观感、U12 转场与阅读器淡入衔接
- [ ] **P7 V2（剩余）**：超时/失效源自动分组（引擎 `BookSource.getInvalidGroupNames()` 已具备识别能力）；真实网络批量校验后的一键清理失效源（注：批量「校验所选」与按 `respondTime` 排序已落地）
- [ ] **P6 V2**：横向翻页、章节间无缝衔接、超长 webtoon 分块渲染（当前 3000px 长条整图解码）、书架封面走漫画首图、离线整本下载
- [x] **换源**（在线小说已落地）：阅读器及 `BookLoadErrorPage` 已接入 `SourceSwitchSheet`，配合 `OnlineLibrary.switchSource` / `recoverSourceSwitch` 与 `LegadoEngine` 候选校验完成事务性换源与进度迁移

## 文件整理（2026-12-08）

- 清理 `.tmp/`、`.tmp-m0/` 中的旧测试 APK、数据库副本、日志与截图，以及 `app/release/` 的过期安装包；上文指向这些目录的路径仅为历史联调记录。
- 清理空实验目录 `app/buildX/`、`app/fresh2/`、`app/src/aapttest/`、无关的 `tools/tvbox-probe/`、根目录构建报告、原书城占位文件与 Android Studio 示例测试。
- 完善 `.gitignore`：排除工作区 Gradle 用户目录、临时目录、实验输出、生成的 IDE 模块配置、Python 缓存及本机验收截图 `screenshots/`。
- 保留源码、资源、Room 全部历史 schema、Gradle Wrapper、设计稿、方案文档和可复用测试工具；签名库及本机签名配置原样保留并忽略。
- 新增根目录 `README.md`，说明构建入口与提交范围。

## 近期迭代（2026-12-18）

- [x] **阅读进度按总章数动态重算与追更同步**
  - `ReaderPreferences.kt`：`ReadingProgress` 持久化格式向后兼容扩展为 5 段（追加 `chapterCount`，兼容旧 3/4 段存档）；新增 `resolveFraction` / `displayPercent` / `displayBarFraction` / `rebasedTo` 及 `ReaderPreferences.syncChapterCounts`
  - 追更联动：`LegadoEngine.BookUpdateInfo` 与 `OnlineLibrary.UpdateResult` 透传 `previousChapterCount`；`BookshelfScreen.checkUpdates` 在 `NonCancellable` 中批量重算进度并保留原 `updatedAt`（不打乱书架最近阅读排序）；残缺目录短于当前阅读章时不覆写持久化基准
  - 展示与写入对齐：书架焦点卡/网格、`BookDetailScreen` 统一按最新 `book.chapterCount` 换算进度与章节显示（未读至末章最高显示 99%）；`ReaderScreen`、`ComicReaderScreen` 与 `OnlineLibrary.switchSource` 保存进度时写入 `chapterCount`；修复本地导入书 `ImportedBookMeta.toShelfBook()` 漏传 `totalChapterCount`
  - 测试：新增本地单测 `app/src/test/java/com/huqp/read/reader/prefs/ReadingProgressTest.kt`（6 用例）
- [x] **书源页在架关联、筛选与排序重构**
  - 引擎侧：新增 `ShelfBookRef` 投影实体，`BookDao.observeShelfBookRefs()` 按 `durChapterTime DESC, bookUrl` 实时观察在架在线书籍，`LegadoEngine.observeShelfBookRefs()` 经 `distinctUntilChanged()` 暴露给 UI
  - 列表模型与控件拆分：从 `SourceScreen.kt` 拆出 `SourceListModel.kt`（`SourceOrder` / `CheckFilter` / `SourceFilters` / `SourceFilterCounts` / `inUse` / `forDisplay`）、`SourceListControls.kt`（`SourceListToolbar` / `SourceFilterSheet` / `SourceSortSheet`）与 `SourceBooksSheet.kt`（单源在架书籍 3 列封面抽屉）
  - 交互能力：书源顶栏重构为分栏标题 + 书源广场 + 更多菜单；新增「全部 / 在用」范围切换、启用状态 × 校验结果组合筛选面板（含实时计数与已选条件条）、默认 / 在架本数 / 响应时间三档排序；列表每行展示在架本数，点击整行弹出 `SourceBooksSheet` 查看关联书籍
  - 测试：新增本地单测 `app/src/test/java/com/huqp/read/source/SourceListModelTest.kt`（5 用例）与仪器测试 `app/src/androidTest/java/com/huqp/read/SourceShelfUsageTest.kt`（2 用例，覆盖 Room `observeShelfBookRefs` 换源/移出书架与 `SourceBooksSheet` UI）

## 关键文件索引

- 共享组件：`app/src/main/java/com/huqp/read/ui/components/AppComponents.kt`（含 `AppShapes` 圆角令牌、`BookCoverAuto`/`TextBookCover`、U13 `EmptyState`/`EmptyStateAction`）
- 阅读器翻页：`reader/ui/CurlPageTurn.kt`（仿真卷页）与 `reader/ui/SlidePageTurn.kt`（U9 平移翻页），ReaderScreen 按 PageTurnMode 装配
- 主题：`ui/theme/Color.kt` `Type.kt` `Theme.kt`（衬线：`AppType.bookTitle` 等用 `BookSerifFamily`）
- 页面：`bookshelf/BookshelfScreen.kt` `source/SourceScreen.kt` `settings/SettingsScreen.kt`
  - 原 `bookstore/BookstoreScreen.kt` 占位文件已在 2026-12-08 整理时删除；搜书入口为 `bookshelf/BookSearch.kt`
- 导航壳：`MainScreen.kt`（Tab 状态切换），入口 `MainActivity.kt`
- 书封资源：`res/drawable-nodpi/cover_{jianlai,yede,fanren}.webp`；字体：`res/font/noto_serif_sc.ttf`
- 漫画：解析 `engine/src/main/java/io/legado/app/model/comic/ComicContent.kt`，门面 `engine/.../LegadoEngine.kt`（`isImageBook`/`getComicChapter`/`fetchComicPage`），阅读器 `app/.../reader/ui/ComicReaderScreen.kt`，分流 `reader/library/OnlineLibrary.kt` + `MainActivity.kt`
- 书源校验与管理：引擎 `engine/.../model/SourceCheck.kt`、`engine/.../data/entities/ShelfBookRef.kt`、`BookDao.observeShelfBookRefs` + 门面 `LegadoEngine.sourceCheckStates/checkSources/observeShelfBookRefs`；UI `app/.../source/SourceScreen.kt`、`SourceListModel.kt`（筛选/排序/在用统计）、`SourceListControls.kt`（工具栏/筛选与排序抽屉）、`SourceBooksSheet.kt`（在架书单抽屉）；本地夹具 `tools/source-check-fixture/`
- 应用内更新：`app/.../update/`（`UpdateConfig` 清单地址 / `UpdateManifest` 解析 / `UpdateChecker` 下载校验 / `ApkInstaller` 拉起安装器 / `UpdateController` 状态机 / `UpdateDialog` UI / `UpdatePrefs` 节流）；FileProvider 路径 `res/xml/update_file_paths.xml`（只开 `cacheDir/update/`）；发版脚本 `tools/publish-update.ps1` + `.bat`；说明文档 `docs/应用内更新-发版与更新清单.md`
- 搜索排序：`engine/.../LegadoEngine.kt` 的 `searchBook`（流式快照）/ `sortByRelevance` / `relevanceScore`；搜索 UI `app/.../bookshelf/BookSearch.kt`（`BookSearchState` / `BookSearchBar` / `BookSearchView`）
- 书架去重与换源：`LegadoEngine.addSearchBookToShelf`（`ShelfAddResult`）/ `mergeBookInfo` / `carryOverUserData` / `removeBook` / `setBookOnShelf` / `isOnShelf` / `getCachedSearchBook` / `commitSourceSwitch`；DAO `BookDao.getWebBookByNameAuthor` / `listWebBooksByNameAuthor` / `trimNewlineInName`；进度迁移 `OnlineLibrary.addToShelf` / `addToShelfFromReader` / `switchSource` / `recoverSourceSwitch`；UI `reader/ui/SourceSwitchSheet.kt`
- 追更与进度同步：`LegadoEngine.checkBookUpdate`（含 `previousChapterCount`）/ `markUpdateSeen` + `BookChapterList`（首拉只建基线）；进度重算 `ReadingProgress.resolveFraction/rebasedTo` + `ReaderPreferences.syncChapterCounts`；UI `BookshelfScreen`（`checkUpdates` / `PullToRefreshBox` / 封面角标 / 「更新至 …」）
- 阅读器加书架：`ReaderToolbar.ReaderTopBar(onShelf/onAddToShelf)` + `ReaderScreen`（`onShelf` 状态与 Toast）
- 数据库版本：`engine/.../data/AppDatabase.kt` **version = 72**，71→72 为 `books.onShelf` 的 AutoMigration；schema JSON 在 `engine/schemas/io.legado.app.data.AppDatabase/`

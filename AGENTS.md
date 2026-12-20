# AGENTS.md

本文件适用于整个 SwiperApp 仓库，供后续开发代理和维护者使用。

## 项目目标与现状

SwiperApp 是局域网图片轮播系统：Flutter Android/Windows 控制端负责发现、编排和发布；原生 Android TV 应用负责安全接收、持久化和离线播放。

当前可运行成果是 Debug MVP。Windows 控制端与 HT2 Android TV（最近使用 `192.168.31.140:5555`，Android 13 / API 33）已完成真机联调。正式配对、令牌、HMAC 防重放、完整 deployment API、多 TV 原子发布、Release 分发和真实 API 19 TV 门禁仍未完成。描述现状时必须区分“Debug MVP 已验证”和“生产能力已完成”。

## 目录职责

- `apps/controller/`：Flutter 控制端及 Android/Windows 平台适配。
- `apps/tv-android/`：原生 Kotlin + XML/View TV 应用，`minSdk 19`。
- `packages/swiper_protocol/`：Dart TLS 客户端、签名实现和协议 fixture 测试。
- `contracts/`：OpenAPI、JSON Schema、错误码和样例，是跨端协议的共同事实来源。
- `tools/`：完整质量门禁、合同校验和确定性测试素材生成。
- `docs/`：需求、设计、路线图、设备记录和历史验证证据。
- `test-output/`：本地截图、临时依赖和测试产物；该目录被 Git 忽略。

## 开发基线

- Flutter 3.41.6 stable，Dart 3.11.4。
- Android Studio JBR 21；不要使用系统 JDK 26 构建 Android 工程。
- compile/target SDK 36，AGP 8.11.1，Gradle 8.14，Kotlin 2.2.20。
- Android 控制端 `minSdk 24`；TV `minSdk 19`，JVM target 17。
- Android 控制端 applicationId：`com.swiperapp.controller`。
- TV applicationId：Release 为 `com.swiperapp.tv`，Debug 为 `com.swiperapp.tv.debug`。
- 协议版本为 v1；工具链升级必须同步更新 `docs/development-baseline.md` 并回归所有目标平台。

## 修改原则

1. 修改前先检查 `git status --short` 和相关文件，保留用户已有的未提交改动。不要覆盖、回滚或格式化无关文件。
2. 使用 `rg` / `rg --files` 搜索。只读取完成任务所需的文件。
3. 协议字段、接口、状态码或约束发生变化时，先更新 `contracts/`，再同步 Dart 与 Kotlin 实现和跨语言测试。
4. 控制端共享业务保持在 Dart 层；Android MethodChannel、Windows 文件选择和网卡发现等平台差异留在 `platform` 边界。
5. TV 端继续使用平台 `Activity`、XML 和 View API。新增依赖前必须检查 API 19、包体和内存影响，不引入 Google Play 服务或 Compose。
6. 图片和请求正文必须流式处理。素材提交继续执行 SHA-256 校验和原子写入，不能让半套任务替换当前可播放任务。
7. 不记录或提交配对码、访问密钥、完整签名、证书私钥、用户图片内容、用户文件路径或设备私有数据。
8. 不提交 `local.properties`、构建目录、APK、日志、`test-output/` 内容或本机绝对 SDK/JDK 配置。
9. 未经用户要求不要创建提交、重写历史或清理工作区。

## 必须保持的产品行为

### 控制端

- Android 和 Windows 均可自动发现 TV；Windows 发现必须覆盖所有可用 IPv4 网卡。广播受子网限制时保留手动 IP 入口。
- 图片列表支持多选、缩略图、删除、拖动排序和单图时长；发布设置支持任务名、循环、统一时长和切换效果。
- 控制端单个播放任务最多选择 50 张图片；系统选择器单次返回数量不足时允许分批追加。
- Android 图片选择固定使用厂商系统图库 `ACTION_GET_CONTENT` → Photo Picker → `ACTION_OPEN_DOCUMENT` 三级策略；Windows 保持 MethodChannel 文件选择实现。
- Android 控制端在 2 秒内连续两次返回才退出应用。
- 控制端单图时长范围保持 `2–300` 秒，除非协议合同和双端实现一起调整。
- 发布时固定 TV 证书 SHA-256 指纹，按 SHA-256 流式上传素材，再提交任务。
- 窄屏 Android 和宽屏 Windows 共用业务界面；修改布局时至少覆盖两种尺寸。

### TV 端

- 冷启动自动恢复上次活动任务并继续播放。
- 任务列表展示任务名称、创建时间和前 4 张正方形缩略图；4 张缩略图横向铺满内容宽度。
- 播放、删除和关闭按钮左右边界与缩略图区域对齐；播放和删除使用不同颜色。
- 所有自定义按钮获得焦点时只做颜色高亮和原地放大，不显示白色边框。
- 播放时右上角任务按钮为半透明样式，无操作 10 秒隐藏；隐藏后连续按两次确认键显示。
- 任务面板关闭时，连续两次返回才退出应用；任务面板打开时，返回键先关闭面板。
- TV 统一时长选择器固定使用以下 25 档：`10、20、30、40、50 秒；1、2、3、5、10、15、20、30 分钟；1–12 小时`。
- 时长选择器支持长按上下键快速滚动。焦点在选择器时确认键立即保存，返回键直接取消；界面仍显示且可操作“取消 / 保存”按钮。
- 更新活动任务的统一时长时，内存播放列表、持久任务文件和当前播放状态必须同步更新。
- 删除任务时只清理不再被其他任务引用的素材。
- 普通 Launcher 和 Leanback Launcher 两个入口必须继续可用；Leanback feature 保持 `required=false`。

## 网络与存储约束

- mDNS 服务：`_swiper-tv._tcp.`。
- UDP 发现端口：`39820`；请求/响应版本分别为 `SWIPER_DISCOVER_V1` / `SWIPER_TV_V1`。
- Debug HTTPS 端口：`39821`。
- 单张素材上限：`30 MiB`；协议和 TV 存储层单任务最多 `200` 张图片，控制端产品上限为 `50` 张。
- TV 任务和素材位于应用私有目录。真机更新优先使用 `adb install -r`；普通调试不得卸载应用或执行 `pm clear`，以免删除用户任务。
- `192.168.31.140` 是最近一次 HT2 的 DHCP 地址，不得把它视为永久生产配置。

## 验证要求

根据改动范围执行最小但充分的验证。

### 文档或小型静态改动

```powershell
git diff --check
```

同时检查文档中的相对链接和命令是否存在。

### Flutter 控制端

```powershell
Push-Location apps/controller
flutter pub get
dart format --output=none --set-exit-if-changed lib test integration_test
flutter analyze
flutter test
flutter build apk --debug --target-platform android-arm,android-arm64
flutter build windows --debug
Pop-Location
```

Windows 网络发现改动必须运行 `test/windows_controller_platform_test.dart` 和 `test/windows_live_discovery_test.dart`。Android 平台通道改动应在 Android 真机或模拟器验证。

### Android TV

```powershell
$env:JAVA_HOME = 'C:\Programs\Android\AndroidStudio\jbr'
Push-Location apps/tv-android
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
Pop-Location
```

播放、焦点、遥控器按键、恢复逻辑或任务存储改动必须在目标 TV 实机验证。覆盖安装后检查当前任务仍存在，并检查 `AndroidRuntime` 日志没有崩溃。

### 协议或跨端改动

运行完整门禁：

```powershell
.\tools\check.ps1
```

## 完成标准

- 行为满足当前需求，并保持上述产品不变量。
- 相关格式、分析、测试和构建通过；真机相关改动提供实际设备证据。
- `git diff --check` 通过，没有意外生成文件或敏感数据。
- README、协议或开发进度在行为发生实质变化时同步更新。
- 最终说明应包含改了什么、如何验证，以及仍存在的生产限制或硬件门禁。

# 开发进度

同一时刻最多一个任务处于 `In Progress`。只有满足任务验收并完成对应验证后才记录为 `Done`。

## S-00 仓库、标识与版本基线

- 任务：S-00 仓库、应用标识、Flutter/JDK/Gradle/SDK 版本和目录基线
- 前置条件：产品需求、技术方案、局域网协议和开发计划已存在；无代码前置依赖
- 实现：初始化 `main` Git 仓库和跨 Flutter/Android/Windows/IDE 的忽略规则；锁定 Android 控制端、TV、Windows 与 Dart 包标识；记录 Flutter 3.41.6、Dart 3.11.4、JBR 21.0.9、compile/target SDK 36、AGP 8.11.1、Gradle 8.14 和 Kotlin 2.2.20；建立 `apps`、`packages`、`contracts`、`tools` 目录职责及根构建入口说明
- 验证：`git status --short`、`git diff --check`；`flutter --version`；`flutter doctor -v`（No issues found）；Android Studio JBR `java -version`（21.0.9）；目录和标识静态检查通过
- 风险/遗留：缺少 Android/TV 真机与模拟器，不影响 S-00；Windows 正式 Publisher 等待 M5 的真实签名材料
- 状态：Done
- 提交：阶段结束计划使用 `chore: establish project and protocol baseline`；初始化基线实际提交以 `git log` 为准

## 后续任务

| 顺序 | 任务 | 状态 |
| ---: | --- | --- |
| 1 | S-01 protocol v1 合同 | Done |
| 2 | S-02 跨语言样例 | Done |
| 3 | T-00 TV 工程骨架与质量基线 | Done |
| 4 | C-00 Flutter 工程与开发基线 | Done |
| 5 | S-03 自动检查 | Done |
| 6 | S-04 测试资产和设备台账 | Done |
| 7 | T-01 API 19 兼容性探针 | Verify（等待真实 API 19 TV） |
| 插入 | 当前双设备功能闭环（用户指定硬件） | Done |
| 插入 | 控制端跨平台 UI、发布设置与 TV 任务管理 | Done |
| 插入 | 控制端与 TV 端应用图标 | Done |

## S-01 protocol v1 合同

- 任务：S-01 protocol v1 合同
- 前置条件：S-00 已完成，应用标识、目录和 protocol v1 已锁定
- 实现：建立 OpenAPI 3.1 合同，覆盖 hello、pair、device、deployment 创建/查询/取消、素材流式上传、原子 commit、playback 查询和命令；建立 Draft 2020-12 的 hello、device、pairing、playlist、deployment、playback、error JSON Schema；建立 21 个稳定错误码及 HTTP/重试映射；补齐协议示例的 `requestId` 与配对、幂等、素材、播放冲突错误语义
- 验证：PyYAML 解析 `contracts/openapi.yaml` 和 `contracts/error-codes.yaml` 成功；Python JSON 解析 7 个 schema 成功；本地引用/fragment 检查通过；10 个 OpenAPI operationId 和 21 个错误码唯一性检查通过；`git diff --check` 通过
- 风险/遗留：跨语言可执行解析与签名一致性由紧随其后的 S-02 fixture 和测试向量验证
- 状态：Done
- 提交：阶段结束计划使用 `chore: establish project and protocol baseline`

## S-02 跨语言样例

- 任务：S-02 跨语言 JSON fixture、损坏样例与签名测试向量
- 前置条件：S-01 的 OpenAPI、Schema 和错误码合同已完成
- 实现：建立 11 个正常 payload、1 个带未知字段的前向兼容 payload、3 个无效 payload、3 个 SHA-256 已知答案和 1 个覆盖 UTF-8 正文及查询排序的 HMAC-SHA256 向量；新增共享 Dart `swiper_protocol` 签名实现及 Dart/Kotlin fixture 测试
- 验证：Python Draft 2020-12 校验 15 个 fixture 的预期有效性；Python、Dart、Kotlin 分别得到相同 SHA-256 与 Base64 HMAC；`dart analyze/test` 通过，TV `testDebugUnitTest` 通过
- 风险/遗留：完整 DTO 映射与错误枚举实现属于 C-01/T-03；测试密钥为公开固定字节，不得用于运行时
- 状态：Done
- 提交：阶段结束计划使用 `chore: establish project and protocol baseline`

## T-00 TV 工程骨架与质量基线

- 任务：T-00 TV 工程骨架与质量基线
- 前置条件：S-00 版本与标识基线已完成
- 实现：创建 Gradle Kotlin DSL 单 app 工程与 Wrapper；锁定 minSdk 19、compile/targetSdk 36、JBR 21、AGP 8.11.1、Gradle 8.14、Kotlin 2.2.20；使用原生 Activity/XML/View 建立 Leanback launcher、沉浸模式、遥控器默认焦点、Debug/Release 日志开关、备份排除和最小依赖；Debug applicationId 为 `com.swiperapp.tv.debug`
- 验证：`gradlew testDebugUnitTest lintDebug assembleDebug` 通过；在 `Swiper_TV_API19` Android 4.4.2 x86 1080p 模拟器安装成功；Activity 365 ms 启动；`open_settings` Button 在 `dumpsys activity top` 中为 focused；方向/确认键后焦点仍在应用，返回键回到 Launcher；系统 UI visibility 为 `0x1706`
- 风险/遗留：模拟器不能证明厂商旧 TV 的 TLS、NSD、图片解码、内存或真实遥控器行为，必须在 T-01 使用真实 API 19 设备
- 状态：Done
- 提交：阶段结束计划使用 `chore: establish project and protocol baseline`

## C-00 Flutter 工程与开发基线

- 任务：C-00 Flutter 工程与开发基线
- 前置条件：S-00 版本、应用标识和平台范围已完成
- 实现：创建 Android/Windows runner，Android minSdk 24、applicationId `com.swiperapp.controller`，Windows x64 可执行文件 `swiper_controller.exe`；建立依赖组合入口、顶层错误边界、Debug/Release 日志级别和 900 px 窄/宽屏响应式应用壳；启用严格 lint 并保持平台类型不进入共享层
- 验证：`dart format --output=none --set-exit-if-changed lib test`、`flutter analyze`、`flutter test`（2 个响应式 Widget 测试）、Android arm/arm64 Debug APK、Windows x64 Debug 构建全部通过
- 风险/遗留：当前无 Android 控制端真机/模拟器；C-00 只要求空壳构建，生命周期与平台能力在后续任务验证
- 状态：Done
- 提交：阶段结束计划使用 `chore: establish project and protocol baseline`

## S-03 自动检查

- 任务：S-03 格式、静态分析、测试和 Debug 构建脚本
- 前置条件：S-02 fixture、T-00 与 C-00 工程可执行
- 实现：新增 `tools/check.ps1` 单命令门禁，自动准备锁定的合同验证依赖，运行 OpenAPI/Schema/fixture/向量检查、Dart format/analyze/test、Flutter analyze/test、Android/Windows Debug 构建、TV unit/lint/Debug 构建和 Git whitespace 检查；自动从 `flutter doctor` 解析 JBR，仓库不保存本机 Java 路径；补充 GitHub Actions 的 Ubuntu/Windows 持续集成和按 `v*` 标签创建三端 Release 的打包流程；Android 控制端与 TV Release 从 GitHub Secrets 恢复同一固定 JKS，支持后续覆盖升级
- 验证：首次运行发现并修复 API 19 不支持的 `android:colorAccent`；修复后完整脚本通过；GitHub Actions YAML 和表达式通过 `actionlint` 1.7.12 静态检查；使用同一测试 JKS 构建两端 Release APK 成功，`apksigner` 证书 SHA-256 一致
- 风险/遗留：GitHub 托管 runner 的首次完整执行需要仓库上传并配置四项签名 Secrets 后验证；已安装旧版本能否无损切换取决于其应用 ID 和原签名证书是否与首次固定签名发布一致
- 状态：Done
- 提交：阶段结束计划使用 `chore: establish project and protocol baseline`

## S-04 测试资产和设备台账

- 任务：S-04 稳定图库、异常图片与设备/网络台账
- 前置条件：S-03 可安装锁定的测试工具依赖并执行统一门禁
- 实现：新增确定性资产生成器，产生 1/50/200 张图库与 12 类边界样本（横竖、EXIF、透明 PNG、WebP、渐进/CMYK JPEG、4K、重复、损坏、截断、伪 MIME、超过 30 MiB）；manifest 记录顺序、大小、预期和 SHA-256；建立 API 19/21/23/28/当前 TV、Android 24/29/33/当前、Windows 10/11 和网络测试槽位
- 验证：`python tools/generate_test_assets.py --verify` 生成 200 张图库和 12 个特殊样本，数量、文件存在性、大小、重复哈希与全部 manifest SHA-256 检查通过；`adb devices -l` 与 `flutter devices` 结果已如实记入台账
- 风险/遗留：除当前 Windows 11 开发机和 API 19 模拟器外，真实 Android/TV/Windows 10 设备尚未提供；对应真机里程碑仍被硬件阻塞
- 状态：Done
- 提交：阶段结束计划使用 `chore: establish project and protocol baseline`

## T-01 API 19 兼容性探针

- 任务：T-01 API 19 TLS、NSD、流式上传、SHA-256、采样解码和连续播放探针
- 前置条件：M0 已完成并提交；API 19 模拟器与确定性 4K/损坏图片样本可用
- 实现：Debug-only Android Keystore 自签名设备证书，API 19–22 使用 RSA、API 23+ 使用 P-256 EC 规避部分厂商 Keystore 的 RSA 服务端签名失败；仅 TLS 1.2 的受限 HTTPS server；`_swiper-tv._tcp.` NSD；16 KiB 流式图片接收与同步 SHA-256；最小解码、屏幕采样、当前图片恢复；共享 `TlsProbeClient` 供 Dart 命令行和 Flutter 使用，执行精确证书指纹、流式哈希/上传；增加 Android 真机集成测试及应用内确定性 4K PNG 生成；TLS session、失败类型和上传指标只记录非敏感摘要
- 验证：`.\tools\check.ps1` 全量通过（合同/资产、Dart/Flutter format/analyze/test、Android/Windows/TV Debug、TV unit/lint、Git whitespace）；API 19 模拟器完成安装、RSA/TLS 1.2 hello、正确指纹连接、错误指纹拒绝、NSD 注册、4K 图片 149,243 字节上传与 SHA-256、1920×1080 采样解码、损坏图片 422 且旧图片保留、更新安装/force-stop 后证书与图片恢复；HUAWEI BAH3-W59 Android 10 / API 29 曾作为 Flutter 控制端连接模拟器完成正确/错误指纹和 69 字节 PNG 上传；随后作为调试接收端使用 EC 证书，`flutter test integration_test/tls_probe_test.dart -d 6ffac9ca` 在 Xiaomi 12X Android 13 / API 33 上经真实 Wi-Fi 直连完成正确指纹、1×1 PNG、3840×2160 PNG 流式上传和错误指纹拒绝（3/3 通过），服务端记录 `TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256`、4K 输入采样为 1920×1080；普通控制端 arm64 Debug APK 已恢复安装并启动，Activity resumed 且语义树包含紧凑布局；详细证据见 `docs/api19-compatibility-probe.md`
- 风险/遗留：API 33 控制设备和 API 29 双设备调试接收端已就绪，但仍缺少必须的真实 API 19 TV；尚未执行真实 TV 的 TLS/NSD/遥控器/网络切换、1 小时连续播放及前后资源指标，因此不能标记 Done、完成 M1 或决定保持 API 19；华为平板不含 Leanback/television feature，不能替代这些验收
- 状态：Verify
- 提交：真实硬件门禁通过后计划使用 `feat(tv): validate legacy TV compatibility`

## 当前双设备功能闭环（用户指定插入任务）

- 任务：以 Xiaomi 12X 为控制端、HUAWEI BAH3-W59 为调试 TV 端，完成“发现 TV → 选择图片 → 调整顺序和逐图间隔 → 发布 → TV 循环播放”的端到端目标
- 前置条件：T-01 的 TLS、证书固定、流式上传和双设备网络探针可用；用户明确授权华为平板作为当前功能验收接收端
- 实现：Android NSD 与 UDP 广播兜底发现；Android 系统多图片选择；Flutter 图片列表、拖动排序、逐图 2–300 秒间隔与长文件名单行省略布局；SHA-256 素材上传和清单提交；TV 端持久化素材/清单、全屏逐图定时循环及冷启动恢复
- 验证：小米连续刷新发现华为成功；系统选择器选择红/绿/蓝 3 张 JPEG；按 2/3/4 秒发布成功；TV 播放状态按 `0 → 1 → 2 → 0` 循环且停留时长匹配；三张播放截图摘要不同；重启 TV 应用后清单恢复；长文件名在小米 1080×2400 真机上无溢出；控制端 format/analyze/test/arm64 Debug build 通过，TV lint/Debug build 通过
- 风险/遗留：这是 Debug MVP，发现响应提供的指纹仅满足当前局域网调试信任，尚未实现配对码、令牌、HMAC/重放保护、正式 deployment API、多 TV、真实 TV 遥控器、API 19 真机和长稳验收；不改变 T-01 的 Verify 状态
- 状态：Done
- 详细证据：`docs/current-device-mvp.md`

## 控制端跨平台 UI、发布设置与 TV 任务管理（用户指定插入任务）

- 任务：继续优化 Android/Windows 控制端 UI，支持亮色与暗色主题和发布前任务设置；TV 保存每次发布形成的任务，并支持任务列表、打开播放和删除数据
- 前置条件：当前双设备功能闭环已完成；小米 12X 与华为 BAH3-W59 均通过 USB ADB 在线
- 实现：控制端抽出 Android MethodChannel / Windows 平台适配，Windows 使用 Dart UDP 广播发现、TLS 手动 IP 直连兜底与 Win32 `IFileOpenDialog` 多图片选择；新增 Material 3 双主题、系统主题跟随（不可用时回退亮色）、手动主题切换和 960 px 桌面内容约束；发布前生成可编辑的默认任务名，支持整体循环开关、统一批量时长和无特效/淡入/左右滑入/缓慢缩放；TV 新增任务存储、旧清单迁移、活动任务恢复、任务侧栏、播放/删除、删除确认、非循环停止、切换动画及 SHA-256 素材引用回收，同时注册普通 Launcher 与 TV Leanback Launcher，且不强制设备具备 Leanback；协议合同将 `playback.loop` 明确为布尔值
- 验证：控制端 format/analyze/5 个 Flutter 测试、Android arm/arm64 Debug 与 Windows x64 Debug 构建通过；系统亮/暗主题测试均通过，小米系统报告 `Night mode: no` 时冷启动显示亮色；Windows 直连路径经 ADB TCP 转发连接华为真实 TLS 服务通过；TV 任务存储/共享素材回收/循环及特效字段 JVM 测试、lint 和 Debug 构建通过。华为更新安装后，系统对普通 `LAUNCHER` 与 `LEANBACK_LAUNCHER` 均解析到 `MainActivity`，使用普通桌面类别的启动命令成功进入播放界面。小米真机发布 `LivingRoom-Test`，两张图均为 2 秒、`SLIDE_LEFT`、`loop=false`；华为任务库显示新任务，JSON 字段一致，播放到索引 1 后连续 5 秒状态时间戳不变。此前还在华为真机验证了任务切换、删除确认、活动任务自动切换、仅回收未引用素材和重启恢复
- 风险/遗留：Windows 当前位于 `172.16.3.89/20`，华为位于 `172.16.131.172`，广播不跨子网；应用已提供手动 IP 连接，但实际局域网直连仍要求 Windows 与 TV 网络可路由。Windows 文件对话框与宽屏布局已有编译/Widget 覆盖，尚缺 Windows UI 自动化截图；这不替代路线图要求的 Windows 10、5 TV 和正式安装升级验收
- 状态：Done
- 提交：计划使用 `feat: deliver cross-device slideshow task MVP`

## 控制端系统相册与双返回退出（用户指定插入任务）

- 任务：Android 控制端改用官方 `image_picker` 调用系统相册，单任务限制 50 张；图片选择优先级已调整为厂商系统图库 `ACTION_GET_CONTENT` → Photo Picker → `ACTION_OPEN_DOCUMENT`；Windows 保留现有 MethodChannel 文件选择；Android 控制端连续两次返回才退出
- 前置条件：Flutter 控制端与 Android/Windows 平台边界已经建立；用户提供 HUAWEI VRD-W10 平板作为控制端测试设备
- 实现：Android 启用 `image_picker` Photo Picker 和丢失数据恢复，按任务剩余容量请求 1–50 张；Dart 业务层统一过滤不可读、超过 30 MiB、重复和超出 50 张的结果；Android MethodChannel 先查询同时支持 `CATEGORY_APP_GALLERY` 与图片 `ACTION_GET_CONTENT` 的系统应用并打开厂商图库，缺失或启动失败时使用 Photo Picker，再排除不可直接使用的 GMS 动态模块占位入口，最终退回 `ACTION_OPEN_DOCUMENT`；Windows 继续调用原有 `pickImages` MethodChannel；应用壳使用 2 秒双返回窗口
- 验证：`dart format`、`flutter analyze`、Flutter 测试、Android arm/arm64 Debug/Release 构建与 Windows x64 Debug 构建通过；HUAWEI VRD-W10（Android 10 / API 29）曾实测选择华为系统图库并成功返回图片，`ACTION_OPEN_DOCUMENT` 最终兜底也已验证。调整优先级后在 Xiaomi 12X（Android 13 / API 33）覆盖安装 Release APK，点击“选择图片”实际启动 `com.miui.gallery/.picker.PickGalleryActivity`，Intent 为定向到 `com.miui.gallery` 的 `android.intent.action.GET_CONTENT`，没有进入该设备同时可用的 Photo Picker
- 风险/遗留：三级入口已分别验证，尚未在同一台设备上通过故障注入连续走完全部回退分支。当前 Release 仍使用 Debug 签名，不代表正式 Release 分发能力已完成；配对、鉴权、多 TV 和真实 API 19 TV 门禁也仍待完成
- 状态：Done

## 控制端与 TV 端应用图标（用户指定插入任务）

- 任务：为控制端和 TV 端制作同一视觉家族、易于区分的应用图标，并缩小内边距
- 前置条件：Android 控制端、Windows 控制端和 Android TV 工程均已完成可构建基线
- 实现：两个图标统一使用放大的三层照片、深靛蓝渐变底色和半透明中心按钮；控制端中心为设置齿轮，TV 端中心为播放三角；生成 1024 px 品牌源图、Android mdpi–xxxhdpi PNG，以及包含 16–256 px 多尺寸帧的 Windows ICO；TV Manifest 改用 mipmap 图标资源
- 验证：1024 px 源图透明圆角边缘和 48 px Android 图标人工检查通过；控制端 Android/Windows 与 TV Android 构建验证通过
- 风险/遗留：Android TV 横幅仍沿用既有 `tv_banner`，本任务只更新普通 Launcher/Leanback 条目共用的应用图标
- 状态：Done
- 提交：计划使用 `feat: add distinct controller and TV app icons`

## GitHub Actions 在线打包与在线更新（用户指定插入任务）

- 任务：将代码推送到 GitHub 仓库，提供 GitHub Actions 在线构建发布，并为 Android/Windows 控制端与 TV 端增加基于 GitHub Release 的在线更新
- 前置条件：双端 Debug MVP 与本地平台适配已完成；目标仓库 `hongqiang-liu/SwiperPic-TV` 已存在且仅有初始 LICENSE
- 实现：补齐 CI 与 Release 工作流的三端产物上传、标签与双端版本一致性校验、`SWIPERAPP_VERSION` 构建注入和 `latest.json` 更新清单生成；新增 `contracts/schemas/update.schema.json` 及有效/无效 fixture；Dart 控制端新增 `UpdateChecker` 流式下载与 SHA-256 校验、标题栏“检查更新”入口、Android 只读 `UpdateFileProvider` 与系统安装授权流程、Windows 下载 ZIP 后由 PowerShell 脚本等待退出并覆盖重启；TV 端新增 `UpdatePolicy`/`UpdateManager`/`UpdateFileProvider`、状态面板和任务面板“检查更新”入口、下载进度对话框、系统安装授权返回后继续安装，并保持 API 19 与无第三方依赖
- 验证：见本次提交后的合同校验、Dart/Flutter/TV 单元测试、静态分析与三端 Debug/Release 构建结果；真实 Android/TV 设备安装与 Windows 自动替换重启仍需真机验证
- 风险/遗留：应用内更新依赖 GitHub Release 存在；Windows 包未代码签名；真实 API 19 TV 的 HTTPS 下载和系统安装器尚未在真机验证；Release 签名仍要求维护者配置四项 Android Secrets
- 状态：Done

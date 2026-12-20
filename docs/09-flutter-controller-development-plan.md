# Flutter 控制端开发计划

## 1. 目标与边界

Flutter 控制端首发 Android API 24+，随后支持 Windows 10/11 x64。Android 和 Windows 共享领域模型、协议客户端、清单编排、多 TV 发布状态机和大部分 UI；图片选择、设备发现、安全凭据和生命周期通过平台接口实现。

当前不实现 macOS、Web、iOS、背景音乐或云端控制。

## 2. 代码结构建议

```text
apps/controller/lib/
├─ app/                     # 启动、导航、主题、依赖组装、宽窄屏布局
├─ domain/
│  ├─ devices/             # TV、Endpoint、Capability、CredentialRef
│  ├─ playlist/            # Playlist、Item、Transition、验证规则
│  └─ deployment/          # Batch、DeviceDeployment、进度与状态机
├─ data/
│  ├─ protocol/            # HTTPS、证书固定、HMAC、DTO 映射
│  ├─ repositories/        # 设备、清单、任务、缓存仓储
│  └─ persistence/         # 本地数据库/偏好设置
├─ features/
│  ├─ devices/
│  ├─ pairing/
│  ├─ composer/
│  ├─ publish/
│  └─ playback/
└─ platform/
   ├─ file_source.dart
   ├─ tv_discovery.dart
   ├─ credential_vault.dart
   └─ publish_execution.dart
```

`packages/swiper_protocol` 保存可复用 Dart DTO、签名和错误码；`packages/swiper_discovery` 暴露统一发现接口。具体状态管理、路由、数据库和 plugin 在 C-00 技术验证后锁定，不让框架类型进入 domain。

## 3. 任务分解

### C-00：Flutter 工程与开发基线（1–2 人日）

工作内容：

- 创建 Android、Windows runner 和基础 package 结构。
- 锁定 Flutter/Dart 版本、Android minSdk 24 和 Windows x64 目标。
- 配置 lint、format、analyze、test、Debug/Release flavor 和日志级别。
- 建立窄屏/宽屏应用壳、依赖注入入口和错误边界。
- 验证 Android APK 与 Windows Debug 构建。

产出：可运行的 Android/Windows 空壳、开发命令和版本基线。

验收：`flutter analyze`、`flutter test`、Android Debug 和 Windows Debug 构建通过。

### C-01：Dart 协议包与合同测试（2–4 人日）

工作内容：

- 实现 hello、device、pair、playlist、asset、deployment、playback 和 error DTO。
- 忽略未知 JSON 字段，严格校验必填字段和协议范围。
- 实现 canonical string、SHA-256、HMAC 和固定测试向量。
- 建立 `TvApiClient` 接口、超时、错误映射和 requestId 记录。
- 读取与 Kotlin 相同的 JSON fixture 进行合同测试。

产出：`packages/swiper_protocol`、Dart 合同测试。

验收：全部 fixture 和签名向量与 TV 一致；未知字段、未知枚举和错误正文有确定行为。

### C-02：HTTPS 与证书固定（2–3 人日）

工作内容：

- 建立按 deviceId 保存证书 SHA-256 指纹的连接层。
- 首次连接只接受二维码/手工核对得到的精确指纹。
- 已配对请求加入 keyId、counter、nonce、正文哈希与 HMAC。
- 实现连接、读取、上传进度和无进展超时。
- 确保日志与异常不输出密钥、签名或原始图片。

产出：安全 HTTPS 客户端、证书不匹配 UI 状态。

验收：正确证书可连接；证书替换立即失败；不存在通用信任所有证书回调；大文件上传不进入完整内存缓冲。

### C-03：本地数据与平台接口（2–4 人日）

工作内容：

- 持久化设备、端点、备注、清单草稿、PublishBatch 和 DeviceDeployment。
- 定义 `LocalFileSource`、`TvDiscovery`、`CredentialVault`、`PublishExecution`。
- Android 凭据写入 Keystore 支持的安全存储。
- 建立图片缓存目录、内容哈希键和 LRU 清理。
- 实现数据库迁移和崩溃后的未完成任务恢复入口。

产出：仓储接口与 Android 平台实现。

验收：应用重启后设备和未完成任务仍存在；访问密钥不在普通数据库/偏好/日志中；缓存可安全清理。

### C-04：设备发现与设备列表（2–4 人日）

工作内容：

- Android 实现 `_swiper-tv._tcp.` 发现，处理 MulticastLock 和生命周期。
- 支持手工 `IP:端口` 探测和最近端点更新。
- 以 deviceId 合并重复/改 IP 的设备。
- 显示名称、IP、在线、配对、版本、存储和当前清单摘要。
- 实现刷新、备注、忘记设备和发现失败指引。

产出：DeviceRegistry、AndroidDiscovery、设备列表页面。

验收：5 台 TV 能在目标时间内出现；同名和 IP 变化不会产生错误身份；mDNS 失败可通过 IP 连接。

### C-05：配对流程（2–3 人日）

工作内容：

- Android 扫描 TV 二维码，解析地址、deviceId 与完整证书指纹。
- 提供手工地址、短指纹核对和配对码输入兜底。
- 调用 `/pair`，将返回密钥写入 CredentialVault。
- 映射验证码错误、过期、锁定、证书不匹配和网络错误。
- 支持忘记设备和凭据删除。

产出：配对页面、PairDevice 用例。

验收：完整配对闭环通过；二维码不含长期密钥；失败原因准确；忘记设备后不能继续鉴权。

### C-06：图片选择与清单编排（4–6 人日）

工作内容：

- Android Photo Picker/SAF 多选，通过流读取 URI。
- 生成缩略图、读取尺寸/EXIF、计算哈希并检查格式和大小。
- 支持拖动排序、删除、清空和 1–50 张限制。
- 编辑时长、fit mode、效果、动画时长和背景色。
- 验证动画时长小于单图时长，显示能力不匹配。
- 构建近似 TV 的预览和草稿保存。

产出：Composer 页面、PreparedAsset 管线、PlaylistValidator。

验收：横竖图、透明 PNG、重复图、4K 图和损坏图处理明确；50 张编辑不出现明显卡顿或一次性内存峰值。

### C-07：单 TV 发布引擎（4–6 人日）

工作内容：

- 创建 deployment，读取 missingAssets。
- 素材流式上传、逐文件进度、超时、可重试错误和取消。
- 查询状态并 commit，处理响应丢失后的幂等查询。
- 将任务状态和 deploymentId 持久化。
- 恢复时先查询 TV，不盲目重新创建或上传。

产出：PublishService、DeviceDeployment 状态机、单 TV 进度页面。

验收：100 张发布成功；中途断网/杀进程后只补缺失素材；取消未提交任务有效；提交成功但响应丢失不会重复生成清单。

### C-08：多 TV 发布协调器（3–5 人日）

工作内容：

- 建立 PublishBatch 与每台 TV 独立 DeviceDeployment。
- 复用同一 PreparedAsset 和哈希结果。
- 设备并发默认 2，单设备素材默认串行。
- 展示逐台等待、协商、上传、校验、应用、成功、失败和取消。
- 支持仅重试失败设备；单台失败不取消其他设备。
- 聚合总字节进度和最终部分成功结果。

产出：BatchPublisher、多 TV 发布页面。

验收：5 台 TV 发布中一台离线、一台空间不足时，其余完成；结果逐台准确；失败重试不重新处理成功设备。

### C-09：播放状态与远程控制（2–3 人日）

工作内容：

- 轮询所选 TV 播放状态，页面隐藏时停止高频轮询。
- 实现 PLAY、PAUSE、NEXT、PREVIOUS、RESTART fan-out。
- 带 `expectedPlaylistId`，显示逐台命令结果。
- 显示当前 item、暂停状态、最近错误和离线状态。

产出：Playback 页面、命令协调器。

验收：单 TV 目标 1 秒内反馈；多 TV 部分失败不显示整体成功；清单已更换时不误控制。

### C-10：Android 生命周期与发布完善（3–5 人日）

工作内容：

- 发布期间启动前台服务/通知，提供进度和取消入口。
- 验证 Flutter engine/isolate 与平台 Service 的生命周期。
- 处理权限拒绝、Activity 重建、系统回收、网络切换和 URI 授权失效。
- 完善空状态、错误页、诊断导出和无障碍语义。
- 完成 Android Release 签名、混淆、升级和安装测试。

产出：Android 发布候选 APK、生命周期测试记录。

验收：前后台切换和锁屏不破坏发布；系统终止后能恢复；无 P0/P1 缺陷；产品首版验收通过。

### C-11：Windows 平台适配（5–8 人日，M4 后开始）

工作内容：

- 实现 Windows 文件选择与可选拖放，复用 PreparedAsset 管线。
- 实现 Windows mDNS 与手工 IP，验证 Defender Firewall 提示。
- 使用 Credential Manager 或 DPAPI 保护访问密钥。
- 适配宽屏主从布局、窗口缩放、鼠标、键盘、多选和拖放反馈。
- 有活动任务时处理窗口关闭；下次启动恢复任务。
- 生成 Windows 安装包并验证升级/卸载。

产出：Windows 平台实现、安装包、平台测试记录。

验收：Windows 10/11 x64 完成与 Android 等价的 5 台 TV 发布和控制；凭据、文件、网络及防火墙行为符合文档。

### C-12：性能与发布加固（3–5 人日）

工作内容：

- 测量 10/25/50 张图片哈希、缩略图、转码的时间、内存和缓存。
- 限制图片处理 isolate、上传连接和内存队列。
- 覆盖异常图片、弱网、IP 变化、TV 重启和大文件无进展超时。
- 检查日志、崩溃信息和诊断导出脱敏。
- 固化 Android/Windows 构建和版本升级流程。

产出：性能基线、发布检查表、已知问题清单。

验收：50 张编排和 5 TV 发布满足需求；Android/Windows 无阻塞缺陷；缓存和数据库无无限增长。

## 4. 推荐实现顺序

Android 首版：

```text
C-00 → C-01 → C-02 → C-03 → C-04 → C-05 → C-06 → C-07 → C-08 → C-09 → C-10 → C-12
```

Windows 阶段：

```text
Android M4 通过 → C-11 → Windows 回归部分 C-12
```

图片编排 UI 可以与 TV 部署实现并行，但发布状态机必须以真实 TV 返回的状态和共享合同为准，不能先假设接口行为。

## 5. Flutter 自动化测试重点

- 协议 fixture、未知字段、签名向量和错误映射。
- PlaylistValidator 的数量、时长、效果、能力和格式边界。
- DeviceDeployment 的重试、取消、恢复和幂等状态转换。
- BatchPublisher 的并发上限、部分失败、聚合进度和仅重试失败设备。
- 设备按 deviceId 合并与 IP 变化。
- 缓存引用和 LRU 清理。
- Android/Windows 平台接口的 contract test，保证平台替身行为一致。

Widget 测试集中覆盖关键状态：空设备、配对错误、图片超限、逐台发布进度、部分成功和不可恢复错误。无需为纯视觉常量编写低价值测试。

## 6. Flutter 每日冒烟检查

1. Android Debug 和 Windows Debug 至少各构建一次。
2. 设备发现或手工 IP 能连接测试 TV。
3. 已配对设备状态可查询，证书错误能阻止连接。
4. 选择 10 张图片并完成一次单 TV 发布。
5. 发布期间切后台/断网后状态可恢复。
6. 日志中没有访问密钥、完整签名或用户图片内容。

Windows 阶段开始前，日常只要求 Windows 构建不被共享代码破坏；M4 后才要求完整 Windows 功能冒烟。

## 7. Flutter 合并门禁

- `dart format`、`flutter analyze` 和相关测试通过。
- Android Debug 始终可构建；Windows runner 建立后 Windows Debug 也必须可构建。
- 协议修改已同步合同和 Kotlin/Dart fixture。
- plugin 新增前确认 Android 和计划中的 Windows 支持情况；缺失平台实现时必须由适配层隔离。
- 图片和网络代码使用流式 I/O，评审时检查是否存在无界并发或整文件内存复制。
- 平台密钥存储和证书校验变更需要安全用例验证。

## 8. Flutter 控制端完成标准

Android 首版完成时：

- 自动发现、手工 IP、证书固定和配对可用。
- 可编排 50 张图片并发布到 5 台 TV。
- 每台 TV 独立显示进度、错误和重试。
- 断网、进程终止和控制端重启后任务可恢复。
- 播放控制、诊断和 Android 前台任务符合需求。

Windows 阶段完成时：

- 相同领域与发布引擎直接复用，没有 Windows 业务逻辑副本。
- 文件选择、发现、凭据、防火墙和窗口生命周期完成平台适配。
- Windows 10/11 x64 的功能与失败行为通过验收。
- 安装、升级和卸载流程可重复执行。

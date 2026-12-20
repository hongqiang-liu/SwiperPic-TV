# 技术方案

## 1. 设计原则

- **本地自治**：TV 拥有播放所需的完整素材和配置，不依赖控制端保持在线。
- **先传后切**：新版本在临时区接收并校验，完成后一次提交，任何失败都不破坏旧版本。
- **内容寻址**：以 SHA-256 标识素材，天然去重并支持安全重试。
- **协议优先**：Flutter 控制端和 Android TV 可以独立升级，通过协议版本和能力字段协商功能。
- **旧 TV 优先**：TV 避免重型 UI 和高最低版本依赖；所有图片按显示尺寸采样。
- **逐台隔离失败**：多 TV 发布时每台设备都有独立状态机、超时、重试和结果。

## 2. 总体架构

```mermaid
flowchart LR
    Gallery[Android 相册 / Windows 文件选择器] --> Composer[Flutter 清单编辑器]
    Composer --> Deploy[发布协调器]
    Discovery[NSD/mDNS 发现\n手工 IP 兜底] --> Registry[已配对设备库]
    Registry --> Deploy
    Deploy -->|HTTPS 控制与素材上传| TV1[TV A 接收服务]
    Deploy -->|并行，限制并发| TV2[TV B 接收服务]
    TV1 --> Store1[素材库 + 清单库]
    TV2 --> Store2[素材库 + 清单库]
    Store1 --> Player1[TV A 播放器]
    Store2 --> Player2[TV B 播放器]
```

TV 端监听随机或配置端口，并用 `_swiper-tv._tcp.local.` 广播服务。Flutter 控制端通过平台发现适配器获取地址和基础能力，再通过共享的 Dart HTTPS 客户端完成配对、查询、上传、提交和控制。若局域网屏蔽组播，用户输入 TV 屏幕展示的 IP 和端口直接连接。

## 3. 工程结构建议

建议使用一个仓库管理 Flutter 控制端、原生 TV 工程和语言无关协议合同：

```text
SwiperApp/
├─ apps/
│  ├─ controller/           # Flutter Android/Windows 控制端
│  └─ tv-android/           # 原生 Android TV，minSdk 19
├─ packages/
│  ├─ swiper_protocol/      # Dart DTO、签名、错误码与兼容逻辑
│  └─ swiper_discovery/     # Dart 发现接口和 Android/Windows 实现
├─ contracts/
│  ├─ openapi.yaml          # HTTPS 接口合同
│  └─ schemas/              # 清单、能力与错误 JSON Schema
├─ tools/                   # Dart/Kotlin 合同生成或 fixture 校验
└─ docs/
```

Flutter 与 TV 不直接共享语言运行库。`contracts` 是 Dart 与 Kotlin 的共同事实来源，两端通过代码生成或同一组 JSON fixture 保证兼容。平台文件选择、发现、凭据和后台能力位于 Flutter 适配层，不能泄漏进领域模型。更详细的边界见 [Flutter 跨平台控制端决策](./06-flutter-controller-strategy.md)。

## 4. 控制端与 TV 技术选型

### 4.1 版本策略

| 模块 | 系统基线 | UI | 说明 |
| --- | ---: | --- | --- |
| TV | 19 | XML + View / Fragment | 覆盖 Android 4.4；避免依赖仅支持新系统的 UI 组件 |
| Android 控制端 | API 24 | Flutter | 首发平台，共享 Dart 领域、协议、发布和页面逻辑 |
| Windows 控制端 | Windows 10/11 x64 | Flutter Desktop | 第二阶段；文件、mDNS、防火墙与凭据使用 Windows 适配器 |
| macOS | 当前不支持 | — | 不纳入当前依赖兼容、构建和测试范围 |
| targetSdk / compileSdk | 发布时最新稳定版 | — | 满足应用商店与系统安全要求，通过兼容分支处理旧系统 |

API 19 是目标而不是未经验证的承诺。建立第一个可安装原型时就要在实际 TV 芯片、系统 WebView/SSL 环境和遥控器上验证。若所选依赖已提高最低版本，可为 TV 固定经过安全审查的旧版本，或用小型自有实现替代；依赖版本必须锁定并记录。

### 4.2 TV UI 与图片播放

- TV 使用单 Activity 和少量 Fragment/View，播放页尽量只包含两个交替显示的 `ImageView`。
- 当前图与下一图双缓冲：后台线程采样解码下一张，主线程只执行视图切换动画。
- 根据屏幕像素和 `FIT_CENTER`/`CENTER_CROP` 计算采样尺寸，避免解码超大 Bitmap。
- 透明 PNG 使用配置背景色；读取 EXIF 方向后再显示。
- 对超低内存设备禁用复杂缩放动画或下一张预加载，能力通过 `capabilities` 返回控制端。
- 图片加载库只有在确认其所用版本支持 API 19 后采用；播放器核心不依赖库特有的数据模型，方便替换。

### 4.3 Flutter 控制端与图片选择

- Flutter 页面、领域模型、HTTPS 客户端、清单编辑和多 TV 发布逻辑在 Android/Windows 间共享。
- Android 优先使用厂商系统图库的 `ACTION_GET_CONTENT`，不可用时依次使用 Photo Picker 和 Storage Access Framework；平台实现把 `content://` URI 复制到应用私有暂存目录供 Dart 层读取，Dart 业务层不能推导原始真实路径。
- Windows 使用系统文件选择器，后续可增加拖放；即使取得文件路径也要通过统一 `LocalFileSource` 读取，以处理文件移动、权限变化和测试替身。
- 控制端在本地缓存区生成兼容展示版本和缩略图；缓存按内容哈希、转换参数和 LRU 策略清理。
- 图片处理不能一次把全部原图载入 Dart heap；哈希、转码和上传使用流式 I/O 或受控 isolate。

Android 官方说明 Photo Picker 可在部分 Android 4.4–10 设备通过 Google Play 服务回移，但不能假设所有设备都有 Play 服务，因此 SAF 仍是必要兜底方案。

控制端先查询同时注册 `CATEGORY_APP_GALLERY` 和图片 `ACTION_GET_CONTENT` 的系统应用，并将请求定向到该厂商系统图库；没有合格图库或启动失败时再检查 Photo Picker。控制端只把系统框架或可直接处理选择请求的厂商系统应用视为可用 Photo Picker。部分旧设备会暴露尚未下载完成的 Google Play 动态模块入口；为避免进入模块下载错误页，这类入口不参与可用性判断。Photo Picker 不可用或启动失败时发起 `ACTION_OPEN_DOCUMENT`。厂商图库和系统文档选择器的界面可选数量由对应系统应用决定，原生返回处理和 Dart 业务层均把本次剩余容量限制在最多 50 张。

### 4.4 发布任务与应用生命周期

- 图片预处理和发布状态持久化。Android 通过 Flutter plugin/平台通道接入前台服务与持续通知；Windows 首版在进程内执行，关闭活动任务时提示用户，并在下次启动后查询 TV 状态恢复。
- 每台 TV 是一个子任务，发布协调器限制并发数并聚合结果。
- TV 接收服务随前台 Activity 启动；若要求退出设置页后持续可发现与接收，应使用带常驻通知的前台服务。对专用 TV 设备可通过产品部署策略允许常驻。
- 播放状态、当前清单和发布任务持久化，不以进程内单例作为唯一状态源。

## 5. 设备发现与地址变化

### 5.1 自动发现

采用 Android `NsdManager`，服务类型为 `_swiper-tv._tcp.`。该 API 自 API 16 可用，底层是 DNS-SD/mDNS，覆盖 TV 的 API 19 基线。

TV 的 TXT 记录只放非敏感且尺寸小的信息：

```text
id=<deviceId 的短哈希>
pv=1
name=Living Room
pairing=1
port=39821
```

详细能力通过鉴权后的 `/v1/device` 获取，避免 TXT 记录膨胀或泄露信息。

TV 端使用 Android `NsdManager` 注册服务。Android 控制端可通过平台 NSD 或经验证的 Dart mDNS 实现发现，发现期间按需持有 `WifiManager.MulticastLock`；Windows 使用同一 `TvDiscovery` 接口的 DNS-SD/mDNS 实现，并处理 Windows 防火墙提示。API 19 TV 上每次发现/注册使用新的监听器实例，规避旧 NSD 实现的监听器复用问题。

### 5.2 兜底方案

自动发现可能因 AP 隔离、VLAN、访客网络或路由器禁用组播失败，因此提供：

1. TV 屏幕展示 IPv4 地址和端口。
2. 控制端输入 `192.168.x.x:39821` 后调用公开的 `/v1/hello`。
3. 连接成功后以 `deviceId` 合并已有设备，IP 仅更新为最近可达地址。

不建议把 UDP 广播作为唯一发现方式。它同样会被网络设备过滤，并需要自行处理多网卡、广播地址和协议冲突。可在验证大量目标路由器后，把 UDP 探测作为 NSD 之外的第二自动兜底。

## 6. 配对、鉴权与局域网安全

### 6.1 威胁模型

首版主要防范同一 Wi-Fi 中的陌生设备误控、命令篡改和请求重放。局域网并不天然可信；图片本身也可能包含隐私内容。

### 6.2 配对流程

1. TV 首次启动生成设备证书和私钥，并长期保存；证书更新后所有控制端必须重新确认指纹。
2. TV 显示包含连接地址、`deviceId` 和完整 SHA-256 证书指纹的二维码，同时显示便于手工核对的短指纹。
3. Android 控制端可扫描二维码；Windows 默认手工输入连接信息并核对短指纹。两者都只能信任此次指定的证书指纹，不能静默接受任意自签名证书。
4. TV 生成六位一次性验证码，默认 5 分钟有效，最多连续尝试 5 次。控制端通过已固定证书的连接请求 `/v1/pair`，提交验证码、随机 `controllerId`、显示名和客户端随机数。
5. TV 校验后生成 256 位随机访问密钥，只返回一次，并记录控制器。
6. Android 把访问密钥存入 Keystore，Windows 存入 Credential Manager 或 DPAPI 保护的本地存储；TV 必须保存可用于验签的密钥，因此应使用 Keystore 或设备密钥加密后落盘，不能只存不可逆哈希。
7. 后续请求使用 `Authorization: Swiper <controllerId>:<signature>`。签名覆盖方法、路径、正文哈希、单调递增计数器和随机数。
8. TV 为每个控制器保存最近计数器/随机数窗口，拒绝重放。

首版即使用 TLS 保护配对密钥和图片内容，并用证书指纹固定防止接受局域网中的冒充设备。API 19 的 TLS 1.2、证书生成、可用密码套件和嵌入式 HTTPS 服务必须在阶段 0 的目标硬件验证；Dart HTTPS 层需要基于设备记录实现精确指纹校验，不能使用通用“信任所有证书”的回调。若个别旧硬件无法提供可接受的 TLS 实现，应把它列为不支持设备，而不是静默降级为明文传图。

Android 9 起以较新 target SDK 构建的应用默认禁用明文 HTTP。正式接口全部使用 HTTPS，因此无需全局放开明文；NSD 广播本身不包含隐私数据。网络服务还应校验目标地址属于当前活动局域网，避免令牌被用于意外的公网地址。

## 7. 发布数据流

### 7.1 流程

```mermaid
sequenceDiagram
    participant M as Flutter 控制端
    participant T as TV 接收服务
    participant S as TV 存储
    participant P as TV 播放器

    M->>T: POST /deployments（清单、素材哈希、配置）
    T-->>M: deploymentId + missingAssets
    loop 每个缺失素材，可重试
        M->>T: PUT /deployments/{id}/assets/{hash}
        T->>S: 流式写 .part 并计算 SHA-256
        S-->>T: 校验并移动到内容库
        T-->>M: 素材成功 / 错误
    end
    M->>T: POST /deployments/{id}/commit
    T->>S: 事务写清单并切换 current 指针
    T-->>M: committed + playlistVersion
    T->>P: 在安全切换点加载新清单
    M->>T: GET /deployments/{id}
    T-->>M: 当前状态与错误
```

### 7.2 原子提交

TV 存储分为 `staging`、`assets`、`playlists` 三部分：

- 上传先进入 `staging/<deploymentId>/<hash>.part`。
- 哈希与 MIME/解码探测成功后，原子重命名至 `assets/<prefix>/<hash>`。
- `commit` 校验清单引用的每个素材都存在，并把清单写为临时文件后原子重命名。
- 数据库事务更新清单记录与 `currentPlaylistId`。
- 若文件系统和数据库之间发生崩溃，启动时运行恢复器：清理 `.part`、补扫内容寻址文件、选择最后一个完整提交版本。

不要在上传单张图片后立即修改当前清单。这样发布 100 张图片时即使第 99 张失败，TV 仍完整播放旧内容。

### 7.3 上传与重试

- HTTP 请求正文使用流式 `application/octet-stream`，附带 `Content-Length`、`X-Asset-SHA256` 和原始 MIME。
- 默认单文件整体重试足以覆盖首版常见图片。若实际存在超大素材或弱网需求，再增加基于偏移量的分块上传。
- 网络错误、超时和 5xx 可指数退避重试；鉴权错误、空间不足、哈希不匹配和不支持格式需先处理原因。
- 同一 `deploymentId + assetId` 的重复上传返回已有结果，保持幂等。
- 控制端先对所有选定图片计算哈希，再为每台 TV 请求缺失清单；同一图片的预处理结果只生成一次。

## 8. 数据模型

### 8.1 播放清单

```json
{
  "schemaVersion": 1,
  "playlistId": "01J...",
  "revision": 3,
  "name": "门店秋季活动",
  "items": [
    {
      "itemId": "01J...",
      "assetId": "sha256-...",
      "durationMs": 10000,
      "fitMode": "FIT",
      "transition": {
        "type": "FADE",
        "durationMs": 600
      }
    }
  ],
  "playback": {
    "loop": true,
    "order": "SEQUENTIAL",
    "backgroundColor": "#000000"
  },
  "audio": null
}
```

时长放在每个 item 上，即使控制端首版只提供统一设置，也能自然扩展为单图独立时长。`audio` 预留为可空对象，未来可包含音频素材 ID、音量、循环方式、淡入淡出和与图片清单的关系。

### 8.2 TV 本地表

| 表 | 关键字段 | 用途 |
| --- | --- | --- |
| `device_config` | deviceId、name、currentPlaylistId、settings | 设备和当前状态 |
| `controllers` | controllerId、name、secretRecord、lastCounter、revokedAt | 配对与防重放 |
| `assets` | assetId、mime、size、width、height、path、verifiedAt | 内容寻址素材库 |
| `playlists` | playlistId、revision、jsonPath、status、createdAt | 已提交清单 |
| `playlist_assets` | playlistId、assetId | 引用关系和垃圾回收 |
| `deployments` | deploymentId、state、errorCode、updatedAt | 上传任务状态与恢复 |

API 19 可使用 SQLiteOpenHelper 保持依赖最小；若所选 Room 版本仍满足 TV 的 minSdk 和构建约束，也可使用 Room。无论实现方式，仓储接口与数据库框架隔离。

## 9. 播放状态机

```mermaid
stateDiagram-v2
    [*] --> Empty: 没有完整清单
    Empty --> Loading: 首次清单提交
    Loading --> Playing: 首图解码成功
    Loading --> Error: 无可播放图片
    Playing --> Paused: 暂停
    Paused --> Playing: 继续
    Playing --> Switching: 到时或下一张
    Switching --> Playing: 下一图显示
    Switching --> Playing: 图片失败，跳过
    Playing --> Loading: 新清单生效
    Error --> Loading: 新清单或重试
```

播放器读取不可变的已提交清单快照。接收服务只更新“当前清单指针”，播放器在安全点交换快照，避免上传线程直接修改正在迭代的列表。

## 10. 多 TV 调度

Flutter 发布协调器采用如下模型：

- 一个用户发布动作对应 `PublishBatch`。
- 每个 TV 对应独立 `DeviceDeployment`，拥有自己的 `deploymentId`、进度、重试和错误。
- 共享 `PreparedAsset` 缓存，避免给每台 TV 重复转码和计算哈希。
- 设备级并发默认 2；单设备内部素材默认串行上传，验证路由器和 TV I/O 后再提高。
- 总进度按“各 TV 待传字节 + 提交步骤”聚合，同时始终显示单台明细。
- 控制命令使用并行 fan-out 并收集单台响应，不把部分成功显示为整体成功。

首版不做严格同步播放。如以后需要近似同时开始，可先查询 TV 单调时钟差值，再下发带未来执行时间的命令；真正帧同步需要时钟同步、播放器调度和网络抖动控制，应作为独立功能设计。

## 11. 存储与清理

- 默认放在 TV 应用内部存储；若图片量大且设备有可靠外部存储，可在设置中迁移到 app-specific 外部目录。
- 接收任务开始前计算空间预算：缺失素材总大小 + 临时开销 + 安全余量。默认安全余量取 100 MB 或总容量的 5%，以较大者为准。
- 清理顺序：过期 `.part` → 未引用素材 → 上一清单 → 非当前历史清单。
- 当前清单引用的素材永不被自动清理。
- 写入时处理 `ENOSPC`，不能只依赖事前估算。
- 控制端缓存保留最近任务需要的转码文件；发布完成且无重试需求后按 LRU 清理。

## 12. 监控与日志

- 结构化记录：任务 ID、设备 ID 短值、阶段、耗时、字节数、错误码。
- 不记录访问密钥、配对码、完整请求签名、图片二进制或用户文件路径。
- TV 保留固定大小滚动日志，例如 2 × 1 MB。
- 控制端发布结果可导出为文本，便于线下排查旧设备网络和解码问题。
- 关键指标：发现耗时、配对成功率、去重率、上传吞吐、提交耗时、图片解码失败和播放器跳帧/内存告警。

## 13. 后续背景音乐扩展

当前设计已把素材库和播放清单解耦。增加音乐时：

1. 素材类型扩展为图片与音频，仍使用 SHA-256 去重、上传和校验。
2. 清单的 `audio` 字段引用音频 `assetId`，包含音量、循环、随机、淡入淡出参数。
3. TV 新增独立 AudioEngine；图片切换不重启音频，清单切换时按策略续播或淡出。
4. 能力协商加入 `audioFormats`、`audioEngineVersion`。不支持音乐的旧 TV 返回能力缺失，控制端阻止向其发布带音乐的清单或发布无音乐降级版。
5. 重点处理音频焦点、TV 休眠、HDMI/蓝牙输出变化和不同 Android 版本的编解码差异。

## 14. 官方资料依据

- [Android NsdManager](https://developer.android.com/reference/android/net/nsd/NsdManager)：NSD 基于 DNS-SD/mDNS，API 16 起提供；旧设备的组播锁与回调行为需要兼容处理。
- [Android Photo Picker](https://developer.android.com/training/data-storage/shared/photo-picker)：新系统和部分经 Google Play 服务回移的旧系统可用，其他设备需准备 SAF 方案。
- [Android 应用专属存储](https://developer.android.com/training/data-storage/app-specific)：TV 内容可存入应用专属目录，避免请求共享存储权限。
- [Android Network Security Configuration](https://developer.android.com/privacy-and-security/security-config)：较新 target SDK 默认限制明文流量，需要显式且受控地配置局域网通信。
- [Flutter 桌面支持](https://docs.flutter.dev/platform-integration/desktop)：控制端可以从同一 Flutter 工程构建 Android 与 Windows 原生应用。
- [Flutter package 与 plugin 开发](https://docs.flutter.dev/packages-and-plugins/developing-packages)：文件、发现和安全存储等平台差异通过 plugin 与平台接口隔离。

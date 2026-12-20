# Flutter 跨平台控制端决策

## 1. 决策

SwiperApp 控制端采用 Flutter，首发 Android，随后增加 Windows。Android TV 播放端继续使用原生 Kotlin/Java 与 XML/View，不迁移到 Flutter。macOS 当前不纳入兼容、构建、测试或交付范围。

这个边界让设备发现、配对、图片编排、多 TV 发布、任务恢复和状态管理在 Dart 中复用，同时把 Android 与 Windows 的文件选择、安全凭据、局域网权限和桌面生命周期差异收口在平台适配层。TV 端仍可针对 API 19、遥控器、低内存图片解码、前台服务和开机恢复做最小化实现。

## 2. 平台范围

| 阶段 | 控制端平台 | 支持定位 |
| --- | --- | --- |
| 首版 | Android API 24+ | 完整功能，作为产品与协议基线 |
| 第二阶段 | Windows 10/11 x64，后续评估 Arm64 | 完整控制与批量图片发布 |
| 未规划 | Web | 浏览器的局域网发现、任意证书固定、文件与后台能力限制较多，不纳入当前承诺 |
| 未规划 | iOS/iPadOS | Flutter 架构保留可能性，但当前需求不包含 |
| 未规划 | macOS | 当前 Windows 开发阶段不做依赖适配和兼容验证 |

具体最低系统版本应跟随项目锁定的 Flutter 稳定版支持矩阵。升级 Flutter 前通过 CI 和真机回归确认 Android 与 Windows，再统一更新。

## 3. 为什么 TV 端保留原生 Android

- TV 需要兼容 Android 4.4 / API 19，而当前 Flutter 稳定版已不把 API 23 及以下列为受支持部署平台。
- 原生 View 更容易控制低内存设备的 Bitmap 采样、双缓冲和动画降级。
- TV 需要处理遥控器焦点、沉浸模式、屏幕常亮、前台服务、开机恢复、NSD 注册和嵌入式 HTTPS 服务，这些都与 Android 平台紧密相关。
- 播放端 UI 很少，跨平台收益有限；引入 Flutter Engine 会增加包体、内存和兼容验证范围。

因此 Flutter 只承担控制端。Flutter 与 TV 不共享可执行代码，通过版本化局域网协议协作。

## 4. 仓库结构

```text
SwiperApp/
├─ apps/
│  ├─ controller/                  # Flutter 控制端
│  │  ├─ lib/
│  │  │  ├─ app/                   # 路由、主题、依赖组装
│  │  │  ├─ features/              # devices、pairing、composer、publish、playback
│  │  │  ├─ domain/                # 平台无关实体与用例
│  │  │  ├─ data/                  # HTTPS、DTO、任务与缓存仓储
│  │  │  └─ platform/              # 文件、发现、凭据、后台与系统权限接口
│  │  ├─ android/
│  │  ├─ windows/
│  │  ├─ macos/
│  │  └─ test/
│  └─ tv-android/                  # 原生 Android TV 应用，minSdk 19
├─ packages/
│  ├─ swiper_protocol/             # Dart DTO、签名、错误码与协议兼容
│  └─ swiper_discovery/            # 统一发现接口及各平台实现
├─ contracts/
│  ├─ openapi.yaml                 # HTTPS 接口合同
│  └─ schemas/                     # 清单、能力和错误 JSON Schema
├─ tools/                          # Dart/Kotlin 合同生成或一致性校验
└─ docs/
```

`contracts` 是 Dart 与 Kotlin 的共同事实来源。可以从 OpenAPI/JSON Schema 生成模型，也可以手写两套模型，但必须使用同一组 JSON fixture 做双端合同测试。不要尝试让 TV 直接依赖 Dart package。

## 5. 控制端分层

```mermaid
flowchart TB
    UI[Flutter 页面与桌面自适应布局] --> UseCases[设备 / 配对 / 编排 / 发布用例]
    UseCases --> Repos[仓储接口]
    Repos --> Protocol[Dart HTTPS 协议客户端]
    Repos --> Jobs[发布任务与恢复]
    UseCases --> Ports[平台能力接口]
    Ports --> A[Android 适配]
    Ports --> W[Windows 适配]
    A --> NativeA[Photo Picker / NSD / Keystore / 前台服务]
    W --> NativeW[文件选择 / mDNS / Credential Manager / 防火墙]
```

Flutter UI 和业务用例只依赖抽象接口：

```dart
abstract interface class LocalFileSource {
  Future<List<SelectedAsset>> pickImages();
  Stream<List<int>> openRead(SelectedAsset asset);
}

abstract interface class TvDiscovery {
  Stream<DiscoveredTv> watch();
  Future<DiscoveredTv> probe(HostAndPort address);
}

abstract interface class CredentialVault {
  Future<void> save(DeviceCredential credential);
  Future<DeviceCredential?> read(String deviceId);
  Future<void> delete(String deviceId);
}

abstract interface class PublishExecution {
  Future<void> keepAlive(PublishTask task);
  Future<void> release(String taskId);
}
```

接口返回流或平台无关对象，业务层不能保存 Android `content://` URI 的假定语义，也不能假定 Windows 文件路径永久有效。

## 6. 可共享的 Dart 代码

以下能力在三端共用：

- TV 设备、能力、播放清单、素材和发布任务领域模型。
- HTTPS API、证书指纹校验、HMAC 请求签名、错误码映射和重试策略。
- 图片清单编辑、排序、时长与效果验证。
- SHA-256、素材去重、缺失素材协商和逐 TV 发布状态机。
- 多 TV 并发限制、独立结果聚合、取消和失败重试。
- 本地任务数据库的逻辑模型与迁移策略。
- 响应式页面、桌面宽屏布局和状态管理。

以下能力按平台实现：

| 能力 | Android | Windows |
| --- | --- | --- |
| 图片选择 | Photo Picker / SAF | 系统文件选择器、可选拖放 |
| mDNS | Android NSD 或验证过的 Dart 实现；处理 MulticastLock | DNS-SD/mDNS；处理 Windows 防火墙 |
| 凭据 | Android Keystore | Credential Manager 或 DPAPI |
| 后台发布 | 前台服务，持久通知 | 进程内任务；关闭前提示，重启后恢复 |
| 文件访问 | URI 流，不能依赖路径 | 文件流；处理文件被移动/删除 |
| 二维码 | 相机扫描 + 手工指纹兜底 | 可选摄像头；默认手工输入/指纹核对 |

优先选用明确支持 Android 和 Windows 的 federated plugin。若核心插件只支持部分平台，在 `platform` 层补充自有 plugin 或 Dart FFI 实现，不能让插件 API 泄漏到领域层。

## 7. 图片处理策略

- Android 从系统选择器取得 URI；桌面端从文件选择器取得文件句柄或路径包装对象。
- 所有平台统一通过 `LocalFileSource.openRead()` 流式读取并计算 SHA-256。
- EXIF 方向、缩略图和 TV 兼容格式转换由共享服务编排；底层编解码库必须逐平台验证。
- 不把全部原图同时读入 Dart heap。哈希、转码和上传采用流式或隔离任务，限制并行数。
- 桌面端允许拖放作为增强入口，但拖入文件仍走同一校验和素材准备流程。
- TV 最终只接收协商后支持的 JPEG、PNG 或静态 WebP 展示素材。

## 8. 局域网与安全

- 三个平台使用相同 `_swiper-tv._tcp.local.` 服务类型和手工 `IP:端口` 兜底。
- 设备主键始终是 `deviceId`，IP 变化只更新连接端点。
- TV 的自签名证书指纹通过 TV 屏幕二维码或手工核对建立信任。
- Flutter HTTPS 客户端只对目标设备接受记录中完全匹配的证书指纹；严禁通用“忽略证书错误”。
- 长期访问密钥必须写入各平台安全凭据存储，不进入普通偏好设置、日志或可同步配置。
- Windows 安装程序应配置最小防火墙规则并解释用途；Android 按目标 SDK 处理局域网与组播权限。

## 9. 发布任务与应用生命周期

`PublishBatch` 和每台 TV 的 `DeviceDeployment` 持久化到控制端数据库。素材预处理缓存以 SHA-256 和转换参数为键，供多个 TV 复用。

- Android：发布期间通过平台适配启动前台服务；Flutter isolate/engine 生命周期必须通过原型验证。系统终止后，下次打开应用查询 TV 缺失素材并恢复。
- Windows：首版在应用进程中运行。用户关闭有活动任务的窗口时提示“继续在后台/取消/退出”；是否提供托盘常驻可在桌面阶段决定。
- 任一平台崩溃或断网后，都不能假定上传失败。恢复时先查询 TV 上的 `deploymentId`，只补传缺失素材。

## 10. UI 自适应

- 手机窄屏采用设备列表、清单编辑、发布进度的逐页导航。
- 桌面宽屏采用主从布局：左侧设备与清单，中间图片编排，右侧配置/发布状态。
- 同一 ViewModel/状态模型服务两种布局；不要为桌面复制业务页面。
- 桌面支持鼠标、键盘快捷键、多选、拖放和窗口缩放；Android 保持触控优先。
- TV UI 独立，不与 Flutter 控制端共享 Widget 或主题。

## 11. 构建与发布

- Android 和 Windows 可以在当前 Windows 电脑构建。
- CI 至少包含 Dart format/analyze/test、Android 控制端构建、Windows 构建、TV Android 构建和 Dart/Kotlin 合同测试。
- Flutter SDK、Dart、Android Gradle Plugin、Gradle 和关键 plugin 版本统一锁定，按计划升级，避免各平台独立漂移。

## 12. 验收门槛

Android 首版完成后，Windows 端达到“支持”必须同时满足：

1. 自动发现与手工 IP、证书指纹固定、配对、状态查询全部通过。
2. 选择 50 张图片、编排并发布至至少 5 台 TV。
3. 重复图片去重、多 TV 独立失败、取消和断线恢复行为与 Android 一致。
4. 平台凭据存储、权限说明、防火墙/本地网络提示符合平台要求。
5. 安装包在最低支持系统和当前系统完成安装、升级、卸载与数据保留测试。
6. Dart 与 Kotlin 对全部协议 fixture 的解析和签名结果一致。

## 13. 依据

- [Flutter 桌面支持](https://docs.flutter.dev/platform-integration/desktop)：Flutter 可编译原生 Windows 应用并支持桌面插件。
- [Flutter 支持平台](https://docs.flutter.dev/reference/supported-platforms)：用于确定锁定 Flutter 版本对应的 Android 与 Windows 支持范围。
- [Flutter package 与 plugin 开发](https://docs.flutter.dev/packages-and-plugins/developing-packages)：平台特有能力可通过 plugin、platform channel 和 federated plugin 隔离。

# SwiperApp

SwiperApp 是一套局域网图片轮播系统。本机或 Android 手机上的 Flutter 控制端负责发现 TV、选择和编排图片、设置播放参数并发布任务；原生 Android TV 应用负责接收、持久化和独立播放。内容提交完成后，即使控制端离线，TV 仍可继续播放。

## 功能介绍

### Android / Windows 控制端

负责选择一些图片并配置图片的播放时长及循环方式，推送至局域网的TV设备

### Android TV 播放端

对局域网中的控制设备推送来的播放任务进行播放。APP本身也具备基础的播放任务管理能力，包括修改单张图片的播放时长、删除播放任务等

## 工作方式

```text
控制端选择图片与参数
        │
        ├─ UDP 39820 / mDNS：发现 TV
        │
        └─ TLS TCP 39821：查询设备、上传素材、提交任务
                              │
                              ▼
                   TV 校验并原子保存到私有目录
                              │
                              ▼
                     本地任务库与离线播放
```

| 用途 | 默认值 |
| --- | --- |
| mDNS 服务 | `_swiper-tv._tcp.` |
| UDP 发现端口 | `39820` |
| Debug HTTPS 端口 | `39821` |
| 控制端单任务图片上限 | `50` |
| 协议和 TV 存储层单任务图片上限 | `200` |
| 单张素材上限 | `30 MiB` |

## 工程目录

```text
apps/controller/           Flutter Android / Windows 控制端
apps/tv-android/           Kotlin + XML/View Android TV 播放端
packages/swiper_protocol/  Dart TLS 客户端、签名和协议测试
contracts/                 OpenAPI、JSON Schema、错误码和跨语言样例
tools/                     完整检查、合同校验和测试图片生成工具
docs/                      产品、技术方案、计划和历史验证记录
assets/                    图标等源素材
test-output/               本地测试产物，已被 Git 忽略
```

应用标识：

| 产物 | 标识 |
| --- | --- |
| Android 控制端 | `com.swiperapp.controller` |
| Android TV Release | `com.swiperapp.tv` |
| Android TV Debug | `com.swiperapp.tv.debug` |
| Windows 可执行文件 | `swiper_controller.exe` |
| Dart 应用包 | `swiper_controller` |

## 开发环境

当前锁定基线为 Flutter 3.41.6、Dart 3.11.4、Android Studio JBR 21、AGP 8.11.1、Gradle 8.14、Kotlin 2.2.20 和 compile/target SDK 36。Android 控制端最低 API 24；TV 工程目标最低 API 19，但真实 API 19 TV 的最终兼容门禁尚未完成。完整版本说明见 [开发版本基线](docs/development-baseline.md)。

不要把本机的 JDK、Android SDK 绝对路径或签名材料写入仓库。Windows 开发机应让 Flutter 和 Gradle 使用 Android Studio 自带的 JBR。

## 构建与检查

在 Windows PowerShell 中运行完整门禁：

```powershell
.\tools\check.ps1
```

该脚本会校验合同和测试图片，检查 Dart/Flutter 格式与静态分析，运行 Dart、Flutter 和 Kotlin 测试，构建 Android 控制端、Windows 控制端与 TV Debug APK，并执行 `git diff --check`。

只检查控制端：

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

主要构建产物：

```text
apps/controller/build/app/outputs/flutter-apk/app-debug.apk
apps/controller/build/windows/x64/runner/Debug/swiper_controller.exe
apps/tv-android/app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions 与下载包

仓库提供持续集成和按标签发布工作流。推送 `v*` 标签后，GitHub Actions 会使用固定 Android 签名密钥生成 TV APK、Android 控制端 APK、Windows 控制端便携 ZIP、`latest.json` 在线更新清单和 SHA-256 校验文件，并创建 GitHub Release。普通提交、Pull Request 或手动触发 CI 也会在 Actions 中构建并上传三端安装包。密钥创建、Secrets 配置和覆盖升级方法见 [GitHub Actions 与 Release 发布](docs/github-actions-release.md)，应用内检查更新流程见 [在线更新](docs/online-update.md)。

## 在线更新

控制端标题栏和 TV 状态面板/任务面板提供“检查更新”按钮，会从 GitHub 最新 Release 读取 `latest.json`，比较版本号、流式下载安装包并校验 SHA-256，然后打开系统安装程序或 Windows 自动替换重启。清单格式见 `contracts/schemas/update.schema.json`，详细流程与限制见 [在线更新](docs/online-update.md)。

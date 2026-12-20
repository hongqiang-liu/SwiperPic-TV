# 本地开发环境检查

检查日期：2026-09-04
开发设备：Windows 11
工作区：`D:\study\SwiperApp`

## 结论

本机已经满足以下开发工作：

- Flutter Android 控制端开发与构建。
- Flutter Windows x64 控制端开发、运行与构建。
- 原生 Android TV 应用开发与构建。

`flutter doctor -v` 的 Flutter、Windows、Android toolchain、Visual Studio、联网资源等检查项全部通过，没有工具链错误。

当前工作区尚未创建 Flutter 和 Android TV 工程，也没有 Android 模拟器或已连接真机。这属于项目和测试设备尚未初始化，不是电脑环境故障。macOS 当前不在开发范围内，不检查其工具链。

## 工具与硬件

| 检查项 | 状态 | 检查结果 |
| --- | --- | --- |
| 操作系统 | 通过 | Windows 11 64 位，25H2 |
| CPU | 通过 | Intel Core Ultra 9 185H，16 核、22 逻辑处理器 |
| 内存 | 通过 | 31.6 GB |
| 磁盘空间 | 通过 | C 盘约 109.3 GB 可用，D 盘约 167.8 GB 可用 |
| Flutter | 通过 | Stable 3.41.6，位于 `C:\Programs\Android\flutter` |
| Dart | 通过 | 3.11.4 |
| DevTools | 通过 | 2.54.2 |
| Android Studio | 通过 | 2025.3，安装于 `C:\Programs\Android\AndroidStudio` |
| Flutter 使用的 Java | 通过 | Android Studio JBR / OpenJDK 21.0.9 |
| Android SDK | 通过 | `C:\Programs\Android\SDK`，SDK 36.1 |
| ADB | 通过 | platform-tools 37.0.0 |
| Android licenses | 通过 | `flutter doctor` 显示全部已接受 |
| Android Emulator | 部分通过 | Emulator 36.4.10 与 WHPX 可用，但尚无系统镜像和 AVD |
| Android 平台 | 通过 | API 31、35、36、36.1 |
| Android Build Tools | 通过 | 35.0.0、36.0.0、36.1.0、37.0.0 |
| Visual Studio | 通过 | Visual Studio Professional 2022 17.14.32 |
| Windows SDK | 通过 | Windows 10 SDK 10.0.26100.0 |
| Windows Flutter 目标 | 通过 | `flutter doctor` 已识别 `windows-x64` 设备 |
| Git | 通过 | Git 2.47.1.windows.1 |
| 依赖下载网络 | 通过 | Flutter、Gradle、Google Android SDK 仓库和 Google Maven 均可访问 |

## Java 配置说明

系统全局 `JAVA_HOME` 当前指向：

```text
C:\Programs\java\jdk-26
```

当前 `sdkmanager.bat` 的批处理版本判断无法正确识别 Java 26，但 Flutter 已自动选择 Android Studio 自带的 JBR 21：

```text
C:\Programs\Android\AndroidStudio\jbr
```

因此 `flutter doctor` 和 Flutter Android 工具链均正常。直接从终端执行 `sdkmanager` 或 TV Gradle 命令前，可在当前 PowerShell 会话切换：

```powershell
$env:JAVA_HOME = 'C:\Programs\Android\AndroidStudio\jbr'
$env:Path = "$env:JAVA_HOME\bin;C:\Programs\Android\SDK\emulator;$env:Path"
```

也可显式告诉 Flutter 使用此 JDK：

```powershell
flutter config --jdk-dir='C:\Programs\Android\AndroidStudio\jbr'
```

如果 `flutter doctor -v` 持续显示 JBR 21，则无需为了 Flutter 修改系统全局 `JAVA_HOME`。TV 工程在 Android Studio 内构建时也应使用 JBR 21。不要在仓库中提交本机绝对路径形式的 `org.gradle.java.home`。

## 尚未初始化的项目内容

工作区目前只有设计文档。按新架构需要创建：

```text
apps/controller/             # Flutter Android + Windows
apps/tv-android/             # 原生 Android TV，minSdk 19
packages/swiper_protocol/    # Dart 协议包
packages/swiper_discovery/   # Flutter 平台发现接口
contracts/                   # OpenAPI / JSON Schema / fixtures
```

Flutter 控制端建议从一开始同时生成 Android 和 Windows runner：

```powershell
flutter create --platforms=android,windows --org=<组织反向域名> apps/controller
```

组织反向域名会进入 Android applicationId 等标识。S-00 已锁定控制端为 `com.swiperapp.controller`、TV 为 `com.swiperapp.tv`，具体版本见 [开发版本与标识基线](./development-baseline.md)。

原生 TV 工程必须生成并提交 Gradle Wrapper。之后使用：

```powershell
.\apps\tv-android\gradlew.bat assembleDebug
```

不需要安装全局 Gradle。

## 运行设备

当前 Flutter 可运行目标包括 Windows、Chrome 和 Edge，但 `adb devices -l` 没有 Android 设备，活动 SDK 也没有系统镜像或 AVD。

Android 控制端开发至少增加一个 x86_64/arm64 手机模拟器或一部 Android 手机。TV 端至少准备：

- 一台目标 Android TV 或电视盒子，用于遥控器、常驻播放和局域网验证。
- 一台 Android 4.4 / API 19 真实设备或同等低版本设备，用于最低版本兼容验证。
- 一台较新 Android TV，用于当前系统权限和后台限制验证。

编译 `minSdk 19` 的 TV 应用不要求安装 `platforms;android-19`。可以使用较新的 `compileSdk`，同时把 TV 模块的 `minSdk` 设置为 19。旧 TV 厂商的网络栈、内存、图片解码器和遥控器行为无法依靠模拟器得出最终结论。

## 非阻塞项

### Flutter 有新版本提示

当前 Flutter 3.41.6 可通过全部 doctor 检查。由于项目还没有代码，可以在创建工程前选择升级到当时的最新 stable；一旦开始开发，应在仓库或 CI 中记录并锁定 Flutter 版本，升级时同时回归 Android 与 Windows。

### Emulator 没有加入 PATH

`emulator.exe` 位于：

```text
C:\Programs\Android\SDK\emulator\emulator.exe
```

Android Studio 和 Flutter 能找到它。只有需要直接在终端执行 `emulator` 时才要把此目录加入 PATH。

### 存在第二套旧 Android SDK

机器上还有：

```text
C:\Program Files (x86)\Android\android-sdk
```

当前 `ANDROID_HOME` 与 `ANDROID_SDK_ROOT` 均正确指向 `C:\Programs\Android\SDK`，暂不影响开发。后续避免在 IDE 中选择旧 SDK，以免平台、许可证和工具版本混用。

## 环境验收命令

项目创建后执行：

```powershell
flutter doctor -v
Push-Location apps/controller
flutter pub get
flutter analyze
flutter test
flutter build apk --debug --target-platform android-arm,android-arm64
flutter build windows --debug
Pop-Location
.\apps\tv-android\gradlew.bat assembleDebug
adb devices -l
```

满足以下条件即可认为 SwiperApp 开发环境与项目均完整可用：

- `flutter doctor -v` 保持无错误。
- Flutter Android Debug APK 与 Windows Debug 应用均可构建。
- 原生 TV Debug APK 可构建。
- 至少有一台 Android 控制端设备和一台 TV 真机可用于局域网联调。
- Android 或 Windows 控制端能通过同一 Dart 协议客户端连接 TV。

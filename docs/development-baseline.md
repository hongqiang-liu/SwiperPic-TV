# 开发版本与标识基线

锁定日期：2026-09-04

## 产品与包标识

| 项目 | 决策 |
| --- | --- |
| 产品族名称 | SwiperApp |
| Android 控制端 applicationId / namespace | `com.swiperapp.controller` |
| Android TV applicationId / namespace | `com.swiperapp.tv` |
| Windows 产品名 | `SwiperApp Controller` |
| Windows runner 名称 | `swiper_controller` |
| Dart 主应用包 | `swiper_controller` |
| Dart 共享包 | `swiper_protocol`、`swiper_discovery` |
| 协议版本 | v1 |

上述 Android 标识作为工程稳定标识使用。Windows 发布证书的 Publisher 必须来自实际签名材料，待 M5 配置；这不阻塞工程和 Debug 构建。

## 工具链版本

| 工具 | 锁定值 | 说明 |
| --- | --- | --- |
| Flutter | 3.41.6 stable，revision `db50e20168` | Android 与 Windows 控制端统一使用 |
| Dart | 3.11.4 | 随 Flutter SDK 提供 |
| DevTools | 2.54.2 | 随 Flutter SDK 提供 |
| JDK | Android Studio JBR 21.0.9 | Flutter/Gradle 构建；不使用系统 JDK 26 |
| Android compileSdk | 36 | 双 Android 工程统一 |
| Android targetSdk | 36 | 发布前按平台规则复核 |
| Android 控制端 minSdk | 24 | Flutter 当前模板基线 |
| Android TV minSdk | 19 | 必须由 T-01 真机门禁验证 |
| Android Gradle Plugin | 8.11.1 | 与锁定 Flutter 模板一致 |
| Gradle Wrapper | 8.14 | 与锁定 Flutter 模板一致 |
| Kotlin Gradle Plugin | 2.2.20 | 与锁定 Flutter 模板一致 |
| Kotlin/JVM bytecode target | 17 | 由 D8/R8 生成兼容 minSdk 的产物 |
| Android SDK | 36.1.0 | 本机可用 SDK；工程 compileSdk 仍固定为 36 |
| Windows SDK | 10.0.26100.0 | Windows 10/11 x64 构建 |
| Visual Studio | 2022 17.14.32 | Desktop development with C++ |

AGP、Gradle 和 Kotlin 的默认值来自 Flutter 3.41.6 本地模板。依赖解析必须通过 wrapper 或 Flutter SDK 完成，不依赖全局 Gradle。

当前网络对 Maven Central 官方域名返回 HTTP 403。Gradle 在 `mavenCentral()` 前配置 Google 托管的 Maven Central 只读镜像 `https://maven-central.storage-download.googleapis.com/maven2/`，原官方仓库保留为后备；没有使用会改写依赖内容的私有代理。

## 目标平台

| 产物 | 最低目标 | 架构/约束 |
| --- | --- | --- |
| Flutter Android 控制端 | Android 7.0 / API 24 | 首发；armv7 与 arm64 Debug 构建 |
| Flutter Windows 控制端 | Windows 10/11 | x64；M5 完成功能验收 |
| Android TV | Android 4.4 / API 19 | Kotlin/Java + XML/View，不依赖 Google Play 服务 |

API 19 是待真机证明的目标。若 T-01 不能在安全 TLS、网络栈或图片解码要求下通过，只能依据真机证据在文档中调整，不能以明文或信任任意证书降级。

## 升级规则

- M0 完成后，里程碑内不做无关工具链或关键依赖升级。
- 升级 Flutter 时同时验证 Android、Windows、Dart 合同测试和两套 Android Debug 构建。
- 升级 AGP/Gradle/Kotlin 前检查 JDK 和 API 19 兼容性，并记录包体变化。
- 仓库不得提交本机 `org.gradle.java.home` 或 Android SDK 绝对路径。

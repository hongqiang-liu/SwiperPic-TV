# 在线更新

SwiperApp 的在线更新以 GitHub Release 作为发布源，不依赖额外服务器。发布工作流在每次 `v*` 标签发布时生成 `latest.json` 更新清单，控制端和 TV 端通过以下固定地址读取最新清单：

```text
https://github.com/hongqiang-liu/SwiperPic-TV/releases/latest/download/latest.json
```

更新包同样从 `releases/latest/download/<fileName>` 下载。清单格式由 [`contracts/schemas/update.schema.json`](../contracts/schemas/update.schema.json) 定义，包含版本号、标签、更新说明，以及三个平台安装包的文件名、大小和 SHA-256：

- `assets.tvAndroid`：TV Release APK
- `assets.controllerAndroid`：Android 控制端 Release APK
- `assets.controllerWindows`：Windows 控制端便携 ZIP

## 应用内流程

控制端标题栏和 TV 状态面板/任务面板都提供“检查更新”入口：

1. 获取 `latest.json`，按语义版本号与当前版本比较；没有新版本时提示已是最新版本。
2. 有更新时显示版本号、包大小和更新说明，用户确认后流式下载到应用缓存目录，并同时计算 SHA-256。
3. 下载大小或 SHA-256 与清单不一致时删除临时文件并中止安装。
4. Android 端通过应用内只读 `UpdateFileProvider` 打开系统安装程序；Android 8.0+ 未授予“安装未知应用”权限时先跳转系统设置，授权返回后继续安装。
5. Windows 端验证 ZIP 后解压到临时目录，启动独立 PowerShell 更新脚本等待当前进程退出，再用 `robocopy` 覆盖安装目录并重新启动 `swiper_controller.exe`。

## 版本号来源

- TV 使用 `apps/tv-android/app/build.gradle.kts` 中的 `versionName` / `versionCode`。
- Flutter 控制端使用构建参数 `--dart-define=SWIPERAPP_VERSION=<版本>`；Release 工作流会从标签自动传入。本地未传该参数时默认为 `0.1.0`。
- 发布工作流在构建前校验 `v<版本>` 标签与 `apps/controller/pubspec.yaml` 的 `version`、TV 的 `versionName` 一致，避免清单版本与安装包不一致。

## 发布要求

- 每次发布必须提高两个 Android 应用的 `versionCode`，并保证 Android 包继续使用同一固定签名证书，否则系统会拒绝覆盖安装。
- Windows 包目前没有代码签名，ZIP 完整性由 `latest.json` 中的 SHA-256 校验；正式分发前应补充 Windows 代码签名和发布源可信度方案。
- 真实 API 19 TV 的在线更新（TLS 1.2 访问 GitHub、系统安装器交互和未知来源授权）仍需在旧 TV 真机验证，当前只完成 JVM 单元测试与构建验证。
- GitHub Release 未发布前，应用内检查更新会失败并显示错误提示，不影响局域网发布和播放。

# GitHub Actions 与 Release 发布

仓库包含两条工作流：

- `.github/workflows/ci.yml`：在 `main` 分支提交、Pull Request 或手动触发时运行合同校验、Dart/Flutter/Kotlin 测试以及 Android、TV、Windows Release 构建，并把三端构建产物上传为 Actions Artifacts，可直接在 Actions 页面下载。
- `.github/workflows/release.yml`：推送 `v*` 标签后验证源码和版本号一致性，使用固定签名密钥构建 TV APK 和 Android 控制端 APK，构建 Windows 便携 ZIP，生成 `latest.json` 在线更新清单和 `SHA256SUMS.txt`，再创建 GitHub Release。

## 下载文件

| 下载文件 | 内容 |
| --- | --- |
| `SwiperApp-TV-Android-<tag>.apk` | TV APK，应用 ID 为 `com.swiperapp.tv` |
| `SwiperApp-Controller-Android-<tag>.apk` | Android 控制端 APK，应用 ID 为 `com.swiperapp.controller` |
| `SwiperApp-Controller-Windows-<tag>.zip` | Windows 控制端完整便携目录 |
| `latest.json` | 应用内“检查更新”使用的在线更新清单（含三个包的 SHA-256 和大小） |
| `SHA256SUMS.txt` | 所有发布文件的 SHA-256 |

Windows 包必须完整解压后再运行 `swiper_controller.exe`。Flutter Windows 应用依赖同目录 DLL 和 `data`，单独复制 EXE 无法运行。

## 创建固定 Android 签名密钥

Android 只有在新旧 APK 的应用 ID 和签名证书都相同时，才允许覆盖安装并保留应用私有数据。TV 和 Android 控制端可以共用一把由项目所有者长期保存的密钥。

在安全目录执行以下命令，按提示设置并记录密码：

```powershell
keytool -genkeypair -v `
  -keystore swiperapp-release.jks `
  -alias swiperapp `
  -keyalg RSA `
  -keysize 2048 `
  -validity 10000
```

至少制作两份离线备份。不要把 JKS、密码或生成的 Base64 文本提交到 Git。密钥丢失后，已经安装的应用无法再通过新签名 APK 覆盖升级。

生成供 GitHub Secret 使用的单行 Base64：

```powershell
$keystoreBytes = [IO.File]::ReadAllBytes((Resolve-Path .\swiperapp-release.jks))
[Convert]::ToBase64String($keystoreBytes) | Set-Clipboard
```

进入 GitHub 仓库的 **Settings → Secrets and variables → Actions → New repository secret**，创建以下四项：

| Secret 名称 | 内容 |
| --- | --- |
| `ANDROID_SIGNING_KEYSTORE_BASE64` | 上一步复制的完整 Base64 |
| `ANDROID_SIGNING_STORE_PASSWORD` | JKS 密码 |
| `ANDROID_SIGNING_KEY_ALIAS` | `swiperapp` |
| `ANDROID_SIGNING_KEY_PASSWORD` | 创建密钥时设置的 key 密码 |

发布工作流缺少任意一项都会立即失败，不会生成使用其他证书的安装包。工作流把 JKS 恢复到 runner 临时目录，两套 Gradle 工程通过 `SWIPERAPP_ANDROID_*` 环境变量读取同一签名配置。

### 本地使用 keystore.properties

两套 Gradle 工程也支持本地 `keystore.properties`（环境变量优先）。推荐把该文件放在仓库之外的签名目录，并通过 `SWIPERAPP_ANDROID_KEYSTORE_PROPERTIES` 指定路径，避免密钥进入 Git 仓库：

```properties
storeFile=swiperapp-release.jks
storePassword=你的密钥库密码
keyAlias=swiperapp
keyPassword=你的 key 密码
```

`storeFile` 为相对路径时，相对于 `keystore.properties` 所在目录解析。构建前在 PowerShell 设置：

```powershell
$env:SWIPERAPP_ANDROID_KEYSTORE_PROPERTIES = 'D:\secure\swiperapp-signing\keystore.properties'
```

未设置该变量时，工程也会读取 `apps/controller/android/keystore.properties` 或 `apps/tv-android/keystore.properties`（已在 `.gitignore` 中忽略）。不要提交 `keystore.properties` 或其中的密码。

## 已安装版本首次切换

固定密钥只能保证从首次使用该密钥发布的版本开始连续覆盖升级。对于设备上已经安装的版本：

- 如果应用 ID 相同，并且原签名 JKS 仍然存在，应把原 JKS 配置为上述 GitHub Secrets；这样可以直接覆盖并保留数据。
- 如果应用 ID 相同但原签名密钥已经丢失，新密钥无法覆盖旧版本。Android 不允许绕过签名检查。
- 如果 TV 上安装的是 `com.swiperapp.tv.debug`，它与 Release 的 `com.swiperapp.tv` 是两个应用，无法通过覆盖安装共享私有数据。需要先由旧应用实现数据导出/迁移，或者接受一次性重新安装和重新发布任务。

在决定首次正式发布使用哪把密钥前，不要卸载或清除现有应用。可以先保留一份当前已安装 APK，用 `apksigner verify --print-certs` 查看其证书摘要，再与准备使用的 JKS 证书核对。

## 首次上传仓库

先在 GitHub 新建一个空仓库，不要让 GitHub 自动创建 README、`.gitignore` 或 License。审查并提交需要发布的源码和 `.github` 配置，然后执行：

```powershell
git remote add origin https://github.com/<你的账号>/<仓库名>.git
git push -u origin main
```

如默认分支不是 `main`，同步调整 `.github/workflows/ci.yml` 的分支条件。发布 job 使用仓库自带的 `GITHUB_TOKEN` 并申请 `contents: write`，无需创建 Personal Access Token。若组织策略禁止写入，需在仓库的 **Settings → Actions → General → Workflow permissions** 中允许 Actions 写入仓库内容。

## 创建版本

发布前同步修改以下两个应用版本：

- `apps/controller/pubspec.yaml` 中的 `version`。
- `apps/tv-android/app/build.gradle.kts` 中的 `versionCode` 与 `versionName`。

标签去掉前缀 `v` 后必须与这两个 `versionName` 完全一致，发布工作流会在构建前检查并拒绝不一致的标签。TV 端和 Flutter 控制端的“检查更新”会读取最新 Release 的 `latest.json`，详见 [在线更新](online-update.md)。

`versionCode` 必须比已安装版本更大，否则 Android 会拒绝降级安装。完成验证和提交后，创建并推送标签：

```powershell
.\tools\check.ps1
git tag -a v0.1.0 -m "SwiperApp v0.1.0"
git push origin main
git push origin v0.1.0
```

标签推送后，在 GitHub 的 **Actions → Release** 查看进度。全部 job 成功后，三个包和校验文件会出现在 **Releases**。工作流也支持手动运行，但输入必须是已存在的安全标签：以 `v` 开头，且只包含字母、数字、点、下划线或连字符。

以后发布新版本时继续使用同一组 Secrets，并同时增加两个 Android 应用的版本号。安装时可直接打开新 APK，或使用：

```powershell
adb install -r .\SwiperApp-TV-Android-v0.1.1.apk
adb install -r .\SwiperApp-Controller-Android-v0.1.1.apk
```

`-r` 会保留应用数据；应用 ID、签名证书和版本号必须满足 Android 的升级检查。

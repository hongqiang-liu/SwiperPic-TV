此版本由 GitHub Actions 从对应版本标签自动构建并发布。

下载与使用：

- `SwiperApp-TV-Android-*.apk`：安装到 Android TV。应用 ID 为 `com.swiperapp.tv`。
- `SwiperApp-Controller-Android-*.apk`：安装到 Android 手机或平板。
- `SwiperApp-Controller-Windows-*.zip`：完整解压后运行 `swiper_controller.exe`，不要只复制 EXE。
- `latest.json`：供应用内“检查更新”使用的在线更新清单。
- `SHA256SUMS.txt`：所有发布文件的 SHA-256 校验值。

控制端与 TV 需处于可互通的同一局域网。广播发现受限时，可在控制端使用手动 IP。

控制端标题栏和 TV 状态面板/任务面板中的“检查更新”会读取本仓库最新 Release 的 `latest.json`，校验 SHA-256 后下载并打开系统安装程序。

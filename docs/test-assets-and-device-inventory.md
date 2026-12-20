# 测试资产与设备台账

更新日期：2026-09-05

## 稳定图片样本

执行以下命令会在已忽略的 `test-output/test-assets/` 目录生成样本和带 SHA-256 的 `manifest.json`：

```powershell
.\tools\check.ps1
# 或仅生成图片样本
python .\tools\generate_test_assets.py --verify
```

生成器固定使用 `tools/requirements.txt` 中的 Pillow 12.1.1，所有像素、编码参数、文件名和顺序均为确定值。样本不来自用户图片，也不进入应用或 Git 历史。

| 测试集 | Manifest 键 | 用途 |
| --- | --- | --- |
| 1 张 | `gallery-1` | 单图循环、重复命令、冷启动 |
| 50 张 | `gallery-50` | 常规发布、断网与恢复、逐文件进度 |
| 200 张 | `gallery-200` | 数量上限、编辑性能、缓存和长稳 |
| 特殊样本 | `special` | 横/竖图、EXIF 旋转、透明 PNG、静态 WebP、渐进 JPEG、CMYK JPEG、4K、重复内容、损坏/截断、伪 MIME、超过 30 MiB |

协议 JSON、未知字段、缺失字段、未知枚举、错误正文和 SHA/HMAC 样本位于 `contracts/fixtures/`，由 Dart/Kotlin/Python 三套测试共同读取。

## 设备与环境台账

`Not available` 表示设备尚未提供，不代表验证通过。设备到位后必须填写真实品牌、型号、系统构建、CPU、内存、存储、网络和证据路径。

| 测试 ID | 最低要求 | 当前对象 | 状态 | 负责阶段 |
| --- | --- | --- | --- | --- |
| TV-19 | Android API 19 真机、遥控器、Wi-Fi、有线/无线信息 | Not available | Blocked by hardware | T-01 / M1 |
| TV-19-SIM | Android API 19 模拟器 | `Swiper_TV_API19`，Android 4.4.2 x86，1080p | T-00 install/start/focus passed | T-00 regression only |
| TV-DEV-29 | 双设备调试接收端（不计 TV 验收） | HUAWEI BAH3-W59 平板；Android 10 / API 29；Kirin 820；arm64；1200×2000 @ 320 dpi；Wi-Fi + USB ADB；不含 Leanback/television feature | TLS 1.2、证书固定、错误指纹拒绝、自动发现、顺序/时长/循环/非循环/切换特效发布、任务列表/播放/删除/素材回收和重启恢复通过 | T-01 supplemental / 当前设备 MVP |
| TV-21 | Android API 21 TV/盒子 | Not available | Blocked by hardware | T-10 / I-03 |
| TV-23 | Android API 23 TV/盒子 | Not available | Blocked by hardware | T-10 / I-03 |
| TV-28 | Android API 28 TV/盒子 | Not available | Blocked by hardware | T-10 / I-03 |
| TV-CURRENT | 当前主流 Android TV、4K | Not available | Blocked by hardware | T-10 / I-03 |
| CTRL-24 | Android API 24 手机或模拟器 | Not available | Blocked by device image/hardware | C-10 / I-03 |
| CTRL-29 | Android API 29 手机或模拟器 | HUAWEI BAH3-W59 平板；Android 10 / API 29；BAH3-W59 3.0.0.169；Kirin 820；arm64；约 5.7 GiB RAM；约 67.9 GiB 可用数据空间；1200×2000 @ 320 dpi；Wi-Fi + USB ADB | Available；Flutter Debug 启动及 T-01 证书固定集成测试通过 | C-10 / I-03 |
| CTRL-33 | Android API 33 手机或模拟器 | Xiaomi 12X（2112123AC / psyche）；Android 13 / API 33；TKQ1.221114.001；安全补丁 2024-11-01；Kona；arm64；约 7.4 GiB RAM；约 115.7 GiB 可用数据空间；1080×2400 @ 440 dpi；Wi-Fi + USB ADB | Available；Flutter Debug 安装/启动、发现、系统多图片选择、排序、长文件名、任务名、统一/逐图时长、循环开关、特效和发布真机验证通过 | C-10 / I-03 / 当前设备 MVP |
| CTRL-CURRENT | 当前 Android 控制设备 | Xiaomi 12X（2112123AC / psyche）；Android 13 / API 33；TKQ1.221114.001；arm64；1080×2400 @ 440 dpi；USB ADB | Available；Release 覆盖安装与启动通过；系统同时提供小米图库 `com.miui.gallery` 的 `ACTION_GET_CONTENT` 和框架 Photo Picker；用于验证厂商图库优先的新三级策略 | C-10 / I-03 |
| WIN-11 | Windows 11 25H2 x64、SDK 10.0.26100.0 | 当前开发机 | Flutter x64 Debug 构建、双主题 Widget 测试、UDP 发现本机响应器、Win32 多图对话框编译及手动 TLS 直连华为（USB TCP 转发）通过；桌面 UI 自动化待可用服务 | C-00 / I-04 |
| WIN-10 | Windows 10 x64 | Not available | Blocked by hardware/VM | C-11 / I-04 |
| NET-HOME | 2.4/5 GHz、DHCP 变化、断网重连 | 当前 Wi-Fi `172.16.128.0/20`；小米 `172.16.139.13`，华为 `172.16.131.172` | 双向 ping 与直连 TLS 上传通过；频段、DHCP 变化和断网重连待测 | I-01 onward |
| NET-ISOLATED | 访客网络/AP 隔离 | Not recorded | Pending | C-04 / I-03 |

2026-09-04 已通过 ADB 和 Flutter 识别 `CTRL-29` 与 `CTRL-33`；2026-09-05 先使用 HUAWEI VRD-W10 验证 API 29 厂商图库路径，随后将 Xiaomi 12X 设为当前控制端，用于验证 API 33 上厂商图库与 Photo Picker 的选择优先级。HUAWEI BAH3-W59 继续作为 `TV-DEV-29` 接收端；其系统属性为 `tablet`，不含 Leanback/television feature，不能计作真实 TV、遥控器或 API 19 验收。已安装但默认关闭 `Swiper_TV_API19` AVD。Flutter 还识别 Windows 和浏览器，浏览器不在产品范围，不得替代 Android/TV 验收。

## 验收引用

- T-01：`TV-19` + 特殊样本中的 4K/EXIF + 单图片集。
- I-01：`TV-19` 或实际最低兼容 TV + `CTRL-24`，并使用 `contracts/fixtures/` 安全向量。
- I-02：单台 TV + 100 张场景（取 `gallery-200` 前 100 项）和故障注入记录。
- I-03：至少 5 台真实 TV，覆盖最低/当前系统；`gallery-200`、全部特殊样本和 72 小时记录。
- I-04：`WIN-10`、`WIN-11` 与至少 5 台 TV，复用 Android 阶段素材、协议和故障集。

模拟器可补充 API 行为回归，但 API 19 厂商 TLS/NSD/解码/遥控器、5 TV 发布和长稳结果必须来自真实设备。

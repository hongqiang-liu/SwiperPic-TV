# API 19 兼容性探针

更新日期：2026-09-04
任务：T-01
当前状态：Verify（API 19 模拟器及 API 33 → API 29 双设备预验证通过，真实 API 19 TV 门禁未执行）

## 探针范围

TV Debug 构建包含一个只用于 T-01 的兼容探针：

- 首次运行通过 Android Keystore 生成不可导出的设备密钥和自签名证书：API 19–22 使用 2048 位 RSA，API 23+ 使用 P-256 EC；后续启动复用对应 alias。
- 只启用 TLS 1.2 的小型 HTTPS server，固定端口 39821、2 个工作线程、请求 header/正文大小和超时限制。
- `_swiper-tv._tcp.` NSD 注册。
- `PUT /v1/probe/image` 使用 16 KiB 缓冲流式落盘并同步计算 SHA-256，哈希或最小解码失败时保留已验证图片。
- 按目标屏幕计算 2 的幂采样率，上传成功后显示已验证图片；进程重启从应用私有目录恢复。
- Dart 探针客户端仅在证书 DER 的 SHA-256 与指定指纹完全相等时接受自签名证书，哈希和上传均使用流。

未鉴权的图片探针仅在 `BuildConfig.ENABLE_DIAGNOSTIC_LOGS=true` 的 Debug 构建启动；Release 构建不会监听该端口。正式配对和 HMAC 请求管线仍由 T-03/T-04 实现。

## API 19 模拟器预验证

环境：`Swiper_TV_API19`，Android 4.4.2 / API 19，x86，1080p，无窗口 Emulator 36.4.10。

| 项目 | 结果 |
| --- | --- |
| APK 安装/启动 | 通过；更新安装成功，最近一次 Activity 启动 740 ms |
| 设备证书持久化 | 通过；更新安装和进程重启前后 SHA-256 指纹保持 `0eb75248…0d3943af` |
| TLS | 通过；TLS 1.2，`TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA` |
| 证书固定 | 正确指纹通过；全零错误指纹被 Dart/BoringSSL 以 `CERTIFICATE_VERIFY_FAILED` 拒绝 |
| NSD | 通过；系统日志记录 `_swiper-tv._tcp.` 注册成功，名称 `Swiper TV Probe` |
| 4K 流式上传 | 通过；149,243 字节，SHA-256 `637a883d…ba0e362a`，最近一次服务端处理 36 ms |
| 采样解码 | 通过；3840×2160 输入解码为 1920×1080；单元测试验证 720p 目标 sample size 为 2 |
| 损坏图片 | 通过；返回 422 `IMAGE_DECODE_FAILED`，当前 149,243 字节图片未改变 |
| 重启恢复 | 通过；force-stop/restart 后证书指纹和 `current-image` 均保留 |
| UI/遥控器基础 | 通过；图片 View 存在，设置按钮保持焦点，返回键回到 Launcher，沉浸标志 `0x1706` |
| 单次上传后内存快照 | TOTAL 24,152 KiB；Dalvik Heap 17,432 KiB；Native Heap 1,746 KiB；10 Views |

这些数字只描述模拟器预验证，不能作为真实旧 TV 的性能或安全兼容结论。

## API 29 Flutter 控制端真机补充验证

设备：HUAWEI BAH3-W59 平板，Android 10 / API 29，Kirin 820，arm64，约 5.7 GiB RAM、67.9 GiB 可用数据空间，1200×2000 @ 320 dpi，通过 Wi-Fi 和 USB ADB 连接。系统声明 `tablet`，不含 Leanback/television feature，因此只登记为 `CTRL-29`。

协议包提供可由命令行与 Flutter 共用的 `TlsProbeClient`；集成测试在平板进程内通过 USB reverse、主机转发连接 API 19 模拟器上的 TV 探针，未放宽证书验证。

| 项目 | 结果 |
| --- | --- |
| Flutter Debug APK | 通过；普通应用安装启动，无崩溃，宽屏侧栏布局正常 |
| 精确证书固定 | 通过；正确 SHA-256 指纹完成 TLS 1.2 hello |
| 错误指纹 | 通过；修改首个十六进制字符后握手被拒绝 |
| 流式上传 | 通过；真机生成 69 字节有效 PNG，服务端 SHA-256 一致并返回 `VERIFIED` |
| 服务端会话 | API 19 模拟器记录 `TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA` |

补充观察：在该华为平板上诊断性启动 TV Debug 探针时，厂商 Conscrypt/Android Keystore 的 RSA 服务端握手返回 `RSA routines: OPENSSL_internal:internal error`。探针现按系统版本选用证书算法：API 19–22 保持已验证的 RSA，API 23+ 改用 P-256 EC；华为端随后成功完成 ECDSA TLS 握手。该平板不是 TV 测试对象，因此结果只证明诊断链路，不替代 T-10 的真实 TV 矩阵。

## API 33 小米控制端到华为调试接收端

控制端：Xiaomi 12X（2112123AC / psyche），Android 13 / API 33，Kona，arm64，约 7.4 GiB RAM，1080×2400 @ 440 dpi。接收端：HUAWEI BAH3-W59，Android 10 / API 29，仅作为 `TV-DEV-29` 调试替身。两台设备位于 `172.16.128.0/20` Wi-Fi，双向 ping 通过；测试由小米应用进程直接连接华为 `172.16.131.172:39821`，不经过 USB reverse 或开发主机转发。

执行：`flutter test integration_test/tls_probe_test.dart -d 6ffac9ca`，并通过 `--dart-define` 注入华为地址、端口和当次证书指纹；3 项集成测试全部通过。随后重新构建并安装普通 arm64 Debug APK，确认 `MainActivity` 处于 resumed 状态，语义树包含紧凑布局的标题、空状态和 3 个底部导航项。

| 项目 | 结果 |
| --- | --- |
| USB 安装/启动 | 通过；MIUI USB 安装授权完成后普通 arm64 Debug APK 安装并启动，无崩溃 |
| 证书与 TLS | 华为端 P-256 EC 证书指纹 `0ca72a97…03d3454`；TLS 1.2，`TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256` |
| 精确证书固定 | 正确指纹连接通过；修改首个十六进制字符后 `HandshakeException`，请求被拒绝 |
| 小图流式上传 | 通过；应用内生成有效 1×1 PNG，服务端 SHA-256 与客户端一致并返回 `VERIFIED` |
| 4K 流式上传 | 通过；应用内生成 3840×2160 RGB PNG，24,256 字节，SHA-256 `adccb2fd…3d64eb6`，服务端处理 35 ms |
| 采样解码 | 通过；4K 输入在华为 1200×2000 屏幕目标下解码为 1920×1080 |

以上验证补强了两台真实 Android 设备之间的 Wi-Fi、TLS 和上传互操作性，但华为平板没有电视特征和真实遥控器，系统版本也不是 API 19，不能解除 T-01/M1 的真实旧 TV 门禁。

## 真实硬件门禁

以下全部完成前，T-01、M1 和 `feat(tv): validate legacy TV compatibility` 提交不得标记完成：

1. 提供真实 Android 4.4 / API 19 TV 或盒子，并记录品牌、型号、系统构建、CPU、RAM、可用存储和网络方式。
2. 使用已就绪的 Android Flutter 控制设备，在真实局域网通过 NSD 或手工 IP 获取真实 TV 的证书指纹并完成精确固定连接。
3. 上传 4K/超大图片，确认流式 SHA-256、采样尺寸、耗时、吞吐、Java/native heap 和最终显示。
4. 网络切换、进程重启和 TV 重启后，证书及图片仍可用。
5. 连续播放至少 1 小时，至少记录开始/结束 PSS、Java/native heap、线程、句柄、崩溃/ANR 和画面状态。
6. 使用真实遥控器验证方向、确认、返回、全屏和屏幕常亮。

如果真实硬件不支持可接受的 TLS 1.2/共同密码套件，必须记录证据并评估调整到 API 21；不得改为 HTTP 或接受任意证书。

# SwiperApp 文档

SwiperApp 是一套仅在局域网内工作的图片轮播系统，由 Flutter 跨平台控制端和原生 Android TV 播放端组成。控制端首发 Android，后续扩展 Windows；用户选择图片、编排顺序与效果，并把内容发布到一台或多台 TV，TV 保存已发布内容并独立循环播放。

## 文档目录

- [产品需求说明](./01-product-requirements.md)：目标、用户流程、功能需求、非功能需求、验收标准和首版边界。
- [技术方案](./02-technical-design.md)：总体架构、Android 兼容策略、设备发现与配对、传输协议、播放与存储设计。
- [局域网接口协议](./03-lan-protocol.md)：可直接用于开发联调的接口、状态模型、幂等与错误码约定。
- [迭代与测试计划](./04-roadmap-and-test-plan.md)：实施阶段、风险、测试矩阵和后续音乐扩展路径。
- [本地开发环境检查](./05-development-environment-check.md)：当前电脑的 Flutter Android、Flutter Windows 与原生 Android TV 工具链状态。
- [Flutter 跨平台控制端决策](./06-flutter-controller-strategy.md)：Flutter 架构边界、平台适配、桌面扩展和发布策略。
- [开发执行总计划](./07-development-execution-plan.md)：双端依赖、里程碑、排期、协作方式和发布门禁。
- [TV 端开发计划](./08-tv-development-plan.md)：原生 Android TV 的任务分解、产出和逐阶段验收。
- [Flutter 控制端开发计划](./09-flutter-controller-development-plan.md)：Android 首发与后续 Windows 端的任务分解和验收。
- [开发任务执行提示词](./10-development-execution-prompt.md)：用于驱动开发代理逐项实现、测试并按阶段提交代码。
- [开发版本与标识基线](./development-baseline.md)：锁定应用标识、Flutter/JDK/Gradle/SDK 版本和升级规则。
- [开发进度](./development-progress.md)：逐任务记录实现、验证、风险和阶段提交。
- [测试资产与设备台账](./test-assets-and-device-inventory.md)：确定性图库、异常样本、设备槽位和验收引用。
- [API 19 兼容性探针](./api19-compatibility-probe.md)：T-01 模拟器证据、真实旧 TV 门禁和基线决策。
- [当前双设备功能闭环](./current-device-mvp.md)：小米 12X 控制端到华为 BAH3-W59 调试 TV 端的发现、编排、发布和播放实测结果。
- [GitHub Actions 与 Release 发布](./github-actions-release.md)：CI、标签发布、固定 Android 签名密钥配置与升级说明。
- [在线更新](./online-update.md)：`latest.json` 清单、控制端和 TV 的下载校验与安装流程。

## 当前关键决策

| 事项 | 决策 |
| --- | --- |
| 网络范围 | 只支持控制设备与 TV 位于同一局域网；不依赖云端和账号体系 |
| 系统角色 | TV 是原生 Android 内容接收服务端和播放器；Flutter 应用负责发现、编排和发布 |
| 控制端平台 | 首发 Android（API 24+），后续支持 Windows 10/11；macOS 与 Web 当前不在范围内 |
| 多 TV 控制 | 一个控制端可选择多台 TV 并行发布；每台设备独立显示进度和结果 |
| 离线播放 | TV 完整接收并提交播放清单后，从本地存储播放；控制端离线不影响当前轮播 |
| 播放任务 | 控制端每次发布创建一个独立任务；TV 可查看、播放和删除任务，删除时回收不再被其他任务引用的素材 |
| TV 最低版本 | 目标为 Android 4.4 / API 19；首轮原型必须在真实旧设备验证，若依赖或硬件解码无法满足，再将正式基线调整为 API 21 |
| 当前设备验收 | 已按用户指定，以小米 12X 为控制端、HUAWEI BAH3-W59 为调试 TV 端完成 Debug 功能闭环；这不替代 API 19、真实 TV 遥控器或生产安全验收 |
| Android 控制端 | Flutter，Android 7.0 / API 24 起；业务逻辑与桌面端共享 |
| 桌面控制端 | Flutter Windows；文件选择、mDNS、防火墙和凭据存储使用 Windows 适配层 |
| 控制端主题 | Android 与 Windows 共用 Material 3 主题；优先跟随系统明暗模式，无法获取时使用亮色，并可在标题栏手动切换 |
| 应用图标 | 控制端与 TV 端共用放大的三层照片视觉；控制端以设置齿轮、TV 端以播放三角区分；Android 提供多密度 PNG，Windows 提供多尺寸 ICO |
| TV UI 技术 | 原生 Kotlin/Java + XML/View，避免 Flutter/Compose 增加旧 TV 的包体、内存和系统兼容风险 |
| 传输方式 | mDNS/NSD 自动发现，手工 IP 作为兜底；HTTPS 传素材和命令，SHA-256 校验完整性 |
| 发布语义 | 上传到暂存区，校验全部素材后原子提交新清单，避免半套内容被播放 |
| 首版安全 | TV 通过二维码或证书指纹建立 HTTPS 信任，再用一次性配对码授权；配对后使用设备令牌和请求签名 |

## 待产品确认但不阻塞首版设计的问题

以下项目已采用默认值，开发前可按实际设备和业务调整：

- 控制端每个播放清单最多选择 50 张，协议和 TV 存储层上限仍为 200 张；单张原图不超过 30 MB。
- TV 为每个已提交清单保留一份当前版本，并保留一份上一版本用于失败回滚。
- 首版支持 JPEG、PNG、WebP 静态图片；GIF、HEIF/HEIC、视频不在首版范围。
- 默认单图时长 10 秒，可设置 2–300 秒；效果包含淡入淡出、水平滑动、缩放和平滑无动画切换。
- 多台 TV 默认接收同一清单和同一配置；针对单台 TV 的不同清单作为后续增强。
- 首版不要求多台 TV 帧级同步，只要求每台 TV 在发布成功后独立稳定播放。

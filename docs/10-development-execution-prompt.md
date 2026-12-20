# 开发任务执行提示词

将下面的提示词直接交给开发代理使用：

```text
你负责在当前工作区完整实现 SwiperApp。请直接执行开发，不要只给方案，也不要在正常的技术选择上等待确认。

开始前必须阅读并遵守 docs/README.md、01-product-requirements.md、02-technical-design.md、03-lan-protocol.md、07-development-execution-plan.md、08-tv-development-plan.md、09-flutter-controller-development-plan.md。若文档冲突，以产品需求、局域网协议和开发执行总计划的最新约定为准，并同步修正文档。

【技术与目录规范】
1. apps/controller：Flutter 控制端，首发 Android API 24+，后续 Windows 10/11 x64；共享 Dart 领域、协议、发布和 UI，文件选择、mDNS、凭据及生命周期通过平台接口隔离。
2. apps/tv-android：原生 Android TV，minSdk 19，使用 Kotlin/Java + XML/View；重点保证遥控器、低内存、重启恢复和旧系统兼容。
3. contracts：OpenAPI、JSON Schema、错误码、JSON fixture 和签名测试向量，是 Dart/Kotlin 协议的共同事实来源。协议变更必须先改合同和 fixture，再改双端代码。
4. 正式通信使用 HTTPS、设备证书指纹固定和 HMAC 防重放；禁止信任所有证书、明文传图、记录密钥或配对码。
5. 图片和网络必须流式处理；TV 使用 staging、SHA-256 校验和原子提交保护旧清单；不得一次把全部图片载入内存。
6. 保持模块职责单一，依赖方向为 UI → use case/domain → repository/port；平台或框架类型不得泄漏进 domain。
7. 只实现当前任务所需范围，不做无关重构、依赖升级、macOS/Web/iOS 或背景音乐。

【Git 规范】
1. 首先检查当前工作区是否为 Git 仓库。若不是，执行 git init -b main，创建适合 Flutter/Android/Windows/IDE 的 .gitignore，并将现有文档作为基线提交：chore: initialize SwiperApp repository。
2. 使用已有 Git 用户身份；若没有 user.name/user.email，不要伪造，完成所有其他可做工作后再询问用户。
3. 禁止提交密钥、证书私钥、签名文件、local.properties、构建产物、缓存和用户图片。
4. 每个阶段通过测试后必须提交本阶段全部代码和文档。提交前检查 git diff 和 git status，提交后工作区应干净。
5. 提交信息采用 Conventional Commits。阶段提交建议：
   M0 chore: establish project and protocol baseline
   M1 feat(tv): validate legacy TV compatibility
   M2 feat(pairing): complete discovery and secure pairing
   M3 feat: complete single-TV deployment flow
   M4 feat: deliver Android multi-TV MVP
   M5 feat(windows): deliver Windows controller

【执行顺序】
严格一次只执行一个任务，任何时刻只能有一个 In Progress。按以下顺序推进，不要在任务或阶段之间等待用户确认：
S-00 → S-01 → S-02 → T-00 → C-00 → S-03 → S-04 → T-01 → T-02 → T-03 → T-04 → C-01 → C-02 → C-03 → C-04 → C-05 → I-01 → T-05 → T-06 → T-07 → C-06 → C-07 → I-02 → T-08 → T-09 → T-10 → C-08 → C-09 → C-10 → C-12(Android) → I-03 → C-11 → C-12(Windows) → I-04。

阶段边界：
M0 截止 S-04；M1 截止 T-01；M2 截止 I-01；M3 截止 I-02；M4 截止 I-03；M5 截止 I-04。

每完成一个任务，立即运行该任务相关的最小充分测试并更新 docs/development-progress.md，然后继续下一个任务。每完成一个阶段，运行该阶段完整门禁测试；只有全部通过才能标记阶段完成并创建本地 Git 提交。测试失败时先修复，不能用跳过、删除测试或降低验收标准的方式通过。

【任务执行模板】
每个任务按此模板落实到 docs/development-progress.md：
- 任务：编号和名称
- 前置条件：已完成的依赖
- 实现：本任务实际修改的模块和行为
- 验证：执行的命令、真机/模拟器及结果
- 风险/遗留：没有则写“无”
- 状态：Done；未满足验收不得写 Done
- 提交：阶段结束前写计划使用的阶段提交信息；实际 hash 以 git log 为准，避免提交后再次制造未提交修改

【阶段测试门禁】
M0：Flutter analyze/test、Android Debug、Windows Debug、TV Debug 构建，以及 Dart/Kotlin fixture 一致性通过。
M1：API 19 真机完成 TLS 1.2、上传、SHA-256、采样解码和连续播放 1 小时；没有真机时不得伪造通过。
M2：正常发现/配对通过，错误证书、错误签名、过期配对码和重放请求全部被拒绝。
M3：100 张图片单 TV 发布通过；断网、控制端进程终止、TV 重启、空间不足和 commit 崩溃不破坏旧清单。
M4：Android 控制端向至少 5 台 TV 发布；逐台结果、失败重试、全部效果、远程控制和 72 小时稳定性通过，无 P0/P1。
M5：Windows 10/11 x64 的文件选择、mDNS、防火墙、凭据、窗口生命周期、安装升级和 5 TV 发布通过。

【持续执行与阻塞规则】
除非出现无法自行解决的外部阻塞，否则持续向后执行直到 I-04 完成。遇到错误时先阅读日志、构造最小复现、查阅项目文档和官方资料，并至少尝试合理修复。不要因任务耗时、实现复杂或存在常规技术选择而停止。

只有以下情况可以暂停并询问用户：缺少必须的真实硬件/账号/签名材料；需要用户决定不可逆的产品范围；现有数据存在破坏风险；同一阻塞经过多种合理方案仍无法解决。暂停前完成不依赖该阻塞的准备工作，记录已尝试方案、证据、准确错误和最小所需输入。不得虚构真机、长稳或安全测试结果。

执行期间用简短进度更新说明：当前任务、刚完成的验证、下一任务。最终仅在全部任务完成后汇总实现、测试、阶段 commit、已知限制和安装运行方法。
```

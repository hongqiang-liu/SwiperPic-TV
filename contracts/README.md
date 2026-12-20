# Protocol contracts

本目录是 Dart 控制端与 Kotlin TV 端的共同事实来源。协议变更必须先修改本目录，再修改双端实现。

- `openapi.yaml`：HTTPS endpoint、鉴权 header、请求、响应和 HTTP 状态合同。
- `schemas/`：JSON Schema Draft 2020-12 数据模型；未声明字段默认允许并由客户端忽略，必填字段仍严格校验。`update.schema.json` 定义 GitHub Release 的 `latest.json` 在线更新清单，控制端与 TV 按平台选择素材并用其中的 SHA-256 校验下载结果。
- `error-codes.yaml`：稳定错误码、HTTP 映射和重试语义。
- `fixtures/`：S-02 建立的跨语言 JSON 样例、损坏样例和签名向量。

# 局域网接口协议

本文定义首版联调语义；可执行 OpenAPI 3.1 与 JSON Schema 位于 `contracts/`，字段语义和状态机必须保持一致。

## 1. 基本约定

- 服务类型：`_swiper-tv._tcp.local.`
- 传输层：HTTPS；TV 使用设备自签名证书，Android/Windows 控制端在首次配对前通过 TV 屏幕二维码或手工指纹核对完成证书固定。
- API 前缀：`/v1`
- 数据接口：JSON，UTF-8。
- 素材接口：`application/octet-stream` 流式上传。
- ID：建议使用 UUIDv4 或 ULID；素材 ID 固定为 `sha256-<64位小写十六进制>`。
- 时间：对外展示时间采用 ISO 8601 UTC；超时和播放调度使用本机单调时钟。
- 未识别 JSON 字段必须忽略，以保证向前兼容；缺少必填字段必须返回稳定错误码。
- 每个响应包含 `requestId`，便于控制端和 TV 对照日志。

## 2. 协议版本与能力

公开探测接口（仍通过 HTTPS，响应无需控制器鉴权）：

```http
GET /v1/hello
```

```json
{
  "deviceId": "tv-f47ac10b",
  "deviceName": "客厅电视",
  "protocol": { "min": 1, "max": 1 },
  "pairingEnabled": true,
  "authRequired": true,
  "requestId": "req-01J..."
}
```

配对后的设备信息：

```http
GET /v1/device
```

```json
{
  "deviceId": "tv-f47ac10b",
  "deviceName": "客厅电视",
  "appVersion": "1.0.0",
  "androidApi": 19,
  "screen": { "width": 1920, "height": 1080 },
  "storage": { "availableBytes": 4294967296 },
  "capabilities": {
    "imageMimeTypes": ["image/jpeg", "image/png", "image/webp"],
    "transitions": ["NONE", "FADE", "SLIDE_LEFT", "SLIDE_RIGHT", "KEN_BURNS"],
    "maxItems": 200,
    "maxAssetBytes": 31457280,
    "audio": false
  },
  "currentPlaylist": {
    "playlistId": "01J...",
    "revision": 3,
    "name": "门店秋季活动"
  },
  "requestId": "req-01J..."
}
```

控制端在发布前取所有目标 TV 的能力交集。若某台 TV 不支持清单中的格式或效果，应标出该设备并采用用户可见的降级规则；不能静默改变全部设备的效果。

## 3. 配对接口

```http
POST /v1/pair
Content-Type: application/json
```

```json
{
  "code": "482913",
  "controllerId": "controller-550e8400-e29b-41d4-a716-446655440000",
  "controllerName": "展厅控制台",
  "clientNonce": "base64-random-32-bytes"
}
```

成功返回一次性密钥：

```json
{
  "deviceId": "tv-f47ac10b",
  "accessSecret": "base64-random-32-bytes",
  "keyId": "key-01J...",
  "protocolVersion": 1,
  "requestId": "req-01J..."
}
```

建立配对连接前，控制端必须已经从 TV 屏幕取得并核对完整证书指纹。配对限制：

- 验证码默认 5 分钟失效，验证成功后立即轮换。
- 同一来源连续 5 次错误后锁定 10 分钟。
- `/hello` 与 `/pair` 之外的接口默认都需要鉴权。
- TV 必须提供撤销控制器的本地操作；撤销后原密钥立即失效。

## 4. 请求鉴权

每个受保护请求包含：

```http
X-Swiper-Key-Id: key-01J...
X-Swiper-Counter: 1042
X-Swiper-Nonce: base64-random-16-bytes
X-Content-SHA256: <正文 SHA-256；无正文时为空正文哈希>
Authorization: Swiper-HMAC-SHA256 <base64-signature>
```

规范签名串：

```text
METHOD + "\n" +
PATH_WITH_SORTED_QUERY + "\n" +
X_SWIPER_KEY_ID + "\n" +
X_SWIPER_COUNTER + "\n" +
X_SWIPER_NONCE + "\n" +
X_CONTENT_SHA256
```

签名为 `HMAC-SHA256(accessSecret, canonicalString)`。TV 使用常量时间比较，验证计数器单调性并保存最近随机数窗口。连接失败重试时可以复用业务幂等键，但必须生成新的计数器、随机数和签名。

## 5. 创建发布任务

```http
POST /v1/deployments
Idempotency-Key: <控制端生成的稳定键>
```

请求：

```json
{
  "clientDeploymentId": "01J...",
  "playlist": {
    "schemaVersion": 1,
    "playlistId": "01J...",
    "revision": 3,
    "name": "门店秋季活动",
    "items": [
      {
        "itemId": "01J...",
        "assetId": "sha256-a3...",
        "durationMs": 10000,
        "fitMode": "FIT",
        "transition": { "type": "FADE", "durationMs": 600 }
      }
    ],
    "playback": {
      "loop": true,
      "order": "SEQUENTIAL",
      "backgroundColor": "#000000"
    },
    "audio": null
  },
  "assets": [
    {
      "assetId": "sha256-a3...",
      "mimeType": "image/jpeg",
      "sizeBytes": 2451021,
      "width": 3840,
      "height": 2160
    }
  ],
  "activation": "AFTER_CURRENT_ITEM"
}
```

响应：

```json
{
  "deploymentId": "dep-01J...",
  "state": "UPLOADING",
  "missingAssets": ["sha256-a3..."],
  "presentAssets": [],
  "requiredBytes": 2451021,
  "expiresAt": "2026-09-05T10:00:00Z",
  "requestId": "req-01J..."
}
```

服务端验证清单结构、能力、大小上限和空间预算。相同 `Idempotency-Key` 与相同正文必须返回原任务；键相同但正文不同返回 `IDEMPOTENCY_CONFLICT`。

## 6. 上传素材

```http
PUT /v1/deployments/{deploymentId}/assets/{assetId}
Content-Type: application/octet-stream
Content-Length: 2451021
X-Asset-Mime: image/jpeg
X-Content-SHA256: a3...
```

成功：

```json
{
  "assetId": "sha256-a3...",
  "state": "VERIFIED",
  "receivedBytes": 2451021,
  "requestId": "req-01J..."
}
```

约束：

- 服务端边读取边写入 `.part`，不能缓存完整请求体。
- 实际字节数、请求哈希和路径中的素材 ID 三者必须一致。
- 服务端应对图片做最小解码探测，拒绝伪造 MIME 或无法解码的内容。
- 重复上传已验证素材返回 200 和同一结果。
- 首版失败后从文件头重传；分块和 Range 恢复留作协议扩展。

## 7. 查询与提交

查询任务：

```http
GET /v1/deployments/{deploymentId}
```

```json
{
  "deploymentId": "dep-01J...",
  "state": "UPLOADING",
  "assets": {
    "total": 20,
    "verified": 12,
    "receivedBytes": 25100120,
    "totalBytes": 41400220
  },
  "missingAssets": ["sha256-b4..."],
  "error": null,
  "requestId": "req-01J..."
}
```

提交：

```http
POST /v1/deployments/{deploymentId}/commit
Idempotency-Key: <稳定键>
```

```json
{
  "state": "COMMITTED",
  "playlistId": "01J...",
  "revision": 3,
  "activationState": "PENDING_SAFE_POINT",
  "requestId": "req-01J..."
}
```

取消未提交任务：

```http
DELETE /v1/deployments/{deploymentId}
```

取消是幂等的。已提交任务返回 `DEPLOYMENT_ALREADY_COMMITTED`，不能通过取消接口回滚当前清单。

## 8. 发布状态机

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> UPLOADING
    UPLOADING --> READY: 全部素材已验证
    UPLOADING --> FAILED: 不可恢复错误
    UPLOADING --> CANCELLED: 用户取消或过期
    READY --> COMMITTING: commit
    COMMITTING --> COMMITTED: 原子提交成功
    COMMITTING --> FAILED: 提交失败
    COMMITTED --> [*]
    FAILED --> [*]
    CANCELLED --> [*]
```

网络断开不会自动把任务变为 `FAILED`。未过期任务保持 `UPLOADING`，控制端重连后查询缺失素材并继续。

## 9. 播放控制

获取状态：

```http
GET /v1/playback
```

```json
{
  "state": "PLAYING",
  "playlistId": "01J...",
  "revision": 3,
  "itemIndex": 7,
  "itemId": "01J...",
  "positionMs": 3120,
  "lastError": null,
  "requestId": "req-01J..."
}
```

发送命令：

```http
POST /v1/playback/commands
Idempotency-Key: <稳定键>
```

```json
{
  "command": "NEXT",
  "expectedPlaylistId": "01J..."
}
```

`command` 首版支持 `PLAY`、`PAUSE`、`NEXT`、`PREVIOUS`、`RESTART`。`expectedPlaylistId` 防止控制端对已被另一控制器替换的清单执行误操作。

控制端可每 3–5 秒轮询所选 TV 状态；播放页不可见时停止高频轮询。后续如需实时反馈，可增加 Server-Sent Events 或 WebSocket，保留轮询作为旧设备兜底。

## 10. 通用错误格式

HTTP 状态码表达大类，正文提供稳定业务码：

```json
{
  "requestId": "req-01J...",
  "error": {
    "code": "INSUFFICIENT_STORAGE",
    "message": "可用空间不足",
    "retryable": false,
    "details": {
      "requiredBytes": 524288000,
      "availableBytes": 104857600
    }
  }
}
```

| HTTP | 错误码 | 是否可重试 | 含义 |
| ---: | --- | --- | --- |
| 400 | `INVALID_REQUEST` | 否 | 字段、清单结构或参数非法 |
| 400 | `UNSUPPORTED_CAPABILITY` | 否 | 格式、效果或协议不受支持 |
| 401 | `AUTH_INVALID` | 否 | 密钥或签名无效 |
| 401 | `REQUEST_REPLAYED` | 是，生成新签名 | 计数器或随机数已使用 |
| 403 | `PAIRING_DISABLED` | 否 | TV 未开放配对 |
| 403 | `PAIRING_CODE_INVALID` | 是 | 配对码错误并消耗一次尝试 |
| 408 | `PAIRING_CODE_EXPIRED` | 是 | 配对码过期 |
| 429 | `PAIRING_LOCKED` | 是，等待 `Retry-After` | 错误尝试过多，配对暂时锁定 |
| 404 | `RESOURCE_NOT_FOUND` | 否 | 发布任务或资源不存在 |
| 409 | `IDEMPOTENCY_CONFLICT` | 否 | 同一幂等键对应不同请求 |
| 409 | `DEPLOYMENT_NOT_READY` | 是 | 仍有缺失素材 |
| 409 | `DEPLOYMENT_ALREADY_COMMITTED` | 否 | 任务已经提交 |
| 409 | `PLAYLIST_CHANGED` | 否 | 当前清单与控制命令预期不一致 |
| 413 | `PAYLOAD_TOO_LARGE` | 否 | 请求正文超过接口限制 |
| 413 | `ASSET_TOO_LARGE` | 否 | 单文件超过能力上限 |
| 422 | `ASSET_NOT_DECLARED` | 否 | 上传素材未在任务创建时声明 |
| 422 | `HASH_MISMATCH` | 是 | 内容哈希不一致 |
| 422 | `IMAGE_DECODE_FAILED` | 否 | TV 无法解码图片 |
| 507 | `INSUFFICIENT_STORAGE` | 条件性 | TV 空间不足 |
| 503 | `DEVICE_BUSY` | 是 | TV 正在执行互斥提交或维护 |
| 500 | `INTERNAL_ERROR` | 是 | 未分类的 TV 内部错误 |

可执行合同位于 `contracts/openapi.yaml`、`contracts/schemas/` 和 `contracts/error-codes.yaml`。若本文示例与机器可读合同出现差异，必须先按产品需求和本协议语义修正合同与本文，再修改双端代码。

## 11. 超时建议

| 操作 | 连接超时 | 读取/处理超时 |
| --- | ---: | ---: |
| hello / device / playback | 3 秒 | 5 秒 |
| pair | 3 秒 | 10 秒 |
| 创建任务 / commit | 5 秒 | 30 秒 |
| 素材上传 | 5 秒 | 按进度动态，至少 60 秒 |

上传超时应基于“持续一段时间无字节进展”，不能把大文件固定限制为很短的总耗时。

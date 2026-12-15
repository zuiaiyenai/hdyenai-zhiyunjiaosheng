# 陪练接口

公开路径基于 Nginx。业务请求携带 `Authorization: Bearer <access-token>`。登录和刷新使用项目已有服务；浏览器通过同源 fetch 发送刷新 Cookie。controller 同时支持去掉 /api 的路径。所有会话操作从 JWT 获取 userId。

| 方法与路径 | 请求 | 响应 |
| --- | --- | --- |
| POST /api/coach/sessions | {"scenarioCode":"travel"} | sessionId、scenarioCode、scenarioName、status、currentTurn、startedAt 等 |
| GET /api/coach/sessions | 无 | 本人的会话数组，按开始时间倒序 |
| GET /api/coach/sessions/{id} | 无 | 会话字段、generating、messages、reportStatus |
| POST /api/coach/sessions/{id}/turns | clientMessageId 为 UUID，content 为 1–2000 字符，可选 retry | text/event-stream |
| POST /api/coach/sessions/{id}/finish | 无 | 当前报告状态，重复结束返回同一份报告 |
| GET /api/coach/sessions/{id}/report | 无 | status、reportJson、errorMessage |
| POST /api/coach/sessions/{id}/report/retry | 无 | 已失败报告重新入队后的状态 |

四个场景码是 greeting、shopping、travel 和 english_intro。场景列表沿用 /api/speaking_practice/dialogue/scenarios。旧 start、continue 路径仍可使用。

### SSE 示例

```text
event:message_started
data:{"clientMessageId":"b405cb6b-89d2-411e-98f1-5eb45e4a07f4","turnNo":1,"status":"GENERATING"}

event:token
data:{"text":"Hello!"}

event:message_completed
data:{"content":"Hello!"}

```

上例展示格式。失败以 error 事件携带 code，例如 model_rate_limited。重复提交已完成请求会回放 message_started 和 message_completed。重复提交处理中请求只给当前状态，随后 GET 详情轮询。显式重试使用原 ID、原正文和 retry=true，仅限活动会话的最近失败轮。同 ID 不同正文、另一个生成中的请求、生成期间结束会话返回 409。

消息含 messageId、clientMessageId、turnNo、role、content、status。刷新后稳定数据由 GET 提供；SSE 片段没有事件偏移。报告状态为 NOT_REQUESTED、PENDING、PROCESSING、COMPLETED、FAILED。完成时 reportJson 包含 scenarioCompletion、summary、strengths、corrections、nextGoals。corrections 的原句、改写和原因分别为 original、revised、explanation，另含 messageId 和 type。

### 内部 HTTP

Java 调 FastAPI 的 POST /internal/turns 和 /internal/reports 需要服务 Bearer。流式对话按行返回 JSON；报告返回结构化 JSON。Python 调 Java 的 POST /internal/coach/search 还须携带由 Java 为当前轮签发的 X-Coach-Scope。参数为 session_id、keyword、limit，数量上限 5，关键词最多 80 字；turn:1 精确查第一轮。结果项只有 messageId、turnNo、content。授权必须匹配数据库中尚未过期的同一会话，普通用户 JWT 无法替代服务身份。

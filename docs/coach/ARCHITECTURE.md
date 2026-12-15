# 口语陪练架构

```mermaid
flowchart LR
  U[Vue 原情景对话工作台] -->|JWT /api/coach| N[Nginx]
  N -->|去除 /api 前缀| J[Spring Boot]
  J -->|事务、行锁、租约| D[(MySQL)]
  J -->|HTTP 内部身份和本轮授权| A[FastAPI 与 LangGraph]
  A -->|工具选择、流式回复、中文报告| K[Kimi]
  A -->|search_session_turns| J
  J -->|SSE| N
  N -->|fetch ReadableStream| U
  D -->|扫描 Outbox| P[Java 发布器]
  P -->|persistent / mandatory / confirm| Q[VMware Ubuntu 内的 RabbitMQ]
  Q -->|手动 ACK| C[Java 报告消费者]
  C --> A
  C -->|验证原句并保存| D
  Q -->|最终拒绝| X[死信队列]
```

Java 使用认证拦截器写入的 CurrentUser；会话归属、消息 ID、轮次、复盘数据都由 Java 决定。Python 仅持有模型和 Java 内部工具的 HTTP 客户端。对话同步返回给当前学生，耗时复盘走独立队列。

### 一轮对话

Java 先锁 coach_session，再查 clientMessageId。新请求一次性写入学生原句与生成中的 AI 消息，提交后才调用 Agent。重复提交读取已存在的状态。Java 工作者接收 Python 的 NDJSON，把文本片段封装为 SSE；数据库接受终态后才通知浏览器完成。页面离开会终止浏览器订阅，后台工作者仍可保存结果。

LangGraph 的 intent、retrieve、respond 三个节点分别判断回忆意图与语言、选择并执行只读工具、生成回复。普通交谈最多提供最近六个完整轮次。回忆请求从 Java 检索原句；回答生成只收到本轮请求和工具证据。当前意图分类器使用中英文短语规则，新增说法应配回归用例。

### 结束和复盘

结束事务内关闭会话、建立唯一报告记录、写入唯一事件 ID。投递使用独立数据库租约；未确认时会重投。消费者比对消息 ID 与事件内容以及数据库事件、已结束会话和报告归属，领取任务后调用模型，长对话按六轮分段。每次落库按当前领取标识进行条件更新。过期任务重新进入待处理队列。模型返回的每个纠错引用都要重新查学生原话。

### 验证边界

2026-12-09 已通过 Nginx 浏览器、Kimi、VMware RabbitMQ、MySQL 的自动复盘闭环。宿主 Java 经本地 SSH 转发连接来宾回环 AMQP 端口。故障演练结果见 [TEST_REPORT.md](TEST_REPORT.md)。

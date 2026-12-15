# 请求、消息与媒体的数据流
```mermaid
flowchart LR
 Vue[Vue 3 对话与课件工作台] -->|HTTP / SSE / WS| N[Nginx]
 N -->|反代| J[Spring Boot 业务入口]
 N -->|静态资源| V[vs/dist]
 J -->|MyBatis / JDBC| M[(MySQL 8.4)]
 J --> R[(Redis)]
 J -->|内部 NDJSON 流| P[FastAPI]
 P --> G[LangGraph]
 G -->|流与工具参数| K[Kimi]
 G -->|服务身份及本轮 scope 只读查询| J
 J -->|结束会话同一事务| O[(MySQL Outbox)]
 O --> Pub[Java 定时发布器]
 Pub -->|mandatory / confirm| Q[RabbitMQ 专用 VMware]
 Q --> C[Java 消费者]
 C -->|HTTP JSON| P
 P -->|报告推理| K
 C -->|校验引文并提交| M
 Q --> DL[死信队列]
 J --> T[数据库媒体任务 Worker]
 T --> F[FFmpeg / 文件与对象存储]
 T --> S[FunASR / GPT-SoVITS]
 T -->|课件讲稿| K
 J -->|实时音频| A[阿里云 NLS]
```
**交互路径。** Vue 用 Bearer 发 POST；Java 在短事务内创建双消息并租用轮次，事务结束后才调用模型。普通练习只给最近六个完整轮次。回忆分支让 Kimi 生成结构化工具参数，Java 用当前有效 attempt 限定查询会话。Python 逐行输出事件，Java 回写完整结果后发送完成事件。断线时前端按当前用户和会话查库，缺少偏移重播能力。
**异步路径。** finish 在一笔 MySQL 事务中写入结束状态、报告占位和事件。发布器领取有时限的投递权，检查 confirm 及 return。消费者检查 eventId、报告状态和领取标识，再分页读取练习、调用模型、验证引文、更新状态并手动确认。重投可到达多次；失去租约的工作者无法写回。常驻队列位于一台虚拟机，部署容量与高可用需单独验证。
**媒体路径。** 较长的音视频工作由 async_task 管理，返回 taskId；文件通过对象键关联归属。WebSocket 首帧验 JWT，通过后进入云端识别。语音合成、批量 ASR、流式云识别有不同依赖，应分别探活。
**审查结论。** Controller 输入 DTO 有校验，但 CoachController 还负责工作线程、NDJSON 消费和 SSE 转发；CoachSessions 直接用 JdbcTemplate 和 Map 投影。针对当前规模接口短且可追溯，重构价值应由测试或需求驱动。Python 图负责流转，真实状态在 MySQL；单进程重启不会凭图内存重建会话。Java 日志含事件或任务标识，本次未证实端到端 Trace ID。

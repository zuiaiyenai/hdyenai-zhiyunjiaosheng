# 数据与迁移

新增迁移为 src/main/resources/db/migration/V16__coach_sessions.sql。四张表均为 InnoDB 与 utf8mb4。user_id 关联原用户主键，沿用原有整数类型，面向客户端的会话、消息、事件标识使用 UUID。

| 表 | 约束和索引 | 持久化用途 |
| --- | --- | --- |
| coach_session | 主键 id，(id,user_id) 唯一键，(user_id,started_at,id) 列表索引 | 每会话一行，记录 current_turn、active_attempt、lease_until 和结束时间 |
| coach_message | 唯一键 (session_id,client_message_id,role) 与 (session_id,turn_no,role)，复合外键连接会话及用户 | 每轮同时建立 USER 和 ASSISTANT 两行，原话保留，失败 AI 回复为空 |
| coach_report | session_id 唯一，复合外键校验会话归属 | 报告 JSON、重试次数、错误、claim_id 和租约，最终原子更新 |
| coach_outbox | event_id 唯一，(status,next_retry_at,id) 和 (aggregate_id,event_type) 索引 | 报告事件、持久化 JSON、投递状态、重试时间、确认时间 |

会话锁串行化分配轮次、恢复和结束。Java 进程在一轮中断后，读取或继续会话时识别过期的 100 秒租约，释放占用并标记失败。旧 attempt 即使迟到也无法更改新结果。对生成轮次的 TTL 和报告租约分别管理，发布租约为 30 秒，报告领取租约为 100 秒。

### 本机迁移记录

2026-12-08 实际验证的目标为 127.0.0.1:3309/zhiyunjiaos，MySQL 8.4.13。已有库从 V15 开始，V1 为历史 BASELINE。空库从现有工作树迁移目录建立到 V16。升级已有库前执行一致性备份，在副本跑同版本 Flyway migrate 与 validate，再用项目账号升级原库。迁移前后比对历史版本、类型、校验和及 25 张原业务表行数。未对旧表做 DDL 或清理。

已有工作区的 V13 与提交快照有差异，应保留和该数据库历史校验和匹配的文件。当前 Flyway 打印最新测试版本为 MySQL 8.1 的兼容提示。本机测试覆盖 8.4.13。具体备份名在 [PHASE2_SESSIONS.md](PHASE2_SESSIONS.md)。备份包含业务数据，存放在项目外的受保护目录。

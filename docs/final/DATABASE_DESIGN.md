# 业务数据与事务
本机 127.0.0.1:3309/zhiyunjiaos，MySQL 8.4.13。存量库将 V1 记作 BASELINE，后续到 V16 成功；全新验证库执行 V1 到 V16。表定义应结合迁移序列阅读。[迁移目录](../../src/main/resources/db/migration)
|表|定位与访问路径|一致性约束|
|---|---|---|
|user|整数 user_id；用户名唯一，后续迁移引入 role、status 和手机登录|注册遇到重复键转业务错误；资源归属用认证主体|
|refresh_token|token_id 主键、token_hash 唯一、user_id 和 expires_at 索引，V14 加 family_id、revoked_at 联合索引|refresh 按哈希锁行，消费、替换、撤销同事务；检测重放撤销令牌族|
|coach_session|UUID，场景、当前轮、状态和开始/结束时间；(user_id,started_at,id) 服务历史列表|属主外键、(id,user_id) 唯一供复合外键引用；active_attempt 与 lease_until 保护生成权|
|coach_message|一轮 USER 与 ASSISTANT 各一行，主键用于复盘引用，存正文、生成状态和时间|(session_id,client_message_id,role) 和 (session_id,turn_no,role) 各自唯一；(session_id,user_id) 外键防归属错配|
|coach_report|session_id 唯一，JSON 保存最终中文复盘；记录状态、错误、重试次数与领取租约|领取、续租和完成均受 claim 约束；最终只有一份|
|coach_outbox|自增 id；event_id 唯一；aggregate_id 关联会话；JSON 载荷和投递时间持久化|(status,next_retry_at,id) 定位可发布记录；(aggregate_id,event_type) 服务重排，领取和确认用 claim_id|
|async_task|task_id 主键，owner、去重键、worker、attempts、heartbeat、available_at 和状态|按用户读取；活动任务去重，条件 UPDATE 领取；超时扫描和恢复|
|async_task_user_slot / async_task_admission_lock|前者按用户槽编号唯一并约束 task_id，后者是全局准入锁行|同一事务中检查容量、入队、占槽；全局锁也是增长瓶颈|
|courseware_project / stored_object_metadata|课件状态、版本和文件对象元数据|编辑校验版本；下载前同时校验属主和对象键|
旧 dialogue 表和 Redis 旧会话逻辑与新 coach 表并存。结束练习时会话、报告与事件共同提交；模型网络调用发生在领取事务外。代码查询最近六对已完成消息，失败回复不会进入下轮上下文。发布 SENT 与业务报告 COMPLETED 含义不同。
## 验收查询
```sql
SELECT version,type,success FROM flyway_schema_history ORDER BY installed_rank;
SELECT status,COUNT(*) FROM coach_report GROUP BY status;
SELECT status,COUNT(*) FROM coach_outbox GROUP BY status;
```
请在本人的测试库检查引用。verify_nginx.py 的 JSON_TABLE 校验将 messageId、会话、用户、USER 角色和 BINARY 原文同时关联。Flyway 校验和不一致时先比对已执行版本、备份及发布来源，V13 在当前工作树有既存差异。

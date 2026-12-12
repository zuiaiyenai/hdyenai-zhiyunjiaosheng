# 核心回归记录

2026-12-09，Windows，main 工作树 8cdb918 加未提交代码。测试通过独立数据集和项目 Nginx 配置进行。常驻 8080 另做了页面与匿名鉴权冒烟。隔离 Edge 不共享个人 Chrome 登录态。

## 自动套件与专项的计数

|批次|总数|通过|失败或错误|跳过|判据|
|---|---:|---:|---:|---:|---|
|Maven 默认回归|202|182|0|20|68 份 Surefire 套件 XML；mvn -o -q package 成功|
|Vue node:test|28|28|0|0|TAP 最终统计；另行 Vite 构建成功|
|Python Agent unittest|5|5|0|0|四场景、服务身份、意图/语言、历史输入、工具限制；pip check 成功|
|MySQL 九轮历史专项|1|1|0|0|另启 CoachHistoryIntegrationTest；九轮中排除失败轮，首轮可找回，越权和过期授权均被拒|

合计默认批次 235 项，215 通过、0 失败、20 条件跳过。九轮专项是其中一个原先跳过的测试另行执行，不作为第 236 个独立用例。默认跳过含真实 MySQL、Redis、云 NLS/OSS、显式清理和媒体内存专项。首次复制源码运行遗漏部署配置、前端和性能脚本，产生 9 个 NoSuchFile 错误；补齐隔离副本后完整复跑得到上表结果。浏览器 E2E 所用 JAR 与本轮新编译包的 258 项 BOOT-INF/classes 文件逐个摘要相同，两个 Vue 构建的带内容指纹资源名一致。

## 实机业务检查

以下按 **16 个业务检查组** 计，15 通过、1 失败、0 跳过。此计数独立于测试框架的用例数。

|组|结果|本轮证据|
|---|---|---|
|1 注册、密码登录和刷新|通过|隔离 Nginx、随机账户、refresh Cookie 换得新访问令牌|
|2 RBAC 与归属|通过|普通用户访问管理接口 403；跨用户读取陪练详情被拒|
|3 音色上传下载|通过|随机用户上传私有 WAV，授权下载逐字节一致，另一用户不可读；文件安全负例另有 Maven 测试|
|4 GPT-SoVITS|通过|本地模型真实推理；另经 Nginx → Java /voice/synthesize 得到 386604 字节 WAV，193280 帧|
|5 FFmpeg 与本地 ASR|通过|仓库 5 秒视频转 16 kHz 单声道；FunASR 返回 40 字符；经 Java 上传的 ASR 任务完成，下载 197 字节 JSON。本样本无分句时间戳|
|6 PPT 提取与 Kimi 讲稿|通过|生成一页标题 Planning a railway trip 的测试 PPTX，提交 /courseware/summary；返回 4643 字节中文讲稿，讲稿含该标题|
|7 异步任务与历史|通过|提交返回 taskId，轮询 SUCCESS，按归属下载结果并读取本人任务列表|
|8 备份恢复|通过|仅对本轮合成业务库 mysqldump 后导入全新隔离库；16 个表名和逐表行数一致。29703 字节，SHA-256 为 294aeec59a52e9d6043ecdd983f7fe1e538406432eba224ce7afe70a33b64e33。正式库灾备切换另验|
|9 NLS 云端实时识别|失败|真实 Nginx WebSocket 匿名首帧被拒；有效登录后曾收到 ready。16 kHz 单声道系统合成中文送入云识别，两次 ALIYUN_ASR_ERROR，复查供应商状态 FREE_TRIAL_EXPIRED，无 final。账号能力待恢复|
|10 浏览器四轮 Kimi|通过|密码登录、四场景、旅游咨询，四个 SSE 响应，第二轮回复包含 “one afternoon, starting from near the station”|
|11 刷新与回忆|通过|前三轮后刷新恢复六条；第四轮工具日志包含 MySQL 中首句的 messageId，AI 引用完整首句|
|12 并发与幂等|通过|同 ID 并发返回 GENERATING，新 ID 同时提交 409；完成后回放两种终态事件，同 ID 不同正文 409，最终仅两行消息|
|13 自动中文复盘|通过|结束后由真实 RabbitMQ 触发；中途一次校验异常、一次模型限流，后完成；刷新后显示纠错与下次目标|
|14 无路由与离线补偿|通过|在专用 VM 的第二套 broker 上分别制造无队列、暂停；当时未标 SENT，恢复后完成|
|15 重复消息与消费者恢复|通过|同一 eventId 再投递，ACK 计数增长，报告哈希与更新时间一致；已领取时终止测试 Java，重启后完成一份|
|16 有界重试与死信|通过|停止测试 Agent 后恢复，报告能重试成功；持续故障后 FAILED、retry_count=3，并在真实 .dead 队列见待取消息|

## 一笔可复查的练习

隔离库 tts_coach_verify_3d3dde636a7d，sessionId 为 96af0a0e-5bf0-4cf4-a414-8b1163af002d，FINISHED，四轮。Outbox eventId 为 8099a855-f337-11f1-9ff5-745d220ef488，SENT，有 published_at。唯一报告 COMPLETED，retry_count=2。JSON_TABLE 展开后 **1/1** 条纠错同时匹配 messageId、sessionId、userId、USER 角色和 BINARY 完整原文。

|学生消息 ID|原句|本轮 Kimi 改写|
|---|---|---|
|5365c58e-f337-11f1-9ff5-745d220ef488|Yesterday I go to the station and buyed some local food.|Yesterday I went to the station and bought some local food.|

上一轮记录有两条纠错，属于另一份生成结果。可靠性故障演练用已准备好的合成轮次以隔离投递变量；真正多轮的是浏览器样本。故障项目 fctts-coach-test-b1560dc923d7 已停止，卷及本轮随机测试库保留，测试数据库账号已锁。常驻队列未被暂停。

## Phase 3 质量检查与修复边界

- Java 短事务、所有权、输入 DTO、异常映射、生成租约和消费租约均有源码路径。Controller 同时负责转发流；服务层有 Map 投影。未证实端到端 Trace ID。敏感信息按配置键、异常类名、合成测试 ID 记证据。
- Agent State、提示词、路由、流消费、服务 Bearer、上下文和依赖在 coach.py、coach.toml 与 requirements.txt。固定直接依赖版本，传递依赖未完全锁定。回忆意图依赖规则，示例通过不等于全部改写问法都能命中。
- Vue 将 HTTP/SSE 放在 services，工作台管理选中会话、流片段、失败重试与复盘轮询。浏览器验证刷新恢复；精确 token 偏移重播未实现。
- **三个旧断言已在真实 V16 元数据上复现。** CoursewarePersistenceMySqlIntegrationTest:90、DatabaseCapacityMySqlIntegrationTest:75 和 PendingFileCleanupMySqlIntegrationTest:53 分别期望全表 11、11 和 12，实际均为 16。准备的补丁分别检查相关迁移 V11、V9、V12 的成功记录；三条查询均得到预期的 1，原业务断言保留。git apply --check 通过。按用户的文件覆盖及数据删除确认约束，补丁尚未写回三个既有测试，含 Flyway clean 的整组旧测试没有复跑。[可审阅补丁](phase3-mysql-test.patch)
- git diff --check 退出 0。本轮无业务源码改动，无历史迁移变更。DeepSeek bridge 报告缺少配置密钥，外部复核未执行。

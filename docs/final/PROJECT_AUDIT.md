# 智韵教声求职审计
2026-12-09，Windows 工作树 D:\code\fctts-main5，main，HEAD 8cdb918。状态针对表中具体断言。VERIFIED 表示该层级有直接证据，PARTIAL 表示部分环节有证据，UNVERIFIED 表示仍需验收。历史测试按其执行日期归档。
## 代码与部署基线
Git 显示 main 跟踪 origin/main，26 个已跟踪文件含修改。36a4ab4 为导入基线，7b95248 涉及数据库模式，343d69a 涉及旧对话和 ASR，2032b1d 涉及前端，360b5ba 涉及管理任务，8cdb918 涉及手机验证码。变更历史只能证明仓库演进。登录、导航、V13、运维脚本及部分测试有既存修改。coach_agent、Java coach 包、V16、VMware 脚本、Vue coach.js 和 docs/coach 位于当前工作树；pom、Vue 对话工作台和配置含叠加修改。未跟踪内容还含个人媒体。仅克隆当前 HEAD 无法还原演示。
## 能力逐项核实
|能力|状态|证据及覆盖范围|
|---|---|---|
|Spring Boot / MyBatis|VERIFIED|pom.xml、mapper/RefreshTokenMapper；同一后端还使用 JdbcTemplate|
|MySQL 持久化|VERIFIED|本机 3309 查询 8.4.13，zhiyunjiaos 含业务表|
|Flyway|VERIFIED|数据库元数据 V1 BASELINE，V2–V16 成功；历史 SQL 与库绑定|
|Redis|PARTIAL|6379 可连；RedisDialogueSessionStore 实现旧会话缓存；端口不能证明实际命中|
|FFmpeg|PARTIAL|VideoVoiceSwapServiceImpl 和历史 PHASE16_VIDEO_PIPELINE；待本轮运行|
|GPT-SoVITS|PARTIAL|TTSServiceImpl、launch.ps1；审计时 9880 离线|
|FunASR|PARTIAL|scripts/asr_server.py、ASRServiceImpl；审计时 9977 离线|
|Moonshot/Kimi|VERIFIED|MoonshotChatClient 及独立 coach_agent；上轮实测见 docs/coach/PHASE1_KIMI.md|
|阿里云 NLS|PARTIAL|StreamingAsrWebSocketHandler；本轮尚无云识别结果|
|异步任务|VERIFIED|AsyncTaskService、JdbcTaskRepository 和库内领取/容量表；历史任务测试|
|SSE / WebSocket|PARTIAL|教练流有历史真实浏览器证据；WS 首帧含用户鉴权，云端另验|
|JWT|VERIFIED|JwtAuthenticationInterceptor 和公开入口无令牌 401|
|RBAC|PARTIAL|AuthorizationInterceptor；细分角色行为见回归|
|Refresh Token|PARTIAL|AuthenticationService、MySqlRefreshTokenStore、V13/V14；与当前业务流分开验收|
|文件上传与路径安全|PARTIAL|ObjectStorageKeys、LocalObjectStorageService；还需授权和失败路径测试|
|Nginx 托管/转发|VERIFIED|8080 首页 200、代理 coach 匿名 401；deploy/nginx/conf/nginx-standalone.conf|
|备份恢复/生产资格|PARTIAL|docs/verification 历史资格报告有条件，执行版本不同；当前版未做整机恢复|
|Vue 对话工作台|VERIFIED|vs/src/components/dialogue/DialogueWorkspace.vue；历史浏览器测试|
|Spring 管理陪练|VERIFIED|CoachController / CoachSessions；用户身份来自 CurrentUser|
|FastAPI|VERIFIED|coach_agent/coach.py；8094 /health 为 200|
|LangGraph|VERIFIED|coach.py 的 graph_for 与 State，历史真实调用|
|真实多轮 Kimi / SSE|VERIFIED|2026-12-09 历史隔离浏览器四轮；本轮结果另记|
|MySQL 会话/消息及历史恢复|VERIFIED|V16 实表，CoachSessions.detail；历史浏览器刷新恢复六条|
|工具调用 / search_session_turns|VERIFIED|coach.py retrieve、CoachToolController.search；历史日志中首轮 ID 对库|
|消息幂等 / 并发|VERIFIED|begin 事务锁与复合唯一键；历史重复 ID、并行请求和归属测试|
|RabbitMQ 中文复盘|VERIFIED|历史自动消费；库内两条纠错经逐字核对。当前队列消费者数为 1|
|MySQL Outbox|VERIFIED|finish 同事务，nextDelivery 持久化领取；历史停 broker 后补发|
|Publisher Confirm / Mandatory|VERIFIED|CoachReportWorker.publish；历史真实无路由后未置 SENT|
|重复投递幂等 / 消费者恢复|VERIFIED|报告唯一键、claim 和租约；历史重投哈希未变、终止进程后恢复|
|DLQ|VERIFIED|常驻 classic 队列配默认交换机及 fctts.coach.report.dead；历史三次失败进入 DLQ|
|独立 VMware|VERIFIED|FcttsCoachRabbit 历史实机部署；当前管理 API 显示 RabbitMQ 4.2.9、vhost coach、5678/15678|
|SSE token 偏移重放|NOT_IMPLEMENTED|前端按最终消息恢复；无持久化 token 序号|
|整机重启恢复、全链路 Trace ID|UNVERIFIED|当前未重启；Java 源码常见 MDC/traceId 检索无命中|
## 风险和依据
- **DEFECTIVE，测试版本耦合。** CoursewarePersistenceMySqlIntegrationTest 和 DatabaseCapacityMySqlIntegrationTest 对全表成功迁移数期望 11；PendingFileCleanupMySqlIntegrationTest 期望 12。源码已到 V16。默认跳过这些环境测试，需用独立库验证并检查其余断言。
- **DEFECTIVE，历史文档路径。** docs/interview/ARCHITECTURE.md 的 UserController 引用已过时。当前认证入口是 AuthenticationController。frontend/ 与 vs/ 并存，Nginx 实际服务 vs 的构建。旧 dialogue 接口仍兼容；不能仅按重复路径删除代码。未做全仓不可达代码证明。
- Nginx 的 /api/ 会去一层前缀；任务服务自身映射 /api/tasks，前端基址与服务路径组合后外部为 /api/api/tasks；教练与登录均有兼容别名。不同环境的 base URL 要一起核对。
- 身份与权限分层，JWT 属主、工具服务身份及单轮 scope 各有校验。历史测试覆盖跨账号；未对所有原有接口逐项做负向测试。
- 受忽略的 config/.env.coach 与 config/application-local.yml 在本机存在；工作树可提交文本的常见密钥模式扫描未命中。旧面试架构记录提过 OSS 凭据暴露，轮换状态未知。不能据此断言提交历史无秘密。
- Java 仍有开发端口默认值，vm_broker 和脚本含本机路径；正式机和新电脑需显式配置。单 VM、单 broker 有单点恢复时间。确认后、写 SENT 前中断可能重复，消费者依赖数据库幂等。
- 服务启动依据见 launch.ps1、scripts/start-infra.ps1、scripts/start-web.ps1、coach_agent/run_local.py 和 vm_broker.py。停止前确认 PID、实例和影响范围，stop-web / stop-infra 会改变运行状态。审计阶段仅查询。
## 历史证据索引
docs/coach/PHASE1_KIMI、PHASE2_SESSIONS、PHASE3_BROWSER、PHASE4_REPORTS 和 TEST_REPORT 涵盖 12 月工作树。docs/verification 中 Phase 8–11 与最终发布门禁为 9 月记录（含 CONDITIONAL GO 与 LEGACY SOURCE NOT RECOVERED）。docs/performance 含负载、soak、多实例、OSS、媒体、登录、故障注入与 FunASR；docs/scalability 含容量模型与最终报告。历史容量数字不外推到当前 Kimi 服务。当前 Vue 构建、回归数量、实机语音及可展示范围见本目录后续实测报告。

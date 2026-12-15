# Java + AI 项目面试讲解

**90 秒开场。** 平台原先提供课件、语音和固定情景对话。当前工作树将情景对话升级为可恢复的多轮陪练。学生补充时间、地点后，模型结合前文追问；要求改写第一句话时，系统取回真实历史。结束练习后异步生成中文复盘，并把纠错对到数据库里的原句。个人负责范围按实际参与记录说明。

|主问题|业务顺序与取舍|源码入口|
|---|---|---|
|Java 与 Python 为何分工|JWT、归属、并发和写入留在 Java，Python 管模型、提示与工具；独立迭代带来 HTTP 边界与部署成本|CoachController.generate、coach.py lifespan|
|为何用 LangGraph|意图、检索、回复三个阶段有真实条件分支，可以单独测普通练习和回忆|coach.py graph_for、intent|
|谁管理上下文|Java 只取最近六对完整消息；显式回忆走只读工具，失败回复不进入有效历史|CoachSessions.history/search|
|工具是谁调用的|模型返回工具名和参数，Python 验结构及会话，再传服务身份和当前轮 scope，Java 执行查询|coach.py retrieve、CoachToolController|
|SSE 怎样完成和恢复|模型 delta → Python NDJSON → Java SSE → fetch 读取；落库后才发完成事件，刷新查详情|CoachController.generate、coach.js readEvents|
|如何区分重试与并发|同 ID 回放或查状态，不同 ID 争会话锁。attempt 阻止过期线程写回|CoachSessions.begin/settle|
|Outbox 处理哪个窗口|finish 在同一事务写结束、报告占位和待发布记录；提交后可以补投，仍可能重投|CoachSessions.finish、CoachReportJobs.nextDelivery|
|如何保证消息可靠性|持久消息与队列、关联 confirm、mandatory return、持久状态、手动 ACK 和幂等领取共同工作。单 VM 故障仍有恢复时间|CoachBrokerConfig、CoachReportWorker|
|失败如何恢复|投递计数与生成预算分开；claim 过期可回收，三次生成失败进 DLQ；显式重试复用同一报告|CoachReportJobs.failed/recoverExpired|
|如何核实纠错|Java 每六轮分段，Python 验 JSON；Java 按 ID、session、角色和完整原句核对，验收独立 SQL 比对|CoachReviewGenerator.generate、verify_nginx.py|
|媒体任务体现什么|一次 ASR 请求串起 multipart、准入、领取、对象存储、任务状态和授权下载|MediaTaskService、JdbcTaskRepository、TaskController|

被问及性能时说明日期、负载、输入与判据。四轮样本验证了业务闭环；回答质量、生产 QPS 与整机恢复需要各自的证据。下一轮追问见 [54 道源码题](INTERVIEW_QUESTIONS.md)。

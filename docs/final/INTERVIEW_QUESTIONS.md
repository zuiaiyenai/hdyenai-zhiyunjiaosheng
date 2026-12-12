# 项目面试题与源码索引

每题先用一句话作答，再围绕实现位置解释依据和取舍。行号对应本轮工作树。

## Java 后端

### 1. 启动类只有几行，数据库连接池从哪来？

**简答**　从 starter、配置条件、运行时连接三个层面验证。

**原理**　Spring Boot 按类路径、已有 Bean 与配置条件装配组件；启动类负责扫描和启动容器。

**项目回答**　pom 引入 JDBC/Flyway，dev 提供数据源；库里实际有迁移历史，启动日志可查 Flyway。

[源码 src/main/java/com/a09/tts/TtsApplication.java 第 6 行](../../src/main/java/com/a09/tts/TtsApplication.java#L6)

### 2. 如何让没有 broker 的环境仍可运行？

**简答**　先落事件，开关控制后台投递。

**原理**　配置类的条件决定其中 Bean 是否注册，启动期依赖图随配置变化。

**项目回答**　报告开关启用后才声明队列；关闭时 finish 仍写事件，待恢复发布。

[源码 src/main/java/com/a09/tts/coach/CoachBrokerConfig.java 第 17 行](../../src/main/java/com/a09/tts/coach/CoachBrokerConfig.java#L17)

### 3. 谁负责线程池生命周期？

**简答**　正常退出释放线程，非正常退出依赖租约。

**原理**　容器销毁单例时调用 PreDestroy；进程崩溃时回调未必执行。

**项目回答**　shutdownNow 停止生成线程；已领取的轮次还有数据库租约兜底。

[源码 src/main/java/com/a09/tts/coach/CoachController.java 第 127 行](../../src/main/java/com/a09/tts/coach/CoachController.java#L127)

### 4. 为什么事务放在 finish 服务方法？

**简答**　一次提交同时表达业务终态与投递意图。

**原理**　通过 Spring 代理开启事务，三个业务写入一起提交或回滚。

**项目回答**　关闭 session、插入 report、插入 outbox 都使用同一数据源。

[源码 src/main/java/com/a09/tts/coach/CoachSessions.java 第 153 行](../../src/main/java/com/a09/tts/coach/CoachSessions.java#L153)

### 5. 历史列表为什么用三列索引？

**简答**　把本人范围和稳定排序放在一条索引。

**原理**　B 树可利用等值首列和后续排序列；相同时间还需稳定次序。

**项目回答**　list 按 user_id 过滤、按 started_at 和 id 倒序。是否消除排序可用 EXPLAIN 核对。

[源码 src/main/resources/db/migration/V16__coach_sessions.sql 第 15 行](../../src/main/resources/db/migration/V16__coach_sessions.sql#L15)

### 6. MVCC 能阻止两人同时读出相同轮号吗？

**简答**　MVCC 服务读一致性，分配轮次另用行锁。

**原理**　快照读允许读到相同版本，分配序号需要当前读或原子更新。

**项目回答**　锁住会话父行再检查 current_turn 和 active_attempt。

[源码 src/main/java/com/a09/tts/coach/CoachSessions.java 第 49 行](../../src/main/java/com/a09/tts/coach/CoachSessions.java#L49)

### 7. Redis 为什么适合旧对话进度？

**简答**　临时进度和可恢复消息采用不同存储。

**原理**　哈希容纳场景和轮数，TTL 回收短期数据，脚本在 Redis 内原子推进。

**项目回答**　advance 把用户名传给脚本检查归属；新陪练的权威消息保存在 MySQL。

[源码 src/main/java/com/a09/tts/service/impl/RedisDialogueSessionStore.java 第 45 行](../../src/main/java/com/a09/tts/service/impl/RedisDialogueSessionStore.java#L45)

### 8. 怎么确认请求中的 userId 可信？

**简答**　所有权条件的值来自认证主体。

**原理**　先校验签名、有效期和令牌用途，再建立请求主体。

**项目回答**　拦截器设置用户上下文；CoachController.owner 取 CurrentUser，客户端只传场景或消息。

[源码 src/main/java/com/a09/tts/config/JwtAuthenticationInterceptor.java 第 31 行](../../src/main/java/com/a09/tts/config/JwtAuthenticationInterceptor.java#L31)

### 9. 已登录为什么仍可能 403？

**简答**　角色授权后，资源查询仍要校验属主。

**原理**　认证识别人，授权决定该主体能否执行受限操作。

**项目回答**　拦截器查方法或类的 RequireRole；普通学生访问 admin/auth/me 被拒。

[源码 src/main/java/com/a09/tts/config/AuthorizationInterceptor.java 第 26 行](../../src/main/java/com/a09/tts/config/AuthorizationInterceptor.java#L26)

### 10. 两个并行刷新请求怎样处理？

**简答**　后端轮换和重放检测，前端合并刷新。

**原理**　锁住刷新凭据、消费旧值并记录替换关系，重复使用已替换凭据是重放信号。

**项目回答**　refresh 遇到重放撤销令牌族，noRollbackFor 保留该撤销；前端使用 single-flight。

[源码 src/main/java/com/a09/tts/auth/AuthenticationService.java 第 120 行](../../src/main/java/com/a09/tts/auth/AuthenticationService.java#L120)

### 11. 为什么不能先在内存数任务再入队？

**简答**　共享数据库协调准入，代价是锁竞争。

**原理**　多进程分别统计会竞态；准入和插入需要同一临界区。

**项目回答**　锁 admission 行，检查全局队列，写任务并预留用户槽；占槽失败回滚。

[源码 src/main/java/com/a09/tts/task/JdbcTaskRepository.java 第 44 行](../../src/main/java/com/a09/tts/task/JdbcTaskRepository.java#L44)

### 12. 客户端重试如何保证同一条学生消息？

**简答**　同编号同正文复用，冲突返回 409。

**原理**　业务键识别同一次意图；相同键但正文不同必须拒绝。

**项目回答**　begin 在锁内查旧消息，完成时回放，生成中返状态；唯一索引兜底。

[源码 src/main/java/com/a09/tts/coach/CoachSessions.java 第 75 行](../../src/main/java/com/a09/tts/coach/CoachSessions.java#L75)


## 分布式系统

### 13. 两个发布器怎样取不同事件？

**简答**　短事务争抢投递权。

**原理**　锁定读加 SKIP LOCKED 允许跳过其他事务已占用的行。

**项目回答**　领取到期 PENDING 或 PUBLISHING，设 claim、30 秒领取期限；随后释放数据库锁。

[源码 src/main/java/com/a09/tts/coach/CoachReportJobs.java 第 20 行](../../src/main/java/com/a09/tts/coach/CoachReportJobs.java#L20)

### 14. Publisher Confirm 证明什么？

**简答**　投递成功和业务成功分开计量。

**原理**　broker 确认接收发布，不能说明消费者已处理。

**项目回答**　等待关联确认，再对领取的 eventId 更新 SENT；报告完成另看 report。

[源码 src/main/java/com/a09/tts/coach/CoachReportWorker.java 第 43 行](../../src/main/java/com/a09/tts/coach/CoachReportWorker.java#L43)

### 15. 为什么还需要 mandatory？

**简答**　同时验证接收和可路由。

**原理**　交换机可接收无目的队列的消息；return 表示不可路由。

**项目回答**　确认是 ACK 且未返回才 confirm(d)，否则 defer；故障演练先关自动声明。

[源码 src/main/java/com/a09/tts/coach/CoachReportWorker.java 第 54 行](../../src/main/java/com/a09/tts/coach/CoachReportWorker.java#L54)

### 16. 确认后进程崩溃会怎样？

**简答**　允许多投，以状态机收敛。

**原理**　跨系统的正常结果可能在另一个系统里尚未持久化。

**项目回答**　写 SENT 前退出，事件领取到期后会再次发布，消费端必须幂等。

[源码 src/main/java/com/a09/tts/coach/CoachReportJobs.java 第 32 行](../../src/main/java/com/a09/tts/coach/CoachReportJobs.java#L32)

### 17. 手动 ACK 应该放在哪？

**简答**　先持久化处理决定，再确认消息。

**原理**　确认意味着 broker 可移除该投递，应在业务结果或可靠重排已提交后进行。

**项目回答**　成功生成后 ACK；临时异常先在 MySQL 安排重试；最终失败 reject(false)。

[源码 src/main/java/com/a09/tts/coach/CoachReportWorker.java 第 66 行](../../src/main/java/com/a09/tts/coach/CoachReportWorker.java#L66)

### 18. 伪造或过期的事件如何处理？

**简答**　凭事件表和业务状态领取。

**原理**　校验身份以外还应校验消息内容与业务记录的关系。

**项目回答**　检查消息 ID 与载荷匹配，再关联 Outbox、已结束会话及报告属主。

[源码 src/main/java/com/a09/tts/coach/CoachReportJobs.java 第 44 行](../../src/main/java/com/a09/tts/coach/CoachReportJobs.java#L44)

### 19. 持续错误会不会无限烧模型额度？

**简答**　区分业务重试预算和 broker 重连。

**原理**　有界重试限制尝试次数，延迟削峰。

**项目回答**　报告失败会计数，前两次重排，第三次 FAILED。发布器连接失败另按自己的计划补发。

[源码 src/main/java/com/a09/tts/coach/CoachReportJobs.java 第 83 行](../../src/main/java/com/a09/tts/coach/CoachReportJobs.java#L83)

### 20. 死信如何路由？

**简答**　保留失败投递供核查。

**原理**　拒绝且不重新入队时，主队列的死信交换机和 routing key 决定去向。

**项目回答**　durable 主队列配置默认交换机和同名 .dead 队列，实测观察 messages_ready。

[源码 src/main/java/com/a09/tts/coach/CoachBrokerConfig.java 第 21 行](../../src/main/java/com/a09/tts/coach/CoachBrokerConfig.java#L21)

### 21. 消费者在推理中途被杀，谁恢复？

**简答**　回收数据库租约后重新执行。

**原理**　持久租约有截止时间，恢复任务可重新开放领取。

**项目回答**　扫描过期 PROCESSING，改回 PENDING 并安排 Outbox；旧 claim 无权提交。

[源码 src/main/java/com/a09/tts/coach/CoachReportJobs.java 第 96 行](../../src/main/java/com/a09/tts/coach/CoachReportJobs.java#L96)

### 22. 至少一次如何得到一份报告？

**简答**　约束记录数，令牌约束写者。

**原理**　唯一约束保证记录数，条件更新防止过时结果覆盖。

**项目回答**　session_id 唯一，完成时匹配 claim_id；重投测试比较 JSON 哈希和更新时间。

[源码 src/main/java/com/a09/tts/coach/CoachReportJobs.java 第 78 行](../../src/main/java/com/a09/tts/coach/CoachReportJobs.java#L78)


## AI 应用开发

### 23. 怎样切换 Kimi 模型？

**简答**　用环境切换，真实请求验能力。

**原理**　配置与代码分离，模型能力需按账号实测。

**项目回答**　从环境读取 model、key、base，限定官方 HTTPS，流和工具另行验证。

[源码 coach_agent/coach.py 第 152 行](../../coach_agent/coach.py#L152)

### 24. 提示词怎样让 Kimi 像旅行顾问？

**简答**　场景约束写指令，学生表达是数据。

**原理**　指令定义角色、目标和回复约束，对话数据另按 role 传入。

**项目回答**　respond 拼接场景配置，要求结合前文、最多一个自然追问，文本条件下不评价发音。

[源码 coach_agent/coach.py 第 109 行](../../coach_agent/coach.py#L109)

### 25. 为什么这里需要条件图？

**简答**　两个分支共享一个回复节点。

**原理**　分支由状态驱动，可分别验证普通练习和历史检索。

**项目回答**　START 到 intent，普通请求直接 respond，回忆经 retrieve 再 respond。

[源码 coach_agent/coach.py 第 131 行](../../coach_agent/coach.py#L131)

### 26. State 中哪些能长期保存？

**简答**　业务真相存 MySQL，图只处理当前轮。

**原理**　一次推理的临时上下文与持久业务历史有不同生命周期。

**项目回答**　State 包含最近消息、意图、当前句、检索结果、临时授权；会话存取由 Java 完成。

[源码 coach_agent/coach.py 第 57 行](../../coach_agent/coach.py#L57)

### 27. 所谓工具调用是模型自己查数据库吗？

**简答**　模型提出查询，授权服务实际查询。

**原理**　函数调用返回工具名和参数，应用校验后才执行。

**项目回答**　Kimi 生成 search_session_turns 参数，Python 验证 schema 和会话再调 Java。

[源码 coach_agent/coach.py 第 81 行](../../coach_agent/coach.py#L81)

### 28. 学生明确问第一句时为什么还校正参数？

**简答**　保留工具调用，用轮号确定检索对象。

**原理**　序数查询可确定映射到具体轮次；模糊关键词可能命中别的句子。

**项目回答**　通过真实 tool_call 后将明确的 first sentence 固定为 turn:1、limit=1。

[源码 coach_agent/coach.py 第 97 行](../../coach_agent/coach.py#L97)

### 29. 普通追问带多少历史？

**简答**　按有效轮次截断。

**原理**　有限上下文降低输入成本，也要防止切断问答对。

**项目回答**　取最近六对已完成轮次，再恢复时间顺序；鉴权历史测试覆盖九轮及失败轮。

[源码 src/main/java/com/a09/tts/coach/CoachSessions.java 第 109 行](../../src/main/java/com/a09/tts/coach/CoachSessions.java#L109)

### 30. 如何判定流输出完整？

**简答**　半段输出不能成为下轮事实。

**原理**　一个网络块不构成语义上的完成；要核对终止原因。

**项目回答**　只发 delta.content，须有文本且 finish_reason=stop 才发 message_completed。

[源码 coach_agent/coach.py 第 119 行](../../coach_agent/coach.py#L119)

### 31. 模型超时与限流如何告诉用户？

**简答**　失败可见，显式按原编号重试。

**原理**　将供应商错误转换成稳定且可重试的业务状态。

**项目回答**　总超时、HTTP 429 和连接异常分别转流内错误；Java 保留原话并把助手标 FAILED。

[源码 coach_agent/coach.py 第 192 行](../../coach_agent/coach.py#L192)

### 32. 为什么报告既要 JSON 又要核对原句？

**简答**　结构校验与证据校验分两步。

**原理**　可解析只证明结构正确，不能证明引用真实。

**项目回答**　Pydantic 解析，再由 Java 查 messageId、session、USER 身份并逐字比较。

[源码 coach_agent/report_agent.py 第 40 行](../../coach_agent/report_agent.py#L40)


## Python

### 33. 内部 FastAPI 如何限制调用者？

**简答**　服务身份在入口统一校验。

**原理**　依赖可在执行端点前完成身份检查，比较服务秘密时使用恒时比较。

**项目回答**　Depends(authorize) 保护内部两个端点；健康端点独立。

[源码 coach_agent/coach.py 第 145 行](../../coach_agent/coach.py#L145)

### 34. 为什么用 lifespan 管理 HTTP 客户端？

**简答**　进程级复用，作用域明确。

**原理**　长寿命异步客户端复用连接，退出时释放连接池。

**项目回答**　启动时构造 Java 与模型的 HTTP 客户端并编译图，状态挂在 app.state。

[源码 coach_agent/coach.py 第 152 行](../../coach_agent/coach.py#L152)

### 35. 怎样验证 Python 请求字段？

**简答**　先验证结构，再验证对话不变量。

**原理**　Pydantic 做类型、枚举和长度校验，额外字段可显式禁止。

**项目回答**　Turn 限制场景、UUID、输入和历史长度；端点再校验历史是成对角色。

[源码 coach_agent/coach.py 第 37 行](../../coach_agent/coach.py#L37)

### 36. Java 内部读取超时怎么办？

**简答**　查询失败可见，拒绝编造结果。

**原理**　异步 I/O 等待期间可让出执行权，但必须限制超时并验证响应。

**项目回答**　Java 回查用专属超时、Bearer 和 scope；错误转 history_lookup_failed。

[源码 coach_agent/coach.py 第 161 行](../../coach_agent/coach.py#L161)

### 37. FastAPI 如何及时发 token？

**简答**　内外流格式各有契约。

**原理**　异步生成器逐项 yield，响应可随迭代发送。

**项目回答**　graph.astream 的自定义事件按行序列化 NDJSON，Java 再转外部 SSE。

[源码 coach_agent/coach.py 第 188 行](../../coach_agent/coach.py#L188)

### 38. 为什么给报告字段和数组长度上限？

**简答**　模型输出也作为外部输入验证。

**原理**　输出模型限制下游预期的类型、尺寸与必填字段。

**项目回答**　Review 限制纠错和目标数，必须有下次目标；生成截断直接失败。

[源码 coach_agent/report_agent.py 第 32 行](../../coach_agent/report_agent.py#L32)


## 系统设计

### 39. 为什么用 Java 和 Python 两个服务？

**简答**　Java 管业务，Python 管推理。

**原理**　按事务一致性和模型编排拆分，可独立故障、扩容或调试。

**项目回答**　Java 先持久化并鉴权，Python 处理模型，跨边界通过内部 HTTP。

[源码 src/main/java/com/a09/tts/coach/CoachController.java 第 85 行](../../src/main/java/com/a09/tts/coach/CoachController.java#L85)

### 40. 为什么不把 Agent 全放 Java？

**简答**　按场景保留两种调用路径。

**原理**　简单生成可以单服务，复杂度取决于是否需要工具、分支与流转。

**项目回答**　课件复用现有 Java 客户端，新陪练需要图和工具；双运行时增加部署与超时成本。

[源码 src/main/java/com/a09/tts/service/MoonshotChatClient.java 第 1 行](../../src/main/java/com/a09/tts/service/MoonshotChatClient.java#L1)

### 41. 为什么不把全部历史放进 Prompt？

**简答**　短期上下文加按需证据。

**原理**　成本随历史增长，检索能单独提供可验证证据。

**项目回答**　普通轮带最近六对，历史问题按序号或关键词查库。

[源码 src/main/java/com/a09/tts/coach/CoachSessions.java 第 136 行](../../src/main/java/com/a09/tts/coach/CoachSessions.java#L136)

### 42. 工具如何保证用户隔离？

**简答**　双重鉴权，最终由数据库过滤。

**原理**　内部身份限定服务，细粒度授权限定这次能访问的数据。

**项目回答**　Java 用服务 Bearer 加 X-Coach-Scope，查询约束 session、owner、active_attempt、lease。

[源码 src/main/java/com/a09/tts/coach/CoachToolController.java 第 23 行](../../src/main/java/com/a09/tts/coach/CoachToolController.java#L23)

### 43. 如何处理并发生成和过载？

**简答**　会话靠数据库，实例靠线程池。

**原理**　每个会话的串行权与整台机器的并发容量是两个维度。

**项目回答**　数据库锁限制同会话，最多八个工作线程，资源忙时标失败并返回服务不可用。

[源码 src/main/java/com/a09/tts/coach/CoachController.java 第 30 行](../../src/main/java/com/a09/tts/coach/CoachController.java#L30)

### 44. 如何保障 broker 离线期间可恢复？

**简答**　有记录才能补发。

**原理**　待投递状态必须比发布进程活得更久。

**项目回答**　defer 持久化 next_retry_at，延迟有上限，恢复路由后继续扫描。

[源码 src/main/java/com/a09/tts/coach/CoachReportJobs.java 第 35 行](../../src/main/java/com/a09/tts/coach/CoachReportJobs.java#L35)

### 45. 为什么前端不用原生 EventSource？

**简答**　fetch 发送消息，流式读响应。

**原理**　本接口用带授权头的 POST 与请求体，需要自行消费响应流。

**项目回答**　ReadableStream 配合 TextDecoder 处理跨包 UTF-8 和 SSE 空行边界。

[源码 vs/src/services/coach.js 第 12 行](../../vs/src/services/coach.js#L12)

### 46. 刷新或切换用户后怎样恢复？

**简答**　按用户恢复持久化终态。

**原理**　临时可见文本不能当作已提交数据，恢复时应从服务端重建。

**项目回答**　sync 拉取本人消息和复盘；sessionStorage 按 userId 记会话 ID，epoch 屏蔽旧异步结果。

[源码 vs/src/components/dialogue/DialogueWorkspace.vue 第 28 行](../../vs/src/components/dialogue/DialogueWorkspace.vue#L28)


## 项目深挖：从一条现场请求连续追问

### 47. 第一问：网络抖动时用户连点两次，为什么只有一轮？

**简答**　一次业务意图，一个客户端编号。

**原理**　业务请求要有跨重试稳定的标识。

**项目回答**　同会话锁内查 clientMessageId，内容一致复用，数据库再用唯一键兜底。追问下一题：线程还活着怎么办？

[源码 src/main/java/com/a09/tts/coach/CoachSessions.java 第 75 行](../../src/main/java/com/a09/tts/coach/CoachSessions.java#L75)

### 48. 第二问：旧线程晚于重试线程结束怎么办？

**简答**　用 attempt 拒绝过期写入。

**原理**　租约过期只授予重新领取的权利，还须隔离旧写者。

**项目回答**　settle 将 attempt 与当前占用比较，老线程不能发布成功。追问：页面已经断开呢？

[源码 src/main/java/com/a09/tts/coach/CoachSessions.java 第 126 行](../../src/main/java/com/a09/tts/coach/CoachSessions.java#L126)

### 49. 第三问：浏览器断开能否重播每个 token？

**简答**　支持消息恢复，逐片重播尚未实现。

**原理**　没有持久化事件序号就不能承诺精确偏移续传。

**项目回答**　emit 失败后允许服务端完成并落库；页面恢复看最终文本。若要重播需引入事件日志和保留期限。

[源码 src/main/java/com/a09/tts/coach/CoachController.java 第 123 行](../../src/main/java/com/a09/tts/coach/CoachController.java#L123)

### 50. 第四问：模型把 I go 改写成学生从未说过的话怎么办？

**简答**　错误引文不能入库。

**原理**　可追溯纠错必须把引用指向原始数据。

**项目回答**　每条纠错要求 ID、完整原句、改写、类型、原因；原句不符拒绝整次报告。追问：一份长报告会超时吗？

[源码 src/main/java/com/a09/tts/coach/CoachReviewGenerator.java 第 24 行](../../src/main/java/com/a09/tts/coach/CoachReviewGenerator.java#L24)

### 51. 第五问：长练习如何控制报告输入？

**简答**　分段生成，合并时保留引用。

**原理**　切分可界定请求大小，同时会损失跨段整体判断。

**项目回答**　Java 按六轮分段、每段前续租、合并文本和数组；若需跨段总结，可增加有证据的汇总及单独测评。

[源码 src/main/java/com/a09/tts/coach/CoachReportJobs.java 第 58 行](../../src/main/java/com/a09/tts/coach/CoachReportJobs.java#L58)

### 52. 第六问：怎样证明消费者真能恢复？

**简答**　用可重复故障和数据库终态证明。

**原理**　测试应让故障发生在领取与提交之间，再观察持久状态。

**项目回答**　脚本待 PROCESSING 后终止隔离 Java，重启验证一份 COMPLETED；持续故障另核 DLQ。仍需整机断电测试。

[源码 coach_agent/verify_broker.py 第 25 行](../../coach_agent/verify_broker.py#L25)

### 53. 接着问：学生能上传任意文件吗？

**简答**　入口审文件，读写核归属。

**原理**　扩展名、内容、大小与访问授权属于不同检查层。

**项目回答**　按上传业务区分类型；对象键再受 ObjectStorageKeys 约束，下载校验读者。观察 VoiceLibrarySecurityTest 的反例。

[源码 src/main/java/com/a09/tts/security/UploadSecurityService.java 第 29 行](../../src/main/java/com/a09/tts/security/UploadSecurityService.java#L29)

### 54. 最后问：两条纠错是否意味着模型质量很高？

**简答**　引用逐条可验，质量仍需基准。

**原理**　样例验证的是引文真实性和业务闭环，质量评价需要独立样本与标准。

**项目回答**　脚本用 JSON_TABLE 比对 ID 与完整原句；本轮一条、历史两条，不能外推准确率。后续可按场景盲评自然度与召回失败率。

[源码 coach_agent/verify_nginx.py 第 131 行](../../coach_agent/verify_nginx.py#L131)

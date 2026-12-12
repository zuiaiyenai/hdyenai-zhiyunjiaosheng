# 多轮口语陪练测试报告

测试于 2026-12-08 至 2026-12-09 在 Windows、MySQL 8.4.13、项目真实 Java/FastAPI 和 Nginx 配置上进行。浏览器测试使用独立 Edge 上下文、精准 CORS 白名单、随机监听端口及临时业务库。Kimi 测试输入为专用合成学生语句。

| 验收项 | 结果与证据 |
| --- | --- |
| 官方 Kimi 访问 | 模型列表与余额接口 HTTP 200，当时余额为正，配置模型 kimi-k2.6 实际支持文本流与工具调用。账户状态可随时间变化。 |
| 多轮 SSE | Java 直连集成测试四轮通过。Nginx + 浏览器以密码登录、选择旅游场景、接收四轮 SSE；第三轮后刷新恢复全部六条历史。报告模块并入后再次从同一入口通过。 |
| 原句检索 | 历史请求通过 LangGraph 选择模型工具，Java 根据本轮授权返回 MySQL 消息。最终检查工具结果中的轮次、messageId 和回复引文。 |
| 限流与幂等 | 真实 429 后学生原句保留，AI 状态 FAILED，重试使用同 ID，仅一对消息。并行重复提交、冲突编号、原结果回放和不同账号访问均有集成断言。 |
| 数据库 | 空库迁到 V16，V15 业务副本迁到 V16，本地原库完成 V16。比对已有历史与 25 张业务表行数。项目原 Flyway 三项集成单独在专用库通过。 |
| Java 与旧功能 | Maven 默认全套通过。默认执行按环境跳过部分 MySQL 专项；本次另跑目标 MySQL 测试。原有 TTS、ASR、课件和视频的外部服务未逐一进行实际推理验收。 |
| 前端和 Python | Vue 28 项通过，Vite 生产构建通过。Python Agent 5 项单测与 pip check 通过。 |
| 中文报告 | 真实 Agent/Kimi 和 Java/MySQL 单独集成通过，1 条真实模型纠错通过 ID 与整句比对。独立的错误响应测试中，编造原句被拒绝。 |
| RabbitMQ | Compose 配置校验成功。发布退回、重复确认和最终拒绝分支有 Java 单测。12 月 9 日通过独立 VMware Ubuntu 中的 RabbitMQ 4.2.9 完成实际投递、恢复和死信验收。 |
| 工作区 | 跟踪改动 git diff --check 通过；私有模型配置、服务令牌文件、独立 venv 和 Python 缓存在 Git 忽略范围。 |
| 外部复核 | DeepSeek bridge 报告未配置密钥。未进行外部代码复核。 |

### 2026-12-09 VMware 实机验收

| 检查 | 观察到的结果 |
| --- | --- |
| 浏览器自动复盘 | 隔离 Edge 经项目 Nginx 登录，完成四轮真实 Kimi 对话。询问第一句触发 Java 历史工具。结束后，Java 消费者经 RabbitMQ 自动生成并保存中文复盘。页面刷新后目标与纠错卡片仍可见。 |
| 数据证据 | 一条 Outbox 记录为 SENT 且有 published_at，只有一份 COMPLETED 报告。用 JSON_TABLE 展开后，两条纠错的 messageId、sessionId、userId、USER 角色和完整原句均与 MySQL 实际记录相符。 |
| 无路由 | 测试 Java 先关闭自动声明与监听，通过管理 API 核实目标队列返回 404。向真实交换机 mandatory 投递后，Outbox 增加 retry_count，published_at 为空。恢复声明后同一事件生成报告。 |
| broker 暂停 | 只暂停随机测试 Compose 内的 broker。等待持久重试计数增加，在暂停期间仍未标 SENT；恢复后生成一份报告。 |
| 重复投递 | 用同一 eventId 再次向真实队列发布，管理接口返回 routed，消费者 ACK 计数随后增加。复盘 JSON 哈希和更新时间保持一致。 |
| 消费者中断 | 确认报告已领取并处于 PROCESSING 后终止测试 Java 进程。重启后回收租约，同一会话最终只有一份完成报告。 |
| 临时及持续异常 | 先停止测试 FastAPI，再恢复，记录重试后生成成功。持续停止时，三次失败后报告为 FAILED，在真实死信队列观察到待取消息。此前多轮对话另有真正的 Kimi HTTP 429 恢复记录。 |
| 常驻入口 | 独立浏览器访问 Windows 常驻 8080 入口返回 200，登录对话框可见，未登录访问 /api/coach/sessions 返回 401。正式队列有一个 Java 消费者。 |

浏览器写入使用随机验证库。故障演练使用同一台专用虚拟机内的第二套随机 Compose 项目和卷，与常驻 RabbitMQ 分开。工作台地址为 http://127.0.0.1:8080/#coach。

复跑命令见 [部署说明](DEPLOYMENT.md)。阶段证据见 [Phase 2](PHASE2_SESSIONS.md)、[Phase 3](PHASE3_BROWSER.md) 和 [Phase 4](PHASE4_REPORTS.md)。

### 补充验收

- CoachHistoryIntegrationTest 在专用 MySQL 空库中通过。准备九个已结束轮次，其中一个 AI 失败，普通上下文只有六对有效消息。单独查询第一轮可找回原句，查询失败轮无结果，跨会话授权、错误服务身份和已结束轮次的旧授权均被拒绝。
- 启用 COACH_VERIFY_DIRECT_REPORT 后，通过 Nginx 和隔离 Edge 完成新的四轮真实 Kimi 对话。随后在同一临时库直接调用 Java 报告生成器与真实 Agent；页面轮询出了中文报告。刷新后再次验证纠错卡片引用 “Yesterday I go to the station and buyed some local food.”，下次目标也可见。该轮脚本退出 0，跳过了 broker。
- 默认 Maven 全量运行当次 Surefire 汇总为 66 个测试套件、200 项、18 项条件跳过，失败与错误均为 0。随后新增的浏览器直接报告测试、九轮历史测试分别在真实 MySQL 上单独通过。测试夹具使用专用库；正式 V16 四张新表核对时均为零行。

另以 verify_broker.py --offline 启动启用了 RabbitMQ 消费者与发布器的真实 Spring Boot，在隔离库结束一轮已准备好的练习。指定回环关闭端口后，发布器真实连接 AMQP 被拒并记录延迟投递，Outbox 重试次数增加，published_at 保持空且未置 SENT，报告仍为 PENDING。脚本退出 0，线上恢复的实机结果见上表。

# Phase 0 · 智韵教声口语陪练改造审计

审计日期 2026-12-08。本次从 D:\code\fctts-main5 的 main 工作树启动，HEAD 为 `8cdb91807314fdc60679bb0510e8ac4871683527`。

## 源码与工作区

- `git status --short --branch` 显示 21 个已有跟踪文件存在修改，涉及登录、导航、文档、本地基础设施脚本、V13 和测试。另有未跟踪的个人音频、页面测试和项目交接。后续按文件叠加修改，碰到同时编辑的目标文件先复核。Phase 0 仅写本报告。
- Java 17、Spring Boot 3.4.1、Spring AI 1.0.3、MyBatis、Flyway。PPT 和无障碍阅读复用 MoonshotChatClient；现有 generate 是一次调用，以 COURSEWARE 配额限制并发。新 Python 服务应有独立容量限制。
- SpeakingPracticeController 提供 /speaking_practice/dialogue/scenarios、/start、/continue。continue 只接受 sessionId。SpeakingPracticeServiceImpl 从四套静态台词取下一句；DialogueSessionStore 在内存或 Redis 中维护轮次和用户名。旧接口应保留。
- Vue 3 的 DialogueWorkspace.vue 将学生文字放进页面内的 practiceNote；services/dialogue.js 只向 continue 发送会话 ID。新界面应在该组件接入真实消息、历史、流和报告。
- JwtAuthenticationInterceptor 在认证后写入 CurrentUser.REQUEST_ATTRIBUTE。新增业务入口使用 CurrentUser.require(request).userId()。内部工具要有独立的服务鉴权和绑定会话、用户、轮次的授权，禁止复用旧控制器的 anonymous 回退。
- 当前 async_task 有持久化领取、租约与重试。口语陪练复盘通过独立 Outbox 和 RabbitMQ 处理，避免与已有任务执行器重复消费。

## 数据与环境

| 检查项 | 现场结果及约束 |
|---|---|
| 数据源 | 项目本地数据源已认证查询到 MySQL 8.4.13，127.0.0.1:3309/zhiyunjiaos。3306 与 3307 同时在用。 |
| Flyway | flyway_schema_history 中 V1 为 BASELINE，V2 至 V15 成功；迁移目录最高 V15，四张 coach 表均不存在。实施前重新检查下一号版本。工作区的 V13 对应此前已执行记录，保留原文件。 |
| 旧对话数据 | 本机有 dialogue_scenario 3 行，dialogue_session、dialogue_turn 各 0 行。当前代码的四场景来自静态定义；升级使用独立 coach 表，并同时验证旧库与空库。 |
| Redis | 6379 正在本地监听。旧会话缓存继续服务旧功能。 |
| Nginx | dev、standalone 和集群模板的 /api/ 均使用带尾斜杠的 proxy_pass，进入 Java 时前缀被去掉；已配置 proxy_buffering off。浏览器请求 /api/coach/sessions，Java 接收 /coach/sessions。若还需 Java 直连 /api/coach/sessions，使用同一控制器的路径别名。 |
| 入口状态 | 8080 由 Java PID 4452 监听，现场未发现 nginx 进程或 8081 监听；9880、9977 也未监听。Phase 3 应使用独立的真实 Nginx 配置和测试端口，或在现有 8080 空闲后用项目常规入口验收。禁止抢占现有端口。 |
| RabbitMQ | 未发现 Docker CLI、5672 或 15672 监听。Phase 4 只启动独立 RabbitMQ Compose 服务；需先验证 Docker 引擎可用。 |
| 工具链 | Windows，Python 3.12.10、Node 18.20.4、Maven 3.9.9；Maven 当前使用 JDK 17.0.19。仓库没有 coach_agent 服务和对应虚拟环境。 |
| Kimi | Spring 使用 MOONSHOT_API_KEY、MOONSHOT_API_BASE_URL、MOONSHOT_API_MODEL。未跟踪的本地配置有 key 值；当前进程没有导出新服务的三个 MOONSHOT 变量。Phase 1 向官方端点核验认证、余额、模型、流及工具；报告不包含凭据。 |

## 基线与阶段门槛

- 原有 Java 定向测试共 11 项通过：对话内存存储 2 项、对话业务 1 项、Moonshot 相关 8 项。测试日志覆盖替身错误路径，不能证明外部模型服务可用。
- Vue 全量 `npm test` 26 项通过。首次运行 Vite 写时间戳配置受工作区权限限制；在正确项目权限下重跑成功。
- `git diff --check` 通过，Git 提示若干既有文件未来可能转换 CRLF。数据库审计仅查询元数据和行数。未运行迁移、未启动或停止中间件。
- Phase 1 必须记录真实推理、真实流片段和真实工具调用。Phase 2 再通过授权的 Java 接口取回 MySQL 原句。Phase 3 验证 Nginx 入口，Phase 4 验证 broker 的补投、重投和死信。各阶段分别记账。

后续桌面账号补查发现 Docker CLI 和 Compose v5.5.0 已安装。Phase 4 实际启动引擎超时，详情见 [Phase 4](PHASE4_REPORTS.md)。

# Phase 4 · 复盘和消息投递验收记录

2026-12-09 已使用专用 VMware 虚拟机完成真实 AMQP 验收。12 月 8 日先独立验收了 Kimi 报告生成和 MySQL 持久化。

| 层次 | 已执行 | 结果 |
| --- | --- | --- |
| 真实报告 | verify_report.py 运行 CoachReportIntegrationTest。真实 FastAPI 与 Kimi 为故意含过去时错误的学生原句生成中文复盘 | 1 条实际纠错，原始 messageId、整句原文逐项相等，报告唯一且已完成 |
| 引用不符 | 测试专用错误响应提供真实 ID 和虚构原句 | Java 拒绝该报告；三次失败后进入 FAILED，显式重试后真实报告生成成功 |
| 数据库恢复 | 模拟上一进程留下的过期对话与报告租约 | 过期尝试无法覆盖新结果，报告能重新领取 |
| 重复与退回处理 | Java 单元测试以通信替身分别提供已完成重复消息、ack 加退回和最终失败 | 分别走仅 ACK、延迟重投、先记录失败再 basicReject 的分支 |
| 独立 Compose | config --quiet 与 config --services | 配置验证通过，仅有 rabbitmq；业务和管理端口仅映射回环 |
| 12 月 8 日 Windows 引擎 | docker desktop start 超时，随后 docker version 和 verify_broker.py 在引擎前置检查失败 | Linux 引擎管道不存在。wsl --status 报告未安装 WSL。未执行真实投递、暂停或死信演练 |

代码使用持久消息、持久队列、publisher confirm、mandatory return 和手动 ACK。verify_broker.py 提供随机 Compose 项目与隔离库的故障演练。启动受阻时没有切换到内存队列。数据库、通信替身和真实 broker 的验收分别记录。

### 页面与存储补验

在独立浏览器内真实登录并完成新的四轮对话。用同一数据库直接调用 Java 报告生成器，经过真实 FastAPI/Kimi 和引用校验落库。浏览器随后通过常规 GET 轮询展示报告，刷新后仍展示含原始英语句子的纠错卡片和下次学习目标。脚本退出 0。这一步独立验证报告阅读流程。

另以 verify_broker.py --offline 启动启用了 RabbitMQ 消费者与发布器的真实 Spring Boot，在隔离库结束一轮已准备好的练习。指定回环关闭端口后，发布器真实连接 AMQP 被拒并记录延迟投递，Outbox 重试次数增加，published_at 保持空且未置 SENT，报告仍为 PENDING。脚本退出 0，后续通过 VMware 中的真实 broker 验证恢复。

### VMware 真实消息投递

项目以 Windows 回环 5678 通过 SSH 转发连接 Ubuntu 来宾中的 RabbitMQ 4.2.9。Nginx 登录、真实多轮对话、finish、Outbox 确认、Java 消费、Kimi 生成、MySQL 引用核对、浏览器刷新阅读，在不直接调用报告生成器的用例中连通。此次报告含两条可逐字核验的纠错。

独立测试 broker 的无路由退回、暂停后补发、重复消息 ACK、消费者进程中断后恢复、Agent 临时不可用后重试，以及三次失败进入死信队列均经过实际服务。逐项断言、正式入口检查和复跑方法见 [测试报告](TEST_REPORT.md) 与 [部署说明](DEPLOYMENT.md)。

# 从故障现象定位组件

|现象|先查哪里|处理及恢复判据|
|---|---|---|
|Kimi 401 / model_rejected|区分浏览器、服务间与上游鉴权|匿名 401 先登录；内部 401 对齐 COACH_SERVICE_TOKEN；上游查受保护的 key、官方 HTTPS 基址及账号授权模型。以实际推理成功为准|
|模型 429|对话流内 error；报告 retry_count|保留原编号与原正文，冷却后显式重试最近失败轮。报告有独立三次预算，等待当前事件。避免并行跑多组付费验收|
|Agent 启动失败|8094、虚拟环境、启动期配置|pip check；检查三个 MOONSHOT 变量和服务令牌是否存在。/health 与模型推理分别验证|
|RabbitMQ 连接失败|来宾、SSH 隧道、5678、vhost|运行 vm_broker.py start，确认 Healthy，查看目标队列消费者数。对齐 coach vhost 和专用凭据|
|Outbox 长时间待投递|COACH_REPORTS_ENABLED、next_retry_at、claim|观察 retry_count、published_at 与 mandatory return；恢复队列声明和路由后，观察同一 eventId 再投|
|报告 PROCESSING / FAILED|lease_until、报告错误和 Agent|过期租约回收；三次失败查 DLQ，修复原因后用报告重试入口。引用失败时核对完整原句及会话|
|SSE 中断|Content-Type、代理缓冲、最后事件|GET 会话详情；生成中轮询，完成显示已保存内容，失败用同一 ID。精确片段重播尚未实现|
|Flyway checksum 错或测试期望 11/12|实例、库名、BASELINE、V13 来源|核查已执行历史和发布备份；旧测试断言问题见回归报告。保留原库与历史脚本|
|Nginx 502 / 特定 API 404|静态首页、8081、proxy_pass|叠加前端 base 与 Controller 映射。外部任务 /api/api/tasks，教练 /api/coach/sessions；SSE 关闭缓冲，WS 转发 Upgrade|
|VMware 或 SSH 启动失败|VMX、VMware Tools、VMnet8、公钥和端口归属|核对 FcttsCoachRabbit，可指定 COACH_VM_PATH；重建后从来宾控制台核实专用主机公钥|
|服务端口开了但无音频|参考音频、模型加载、有效 POST 输入|9977 分开检查文本和时间戳；9880 空 GET 不能探活，用测试 WAV 发 POST 并解析帧|
|WS ready 后仍无识别|首帧、云项目能力、音频编码和终止消息|验证 zh、16 kHz 单声道 PCM，ready 后传输，最后 stop；记录错误码和 final 是否出现。旧业务可另验本地 FunASR|
|刷新丢状态|Cookie、single-flight、用户归属|检查同源刷新 Cookie；浏览器只记当前会话 ID，正文由后端恢复|

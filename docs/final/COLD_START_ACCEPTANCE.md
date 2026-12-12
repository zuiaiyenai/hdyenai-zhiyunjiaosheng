# Windows 开发环境恢复验收
2026-12-09。结论为部分通过。完成专用来宾服务复核、缺失推理服务恢复和浏览器入口检查。Windows、常驻 Java、Agent、Nginx 当时已经运行。整机重启后的无人值守恢复仍未验收。
|顺序|本轮实际操作|观察|
|---|---|---|
|1–2 VMware 与 RabbitMQ|运行 coach_agent/vm_broker.py start|专用来宾 VM_HOST，Compose 容器 Healthy，宿主 5678 和 15678 转发可用，正式队列有消费者|
|3 MySQL、Redis|运行 scripts/start-infra.ps1，查询版本和 Flyway，使用项目 Redis 凭据 AUTH、PING|3309 为 MySQL 8.4.13；V16 成功；6379 匿名 NOAUTH，认证后 PONG|
|4 GPT-SoVITS|按 launch.ps1 参数用自带 runtime/python.exe 启动 9880|服务加载后发送带本地测试参考音频的 POST /tts，得到 200、113964 字节 WAV、32000 Hz、56960 帧|
|4 FunASR 和 FFmpeg|启动 scripts/asr_server.py，项目 5 秒 MP4 转 16 kHz 单声道，POST /asr|9977 /health 200；实推返回 40 字符，segments 为空。当前样本只确认文本|
|5 Java|探测常驻管理端点；另启动隔离 Java 验证迁移和 API|后台 8081、管理 9091 /actuator/health 200。以 8080 请求 /api/coach/sessions 得到 401|
|6 Agent|探测 8094 /health；隔离 Agent 用真实配置完成四轮|健康 200；实际模型在第二轮同时使用车站位置和半天时长|
|7–8 Nginx / Vue|隔离 Edge 打开常驻 8080/#coach；页面检查及 WS 首帧|首页 200、密码登录按钮存在、无 pageerror；/ws/asr/stream 建连，缺令牌首帧得到 UNAUTHORIZED|
|SSE|项目 Nginx 配置、隔离端口、隔离库、隔离 Edge|四个 /turns 响应均为 text/event-stream，第三轮后刷新恢复六条消息；复盘状态详见回归报告|
首次探测早于模型就绪，两个语音端口均曾返回连接拒绝。随后两个服务日志均显示 Uvicorn 完成启动，实际推理通过。9880 空参数 GET /tts 返回 500，不宜作为健康断言。初次加载时应等待有效推理请求可用。
工作台入口 [本机陪练](http://127.0.0.1:8080/#coach)。完整冷启动复现步骤见 [部署指南](DEPLOYMENT_GUIDE.md)。测试浏览器使用独立上下文，未使用个人 Chrome 登录信息。NLS 云端识别和 WS 鉴权分别计证据。

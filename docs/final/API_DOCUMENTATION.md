# 开发入口接口
以 http://127.0.0.1:8080 为浏览器入口。Nginx 的 /api/ 转发时去掉一层，WS 保持 /ws/。学生请求通过 Authorization Bearer 身份认证，刷新使用同源 HttpOnly Cookie。接口兼容别名以 Controller 注解为准。
|方法与外部路径|输入|成功响应及调用方式|
|---|---|---|
|POST /api/auth/register、/api/auth/login|JSON username、password|注册返回 userId、username、role；登录签发 accessToken、expiresInSeconds 与刷新 Cookie|
|POST /api/auth/refresh、/api/auth/logout|浏览器 Cookie|刷新轮换 token；退出撤销并使 Cookie 过期|
|GET /api/auth/me、/api/admin/auth/me|Bearer|前者本人信息；后者需要管理员权限|
|GET /api/voice_library/list；POST /api/voice_library/upload|分页 page、size；上传 multipart 的 name、file，可选 scene、public|可读音色；上传 201 Voice；GET /api/voice_library/{voiceId}/audio 取音频|
|POST /api/asr/transcribe、/api/courseware/summary|multipart file；ASR 可选 language|202，taskId、duplicate；轮询 GET /api/api/tasks/{id}，成功后 GET 同路径 /result|
|GET /api/api/tasks；POST /api/api/tasks/{id}/cancel|page、size；取消用任务 ID|本人任务页或 TaskView，含 status、progress、attempts、errorCode|
|POST /api/voice/synthesize、/api/voice/stream|JSON text、voice 与语速等参数|audio/wav|
|GET /api/speaking_practice/dialogue/scenarios|Bearer|原场景列表，旧 start/continue 仍保留|
|POST /api/coach/sessions|JSON scenarioCode，例如 travel|sessionId、scenarioCode、scenarioName、currentTurn、status、startedAt|
|GET /api/coach/sessions；GET /api/coach/sessions/{id}|Bearer|本人列表；详情含历史 messages、生成和报告状态|
|POST /api/coach/sessions/{id}/turns|UUID clientMessageId、1–2000 字符 content、可选 retry|SSE；已完成请求回放终态，处理中同 ID 可查询|
|POST /api/coach/sessions/{id}/finish；GET 同路径会话下的 /report|本人活动会话 ID|结束返回报告状态；报告含 status、reportJson、errorMessage。POST /report/retry 重排失败报告|
|WS /ws/asr/stream|建连 5 秒内发送 start，附 token、language=zh、sampleRate=16000；后续二进制单声道 PCM，最后 stop|ready、partial、final、complete 或 error|
## 流协议
前端 fetch POST 携带 Bearer，按空行解析事件，UTF-8 解码保留跨块字符。message_started 含 clientMessageId、turnNo、status；token 含 text；message_completed 含 content；error 含 code。HTTP 已开始后要读错误事件。页面刷新时重新 GET 详情。
## 内部调用
Java POST FastAPI /internal/turns，请求 session_id、scenario_code、recent_messages、current_user_message、scope_token，返回 NDJSON；POST /internal/reports 输入 scenario 和 turns，返回 scenarioCompletion、summary、strengths、corrections、nextGoals。两者均用服务 Bearer。Python POST Java /internal/coach/search 还须 X-Coach-Scope，输入 session_id、keyword（最多 80 字符）、limit（1–5），返回 messageId、turnNo、content。
无身份 401，角色不足 403，当前用户找不到资源可返回 404；重复编号正文不同或生成期间结束为 409。DTO 校验出错见 GlobalExceptionHandler；Python 请求体错误为 422；资源忙或模型不可用可为 503，模型 429 映射到流内 model_rate_limited。Java 常规 ApiError 含 code、errorCode、message、timestamp、details。
典型联调从注册登录、创建 travel、POST turns、GET 详情、finish 到轮询 report。完整演示的请求顺序与真实断言见 [浏览器验证脚本](../../coach_agent/verify_nginx.py)。

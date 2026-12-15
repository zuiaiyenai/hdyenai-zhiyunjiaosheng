# 前后端能力覆盖矩阵

初始审计基线：`55f7c95`（2026-09-18）；Phase 2–7 当前实现基线：`360b5ba`（2026-09-18）。事实来源按当前 Controller、请求/响应模型、Service、测试和 `vs/` 实现的顺序取舍，不把按钮存在视为业务闭环。

当前工作区在 `360b5ba` 之后还包含未提交的手机号演示验证码登录：`/auth/phone/code`、`/auth/phone/login`、V15 `user.phone`、Redis 一次性验证码和登录弹窗。它尚未形成提交/CI 证据，且 `mockCode` 直接回传只适用于本地演示，不是短信能力。

“认证、音色与合成”至“Phase 1 结论”保留的是改造前差距快照，用于解释实施顺序，不代表当前状态；当前结论以文末“Phase 7 最终覆盖结论”为准。

## 约定

- 浏览器侧 HTTP 客户端基地址为 `/api`，Vite 与 Nginx 都会去掉这一层代理前缀。后端自身也带 `/api` 的任务路由，前端调用任务接口时因此使用 `request('/api/tasks...')`，最终到达后端 `/api/tasks...`。
- 认证正式入口保持 `/auth/*`。后端当前仍保留 `/user/*` 兼容映射，但 `vs/` 不使用也不恢复旧认证路径。
- 异步提交统一返回 HTTP `202` 与 `{ taskId, duplicate }`。
- 异步任务真实状态只有 `PENDING`、`RUNNING`、`SUCCESS`、`FAILED`、`CANCELLED`、`TIMEOUT`；不存在 `QUEUED` 或 `SUCCEEDED`。
- `TaskView` 字段为 `id`、`type`、`status`、`progress`、`attempts`、`maxAttempts`、`resultData`、`errorCode`、`errorMessage`、`availableAt`、`createdAt`、`startedAt`、`heartbeatAt`、`finishedAt`。
- 分页统一为 `{ content, page, size, hasNext }`。任务列表没有后端状态或类型过滤参数，任务中心只能对已加载的当前页做前端过滤，不能声称全量筛选。

## 认证、音色与合成

| 后端接口 | DTO / 返回结构 | 当前 `vs/` | 缺失或问题 | 最终页面 | 状态 |
| --- | --- | --- | --- | --- | --- |
| `POST /auth/register` | `RegisterRequest` → `RegisterResponse(code,msg,userId,username,role)` | 未接入 | 无注册入口 | 登录/注册 | NOT EXPOSED |
| `POST /auth/login` | `LoginRequest` → `AuthResponse`，Refresh Token 写入 HttpOnly Cookie | `LoginModal` 已接入 | 无 | 登录弹窗 | COMPLETE |
| `POST /auth/refresh` | Cookie → 新 `AuthResponse` 与轮换 Cookie | `api.js` 单飞刷新并重试一次 | 冻结区，不重写 | 全局认证 | COMPLETE |
| `POST /auth/logout` | `204`，撤销并清除 Refresh Cookie | 已接入 | 无 | Header 用户菜单 | COMPLETE |
| `GET /auth/me` | `CurrentUser(userId,username,role)` | 未调用，当前用户来自登录/刷新响应 | 可作为会话核验，非阻塞 | 全局认证 | PARTIAL |
| `GET /admin/auth/me` | `CurrentUser`，需管理员权限 | 未调用 | 当前仅显示 role，无独立管理工作台 | 管理员区 | NOT EXPOSED |
| `GET /voice_library/list` | 无分页参数时 `Voice[]`；有参数时 `PageResult<Voice>` | 已接入真实数据 | 当前未翻页 | 音色库 | COMPLETE |
| `GET /voice_library/search` | 与 list 相同；参数 `name,page,size` | 已接入 | 当前未翻页 | 音色库 | COMPLETE |
| `POST /voice_library/upload` | multipart `name,scene,public,file` → `201 Voice` | 已接入 | 无 | 音色库 | COMPLETE |
| `PUT /voice_library/update` | `Voice`（实际可改名称、场景、公开状态）→ `{code,msg}` | 已接入且按本人/管理员显示 | 更换音频必须重新上传，这是后端语义 | 音色库 | COMPLETE |
| `DELETE /voice_library/delete/{voiceId}` | `{code,msg}` | 已接入且有确认 | 无 | 音色库 | COMPLETE |
| `GET /voice_library/{voiceId}/audio` | 音频 `Resource` | 已接入单实例试听 | 无 | 音色库 | COMPLETE |
| `POST /voice_library/add` | 已弃用，固定 `410 Gone` | 未接入 | 不应接入 | 无 | COMPLETE |
| `POST /voice/synthesize` | `TtsRequest(text,voice,speed,pitch,rhythm)` → WAV | 未直接调用 | 当前采用流式接口 | TTS | PARTIAL |
| `POST /voice/stream` | 同一请求 → 流式 WAV | 已接入流式播放与下载 | 当前 UI 只传 `speed`，其余使用后端默认值 | TTS | COMPLETE |

`Voice` 当前可展示字段包括 `voiceId`、`voiceName`、`applicationScene`、`mimeType`、`fileSize`、`publicVisible`、`ownerUsername`、`ownerUserId`、`createdAt`。存储路径、对象键、校验和属于实现信息，不在普通用户卡片中暴露。

## 统一异步任务

| 后端接口 | DTO / 返回结构 | 当前 `vs/` | 缺失或问题 | 最终页面 | 状态 |
| --- | --- | --- | --- | --- | --- |
| `GET /api/tasks?page&size` | `PageResult<TaskView>` | 未调用 | 没有任务中心 | 任务中心 | NOT EXPOSED |
| `GET /api/tasks/{id}` | `TaskView` | 未调用 | 六个异步功能把提交响应当最终结果 | 任务中心/各工具 | NOT EXPOSED |
| `POST /api/tasks/{id}/cancel` | `TaskView`；终态幂等返回 | 未调用 | 取消入口缺失 | 任务中心 | NOT EXPOSED |
| `GET /api/tasks/{id}/result` | 成功后返回拥有者隔离的 `Resource` | 未调用 | 结果类型与解析缺失 | 任务中心/各工具 | NOT EXPOSED |

可下载对象结果类型和 MIME：

| 任务类型 | `/result` 内容 | 前端解析方式 |
| --- | --- | --- |
| `ASR_TRANSCRIBE` | `application/json`：`AsrResult(text,fluency,pronunciation,accuracy,segments[])` | JSON |
| `VOICE_NOTE` | `application/json`：`noteId,title,transcribedText,audioFilePath,noteFilePath,message` | JSON |
| `VIDEO_SUBTITLES` | `application/json`：`transcript,subtitles,durationSeconds,timingSource` | JSON |
| `VIDEO_VOICE_SWAP` | `video/mp4` | Blob 预览/下载 |
| `SOUND_CLONE` | `audio/wav` | Blob 播放/下载 |
| `SPEAKING_EVALUATION` | `application/json`：`session_id,fluency,pronunciation,accuracy,correctness_rate,user_speech,mistakes,feedback,history_data` | JSON |
| `PPT_SUMMARY` | `text/plain; charset=UTF-8` | 文本 |

课件任务 `COURSEWARE_CREATE`、`COURSEWARE_OPTIMIZE`、`COURSEWARE_AUDIO`、`COURSEWARE_VIDEO` 的 `resultData` 是项目 ID，不属于 `/result` 允许下载的对象类型；完成后应重新请求项目详情，并从项目下载接口取成果。

## AI 工具、无障碍与口语

| 后端接口 | DTO / 返回结构 | 当前 `vs/` | 缺失或问题 | 最终页面 | 状态 |
| --- | --- | --- | --- | --- | --- |
| `POST /asr/transcribe` | multipart `file,language` → `202 TaskSubmission` | 有表单 | 错把提交响应当识别结果 | AI 工具 / ASR | PARTIAL |
| `POST /speaking_practice/evaluate` | multipart `file,text,mode,sessionId?,language` → `202 TaskSubmission` | 有表单 | 未轮询、未读取 JSON 结果 | AI 工具 / 口语评测 | PARTIAL |
| `GET /speaking_practice/example` | `{example_text,example_audio,scenarios}` | 未调用 | 示范内容缺失 | 口语评测 | NOT EXPOSED |
| `GET /speaking_practice/history` | `{history,total,page,size,hasNext}` | 首页报告做了宽松读取 | 无分页、错误被吞掉 | 学习报告 | PARTIAL |
| `GET /speaking_practice/dialogue/scenarios` | `[{id,title,firstLine}]` | 使用硬编码 3 个场景 | 未读取真实目录 | 情景对话 | PARTIAL |
| `POST /speaking_practice/dialogue/start` | `{session_id,scenario_id,scenario_title,total_turns,current_turn,ai_message}` | 只显示一次文本 | 未保存 session、字段解析不匹配 | 情景对话 | PARTIAL |
| `POST /speaking_practice/dialogue/continue` | `{session_id,scenario_id,current_turn,total_turns,ai_message,is_completed}` | 未调用 | 无多轮闭环；当前后端也不接收用户文本，只推进预设台词 | 情景对话 | NOT EXPOSED |
| `POST /accessibility/read-file` | multipart `file` → `{text,fileName,textLength,message}` | 已接入 | 无 | AI 工具 / 文件朗读 | COMPLETE |
| `POST /accessibility/generate-summary` | `{text}` → `{summary,generatedAt,source}` | 已接入 | 无 | AI 工具 / 学习纪要 | COMPLETE |
| `POST /accessibility/read-ppt` | multipart `file` → `{text,fileName,fileSize,message}` | 已接入 | 无 | AI 工具 / PPT 提取 | COMPLETE |
| `POST /accessibility/voice-note` | multipart `audio,title` → `202 TaskSubmission` | 有表单 | 错把提交响应当笔记；过早刷新列表 | AI 工具 / 语音笔记 | PARTIAL |
| `GET /accessibility/voice-notes` | `{notes:[{fileName,content}],page,size,hasNext,total,message}` | 已接入 | 无分页 | 语音笔记 | COMPLETE |
| `POST /courseware/summary` | multipart `file` → `202 TaskSubmission` | 有表单 | 错把提交响应当摘要 | AI 工具 / 课件摘要 | PARTIAL |
| `POST /video_voice_swap/process` | multipart `video,voiceType,transcript?,subtitles?,includeSubtitles` → `202 TaskSubmission` | 有表单 | 未轮询，提交响应不会生成预览 | AI 工具 / 视频换声 | PARTIAL |
| `POST /video_voice_swap/subtitles` | multipart `video` → `202 TaskSubmission` | 未调用 | 字幕预览入口缺失 | AI 工具 / 视频换声 | NOT EXPOSED |
| `POST /sound_clone/upload` | multipart `prompt_text,prompt_lang,text,text_lang,audioFile` → `202 TaskSubmission` | 有表单 | 错按 Blob 处理 | AI 工具 / 本地声音克隆 | PARTIAL |
| `GET /sound_clone/capabilities` | Provider 能力与本地服务可用性对象 | 未调用 | 状态展示缺失 | 声音克隆 | NOT EXPOSED |
| `POST /sound_clone/aliyun/clone` | `{audioUrl,voicePrefix}` → `{provider,voiceName}` | 未调用 | 阿里云复刻入口缺失 | 声音克隆 | NOT EXPOSED |
| `POST /sound_clone/aliyun/synthesize` | `{text,voiceName}` → MP3 | 未调用 | 复刻音色合成缺失 | 声音克隆 | NOT EXPOSED |

## 课件项目工作台

| 后端接口 | DTO / 返回结构 | 当前 `vs/` | 缺失或问题 | 最终页面 | 状态 |
| --- | --- | --- | --- | --- | --- |
| `POST /courseware/projects` | multipart `file` → `202 TaskSubmission(COURSEWARE_CREATE)` | 未调用 | 项目创建缺失 | 课件工作台 | NOT EXPOSED |
| `GET /courseware/projects?page&size` | `PageResult<ProjectView>` | 未调用 | 项目列表缺失 | 课件工作台 | NOT EXPOSED |
| `GET /courseware/projects/{id}` | `ProjectView` | 未调用 | 详情缺失 | 课件工作台 | NOT EXPOSED |
| `POST /courseware/projects/{id}/optimize` | `{instruction}` → `202 TaskSubmission` | 未调用 | 讲稿优化缺失 | 课件工作台 | NOT EXPOSED |
| `PUT /courseware/projects/{id}/script` | `{script}` → `ProjectView` | 未调用 | 编辑保存缺失 | 课件工作台 | NOT EXPOSED |
| `POST /courseware/projects/{id}/audio` | `{voice,speed,pitch,rhythm}` → `202 TaskSubmission` | 未调用 | 音频生成缺失 | 课件工作台 | NOT EXPOSED |
| `POST /courseware/projects/{id}/avatar` | multipart `avatar` → `ProjectView` | 未调用 | 形象上传缺失 | 课件工作台 | NOT EXPOSED |
| `POST /courseware/projects/{id}/video` | `202 TaskSubmission` | 未调用 | 视频生成缺失 | 课件工作台 | NOT EXPOSED |
| `POST .../{id}/optimize/tasks`、`audio/tasks`、`video/tasks` | 与非 `/tasks` 别名相同 | 未调用 | 前端只采用一组规范入口，避免重复 | 课件工作台 | NOT EXPOSED |
| `GET /courseware/projects/{id}/download/{artifact}` | attachment `Resource` | 未调用 | `artifact` 由当前项目产物约定决定 | 课件工作台 | NOT EXPOSED |

`ProjectView` 字段为 `id,title,fileName,script,revision,voice,speed,pitch,rhythm,audioReady,videoReady,avatarReady,status,errorMessage,createdAt,updatedAt`。当前 Controller 没有修改项目元数据或删除项目接口，因此前端不得伪造这些能力，标记为 `BACKEND GAP`。

## 方言与实时识别

| 后端接口 | DTO / 返回结构 | 当前 `vs/` | 缺失或问题 | 最终页面 | 状态 |
| --- | --- | --- | --- | --- | --- |
| `GET /dialect/voices` | `{provider,dialects,total}`，共 11 个方言音色 | 未调用 | 目录未展示 | TTS / 方言模式 | NOT EXPOSED |
| `POST /dialect/synthesize` | `{text,voice}` → MP3 | 未调用 | 普通合成未接入 | TTS / 方言模式 | NOT EXPOSED |
| `POST /dialect/stream` | `{text,voice}` → 流式 MP3 | 未调用 | 流式合成未接入 | TTS / 方言模式 | NOT EXPOSED |
| `WS /ws/asr/stream` | 首帧 JSON `start(token,language=zh,sampleRate=16000)`；随后二进制 PCM；`stop`；服务端 `ready/partial/final/complete/error` | 只有 `webSocketUrl()` 工具 | 缺页面、采集、协议状态机 | 实时 ASR | NOT EXPOSED |

WebSocket 必须在连接后 5 秒内用 Access Token 鉴权，只支持中文、16 kHz、单声道 PCM。浏览器 `MediaRecorder` 常见的 WebM/Opus 不能直接冒充该协议音频，前端需要 Web Audio API 采样与 PCM16 转换。

## Phase 1 结论与实施顺序

1. 首先实现统一任务 service、轮询 composable 与任务中心，因为六个现有工具当前都停在 `202 TaskSubmission`。
2. `getTaskResult()` 必须按响应 `Content-Type` 区分 JSON、文本、音频、视频和通用 Blob；不能仅依赖任务类型猜测。
3. 任务中心分页使用后端分页；状态/类型过滤明确限制为当前已加载页面。
4. 课件任务完成后刷新 `ProjectView`，而不是调用不支持课件类型的 `/api/tasks/{id}/result`。
5. 情景对话可以完成后端现有“预设多轮推进”闭环，但自由输入/AI 基于输入回复与显式结束接口属于 `BACKEND GAP`。
6. 课件项目删除/改名属于 `BACKEND GAP`。运维 `/actuator`、Prometheus、readiness/liveness 不进入普通用户前端。

## Phase 7 最终覆盖结论

下表是完成 Phase 2–7 后、截至 `360b5ba` 的当前状态。`PASS` 表示已通过自动测试或浏览器响应桩闭环；依赖本机后端、数据库、GPT-SoVITS、FunASR、阿里云、Moonshot 或 FFmpeg 的真实处理结果仍单独标记，不把前端桩验证当成外部服务证明。

| 能力 | 后端 | 前端 | 闭环 | 验证 |
| --- | --- | --- | --- | --- |
| 注册 / 登录 / Refresh Token / 注销 | YES | YES | COMPLETE | PASS（浏览器 + auth 3 项回归） |
| 手机号演示验证码 / 首次登录创建 USER | YES | YES | WORKTREE | 未提交；前端 23/23 与认证定向 22/22 PASS；真实 Redis/MySQL V15 E2E NOT VERIFIED，真实短信 NOT IMPLEMENTED |
| 角色显示 | YES | YES | COMPLETE | PASS（浏览器） |
| 音色列表 / 搜索 / 试听 | YES | YES | COMPLETE | PASS（既有浏览器桩验证） |
| 音色上传 / 修改元数据 / 删除 | YES | YES | COMPLETE | PASS（既有浏览器桩验证） |
| 普通流式 TTS | YES | YES | COMPLETE | BUILD PASS；真实 GPT-SoVITS NOT VERIFIED |
| 管理员任务中心：列表 / 详情 / 取消 / 结果 | YES | YES | COMPLETE | PASS（service 测试 + 角色可见性测试）；普通用户仅显示当前业务任务进度 |
| ASR 上传 → task → JSON 结果 | YES | YES | COMPLETE | PASS（浏览器完整请求链）；真实 FunASR NOT VERIFIED |
| 口语评测 → task → 评分与建议 | YES | YES | COMPLETE | PASS（结果解析测试）；真实 FunASR NOT VERIFIED |
| 语音笔记 → task → 结果 → 列表 | YES | YES | COMPLETE | PASS（统一任务测试）；真实 FunASR NOT VERIFIED |
| 课件摘要 → task → 文本 | YES | YES | COMPLETE | PASS（统一任务测试）；真实 Moonshot NOT VERIFIED |
| 视频字幕 → task → JSON 结果 | YES | YES | COMPLETE | BUILD PASS；真实 FunASR/FFmpeg NOT VERIFIED |
| 视频换声 → task → MP4 预览/下载 | YES | YES | COMPLETE | PASS（结果类型测试）；真实媒体链 NOT VERIFIED |
| 本地声音克隆 → task → WAV | YES | YES | COMPLETE | PASS（结果类型测试）；真实 GPT-SoVITS NOT VERIFIED |
| 课件项目列表 / 创建 / 详情 | YES | YES | COMPLETE | PASS（接口测试）；真实课件处理 NOT VERIFIED |
| 讲稿编辑 / AI 优化 | YES | YES | COMPLETE | PASS（接口测试）；真实 Moonshot NOT VERIFIED |
| 课件音频 / 形象 / 视频 / 成果下载 | YES | YES | COMPLETE | PASS（接口测试）；真实 TTS/FFmpeg NOT VERIFIED |
| 课件项目删除 / 改名 | NO | NO | BACKEND GAP | Controller 无接口 |
| 方言音色目录 / 普通合成 / 流式合成 | YES | YES | COMPLETE | PASS（接口与流读取测试）；真实阿里云 NOT VERIFIED |
| Provider 能力状态 | YES | YES | COMPLETE | PASS（浏览器） |
| 阿里云声音复刻 / MP3 合成 | YES | YES | COMPLETE | PASS（接口测试）；真实阿里云 NOT VERIFIED |
| 情景场景 / 开始 / 多轮推进 | YES | YES | COMPLETE | PASS（接口测试 + 浏览器） |
| 自由文本驱动 AI 对话 / 显式结束 | NO | NO | BACKEND GAP | Controller 无接口 |
| WebSocket 实时 ASR | YES | YES | COMPLETE | PASS（协议/PCM 测试 + 页面）；麦克风与真实阿里云 NOT VERIFIED |
| 口语历史报告 | YES | YES | PARTIAL | 当前页读取；未做完整分页工作台 |
| `/auth/me` / `/admin/auth/me` 独立资料页 | YES | NO | NOT EXPOSED | 登录/刷新响应已满足当前 Header 身份显示 |
| Actuator / Prometheus / readiness / liveness | YES | NO | NOT EXPOSED | 按要求不进入普通用户页面 |

当前工作区前端自动测试：`23/23 PASS`，生产构建：`PASS`；其中手机号登录仅完成源码/自动测试验证。`360b5ba` 阶段的隔离浏览器曾覆盖 12 个导航页，桌面和 390 px 均无页面级横向溢出，干净页面 console 新增错误为 0，并验证 `/auth/register → /auth/login → /auth/logout`、`/asr/transcribe → /api/tasks/{id} → /api/tasks/{id}/result`。手机号页面尚未重新执行浏览器 E2E。

任务 API 本身仍按当前用户名隔离；ADMIN 任务中心只是导航和页面可见性策略，不是跨用户任务管理后台。当前 GitHub Actions 的前端 job 构建历史 `frontend/` 而非 `vs/`，上述 `vs/` 测试、构建和浏览器结果不能用该 CI job 代替。

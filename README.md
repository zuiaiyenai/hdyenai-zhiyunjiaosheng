# 智韵教声

面向教师、学生和内容创作者的教学语音与数字课件处理系统。项目以 Java 业务服务为核心，将文本转语音、语音识别、声音复刻、口语训练、课件生成、视频换声和无障碍学习整合到统一 Web 工作台，并通过身份认证、资源归属校验、异步任务和文件安全机制管理完整处理过程。

## 从一段教学视频开始

假设一段数学课视频里，识别出的字幕把「向量」写成了「项量」。教师可以在生成新语音之前先修正术语。

| 操作 | 在工作台中查看 |
| --- | --- |
| 上传有权使用的教学视频 | 预览识别出的字幕，核对术语和分句 |
| 修订字幕并提交换声任务 | 跟踪处理进度，必要时取消任务 |
| 任务结束 | 成功后下载视频，失败时查看任务状态并排查依赖 |

[本地启动与演示](docs/LOCAL_DEVELOPMENT.md) · [账号认证与资源权限](docs/AUTH_DEMO.md) · 环境检查 `./scripts/check-dev-env.ps1`

使用本地语音服务时，文件识别依赖 FunASR，语音合成依赖 GPT-SoVITS。两者需要单独启动，运行后端前可先检查所选流程的服务依赖。

## 项目亮点

- **教学语音能力集中化：** 提供普通与流式 TTS、文件与实时 ASR、方言合成、声音复刻、口语评测和多轮情景练习。
- **课件生产链路完整：** 支持读取 PPT/PPTX、生成和修订讲稿、生成课件音频与虚拟形象视频，并保留项目状态、版本和成果文件。
- **音视频处理可追踪：** 视频换声支持字幕预览与修订；课件优化、音频和视频等耗时操作通过异步任务暴露进度、结果、失败和取消状态。
- **认证授权链完整：** 支持密码与手机号验证码登录，使用短期 Access Token、可轮换 Refresh Token、BCrypt、登录/刷新限流和 USER/ADMIN 两级角色；Refresh Token 仅以 SHA-256 哈希保存，浏览器 Cookie 使用 `HttpOnly` 与 `SameSite=Strict`。
- **数据库持久化：** MySQL 与 Flyway 是后端必需基础设施；Redis、GPT-SoVITS、FunASR、Moonshot/Kimi 和阿里云 NLS 按各自功能边界接入。
- **具备运维入口：** 仓库提供 Flyway、Actuator、Prometheus、Docker Compose、CI 与生产门禁脚本；生产结论仍须以目标环境实测为准。

## 一、总体架构

```mermaid
flowchart TB
    U["教师 / 学生 / 内容创作者"] --> WEB["Nginx :8080 托管 vs/dist"]
    WEB --> API["Spring MVC REST / 文件接口"]
    WEB --> WS["WebSocket 流式 ASR"]
    API --> AUTH["Access/Refresh Token / BCrypt / USER-ADMIN"]
    WS --> AUTH
    AUTH --> CORE["语音、口语、课件、视频、无障碍服务"]
    CORE --> TASK["异步任务 / 状态 / 超时 / 取消"]
    CORE --> DB[("MySQL<br/>长期业务数据")]
    CORE --> CACHE[("Redis<br/>缓存与短期会话")]
    CORE --> FS[("本地目录 / Docker 卷<br/>上传文件与媒体成果")]
    CORE --> GSV["GPT-SoVITS"]
    CORE --> FASR["FunASR"]
    CORE --> KIMI["Moonshot / Kimi"]
    CORE --> NLS["阿里云 NLS"]
    CORE --> MEDIA["FFmpeg / ffprobe"]
```

### 核心职责边界

| 组件 | 主要职责 | 边界说明 |
| --- | --- | --- |
| Vue/Vite Web 前端 | 登录、录音、上传、播放、编辑、状态查询和结果展示 | `vs/` 是正式源码，Nginx 在 `127.0.0.1:8080` 托管 `vs/dist`；Spring Boot 8081 仅提供 API/WS |
| Spring Boot 应用 | 鉴权、业务编排、用户隔离、任务状态、错误处理和外部调用 | 外部 AI 或语音服务不拥有本地业务状态 |
| MySQL | 用户、声音、练习历史、课件项目和任务等长期数据 | 必需依赖；连接失败时应用启动失败或数据库请求明确失败 |
| Redis | 音色缓存、短期情景对话会话和手机号验证码/冷却窗口 | 缓存与对话可降级；手机号验证码当前直接依赖 Redis |
| 文件目录或持久卷 | 受控上传文件及音视频成果 | 访问须经过类型、归属和路径校验 |
| 外部 AI/语音服务 | 合成、识别、复刻和文本生成 | 未配置或不可用时，只影响依赖它的功能 |

## 二、完整业务链路

```mermaid
flowchart LR
    START["访问系统"] --> LOGIN{"是否已登录"}
    LOGIN -->|否| AUTH["注册或登录"]
    LOGIN -->|是| WORK["教学工作台"]
    AUTH --> WORK
    WORK --> VOICE["声音库与语音合成"] --> VRESULT["播放或下载语音"]
    WORK --> SPEAK["口语评测与情景对话"] --> SRESULT["评分、反馈与历史"]
    WORK --> COURSE["课件项目"] --> SCRIPT["提取 / 生成 / 修订讲稿"]
    SCRIPT --> MEDIA["生成音频或视频任务"] --> POLL["查询进度、取消或下载"]
    WORK --> VIDEO["视频字幕与换声"] --> PREVIEW["预览并修订字幕"] --> SWAP["下载换声视频"]
    WORK --> ACCESS["无障碍学习"] --> ARESULT["文本朗读、PPT 读取、语音笔记与纪要"]
```

耗时流程遵循“提交任务—返回任务编号—查询状态—获取结果”。课件项目完成状态使用 `SUCCEEDED`，通用异步任务完成状态使用 `SUCCESS`，调用方不能混用。

## 三、核心模块

| 模块 | 主要能力 |
| --- | --- |
| 用户与认证 | 注册、密码登录、手机号演示验证码登录、刷新、注销、当前用户、USER/ADMIN 授权、BCrypt 和登录/刷新限流 |
| 声音库 | 公共与私有音色列表、搜索、上传、修改、删除和试听 |
| TTS 与方言 | 普通与流式 WAV、方言与流式 MP3 |
| ASR | 音频文件转写、WebSocket PCM 流式识别 |
| 声音复刻 | 本地 GPT-SoVITS 复刻、阿里云复刻与音色合成 |
| 口语练习 | 示例文本、语音评测、历史记录、多轮情景对话 |
| 课件项目 | PPT 摘要、讲稿生成与编辑、音频/头像/视频生成、成果下载 |
| 视频换声 | 字幕预览与修订、语音重建、视频合成 |
| 无障碍学习 | 文本朗读、PPT 读取、语音笔记和学习纪要 |
| 异步任务 | 去重、容量限制、进度、超时、取消和结果管理 |
| 运维监控 | Actuator 健康检查、Prometheus 指标、外部依赖就绪状态 |

当前接口文档覆盖 55 个规范 REST 方法—路径组合；后端另保留 7 个 `/user/*` 认证兼容映射，并提供 `/ws/asr/stream` WebSocket 与 Actuator 管理端点。请求参数、认证、响应示例和错误码见[接口文档](05-智韵教声-接口文档.md)。手机号验证码当前直接返回 `mockCode`，仅用于本地演示，不是短信网关实现。

## 四、设计思想

1. **服务端身份可信：** 受保护接口以 Access Token 解析出的 `userId`、用户名和角色为准；注册请求不能自授 ADMIN。
2. **业务编排与外部能力分离：** Spring Boot 管理用户、任务和文件，外部服务只提供受控能力。
3. **长期数据与短期状态分离：** MySQL 保存长期记录，Redis 只用于缓存与可丢弃会话。
4. **耗时操作状态化：** 媒体和 AI 任务提供进度、超时、取消与结果查询。
5. **文件访问最小化：** 上传经过扩展名、MIME、内容特征、大小和存储路径检查。
6. **失败必须可见：** 外部服务或媒体处理失败时返回可诊断错误，不用静态数据冒充成功。
7. **开发与生产证据分离：** 源码、Mock、Compose 配置和本机冒烟不能单独证明生产可用或容量上限。

## 五、技术栈

| 层次 | 技术 |
| --- | --- |
| 后端与接口 | Java 17、Spring Boot 3.4.1、Spring MVC、WebFlux、WebSocket、Bean Validation |
| AI 接入 | Spring AI 1.0.3、Moonshot/Kimi |
| 数据访问 | MyBatis、MySQL、Flyway |
| 缓存与会话 | Spring Data Redis、进程内降级实现 |
| 认证与安全 | Auth0 Java JWT、Refresh Token rotation/replay detection、BCrypt、USER/ADMIN、登录/刷新限流、上传安全校验 |
| 语音能力 | GPT-SoVITS、FunASR、阿里云 NLS |
| 文档与媒体 | Apache POI、FFmpeg、ffprobe |
| 可观测性 | Spring Boot Actuator、Micrometer、Prometheus |
| 构建与部署 | Maven、Docker、Docker Compose、GitHub Actions |
| 前端交付 | Vue 3、Vite、pnpm、Windows Nginx |

## 六、项目结构

```text
.
├─ src/main/java/com/a09/tts/       # Controller、Service、Mapper、Repository、安全与配置
├─ src/main/resources/
│  ├─ static/                       # 历史静态产物（后端已停止对外映射）
│  └─ db/migration/                 # Flyway 数据库迁移
├─ vs/                              # 正式 Vue 3 / Vite 前端源码与 pnpm 锁文件
├─ scripts/                         # FunASR、验证、负载冒烟和运维脚本
├─ ops/                             # 生产门禁、备份恢复与故障演练工具
├─ deploy/                          # 部署配置
├─ config/                          # 本地配置示例
├─ docs/                            # 运行、测试和验证资料
├─ docker-compose.yml               # MySQL、Redis、后端及可选监控
├─ Dockerfile                       # 后端镜像
├─ launch.ps1                       # Windows 启动入口
├─ RUN.md                           # 完整运行指南
└─ pom.xml                          # Maven 配置
```

## 七、快速启动

### 7.1 环境要求

JDK 17、Maven 3.9+；Compose 模式还需要 Docker Engine 与 Docker Compose v2。只有运行仓库内 FunASR 服务时才需要 Python 3.12 和本地模型。

### 7.2 本地启动

```powershell
Copy-Item config/application-local.yml.example config/application-local.yml
./launch.ps1
```

填写 MySQL 与 JWT 配置，或提供 `DB_HOST`、`DB_PORT`、`DB_NAME`、`DB_USERNAME`、`DB_PASSWORD`、`JWT_SECRET` 等环境变量。首次连接全新空库时，Flyway 会自动迁移；应用不创建默认用户，首次使用需注册。MySQL 不可连接时启动会失败，不会切换到内存存储。

后端启动后按 [本地开发与演示启动](docs/LOCAL_DEVELOPMENT.md) 构建并启动 Nginx，浏览器统一访问 <http://127.0.0.1:8080>。8081 是 API/WS 端口，不再作为页面入口。

### 7.3 Docker Compose

```powershell
Copy-Item .env.example .env
docker compose config
docker compose up --build -d
docker compose ps
```

先将 `.env` 中的数据库、Redis 和 JWT 占位值替换为本地随机值。Compose 启动 MySQL、Redis 和后端；GPT-SoVITS 与 FunASR 默认仍是宿主机外部服务。

### 7.4 构建与测试

```powershell
mvn test
mvn -DskipTests package
```

MySQL、Redis、Python ASR、可观测性、负载冒烟和生产门禁的完整说明见[运行指南](RUN.md)。

## 八、外部能力配置

| 功能 | 默认地址或主要配置 | 未配置时的影响 |
| --- | --- | --- |
| GPT-SoVITS TTS / 本地复刻 | `http://127.0.0.1:9880/tts` | 对应合成或复刻不可用 |
| FunASR 文件识别 | `http://127.0.0.1:9977/asr` | 依赖识别的流程不可用 |
| Moonshot/Kimi | `moonshot.api.key` | 讲稿优化、摘要或纪要不可用 |
| 阿里云 NLS | `ALIYUN_NLS_APP_KEY`、`ALIYUN_AK_ID`、`ALIYUN_AK_SECRET` | 方言、云端复刻或相应流式识别不可用 |
| Redis | `REDIS_ENABLED` 及连接配置 | 音色不缓存，短期会话退回进程内保存 |

配置或接口存在只表示仓库具备接入能力，不代表相应外部服务当前已经可用。

## 九、项目文档

- [需求说明书](03-智韵教声-需求说明书.md)：项目范围、角色、功能与非功能需求、验收标准
- [概要设计文档](04-智韵教声-概要设计文档.md)：系统边界、分层、模块、数据、安全与部署设计
- [接口文档](05-智韵教声-接口文档.md)：REST、文件、音频流、WebSocket、认证、状态和错误约定
- [运行指南](RUN.md)：本地启动、数据库、Redis、Python ASR、Compose、CI 与生产门禁
- [认证演示](docs/AUTH_DEMO.md)：USER/ADMIN、Access/Refresh Token、资源所有权和现场验证顺序
- [前后端覆盖矩阵](docs/FRONTEND_BACKEND_COVERAGE_MATRIX.md)：`vs/` 当前页面、接口闭环、后端缺口与验证边界
- [2026-09-17 认证验证报告](FCTTS_DIFFERENTIAL_REVIEW_2026-09-17.md)：Refresh rotation、replay、MySQL/Flyway、Redis 与本地 HTTP 证据

## 十、前端源码状态

`vs/` 包含正式 Vue 3 / Vite 源码、锁文件和 12 个导航页面，已接入用户名注册/密码登录、手机号演示验证码登录、刷新/注销、声音库、异步媒体、课件工作台、方言/复刻、情景对话和实时 ASR。任务中心仅向 ADMIN 显示，普通用户在各业务页面查看本人当前任务进度；学习报告仍是部分闭环，接口无数据时会保留页面默认示例值。

使用 `pnpm install --frozen-lockfile`、`pnpm test` 和 `pnpm run build` 可生成 `vs/dist`。本地演示由 Nginx `127.0.0.1:8080` 统一提供页面、API 代理和 WebSocket 代理；`src/main/resources/static` 仅为历史资源，不再由 Spring Boot 8081 对外提供。当前 GitHub Actions 的前端 job 仍构建 `frontend/` 而不是 `vs/`，因此现有 CI 不能作为 `vs/` 已通过的证据。

## 十一、配置安全

真实数据库密码、Redis 密码、JWT Secret、Moonshot Key 和阿里云凭据只能通过环境变量或 Git 忽略的本地配置提供。仓库中的 `.env.example` 与配置示例只保留占位值，README、日志和提交记录不得写入真实凭据。

生产环境还应使用强随机密钥、HTTPS/WSS、受限 CORS、独立管理端口、最小化 Actuator 暴露和具有最小权限的上传目录。

## 十二、验证与生产边界

仓库提供自动化测试、打包、Compose healthcheck、Actuator、Prometheus、轻量负载冒烟、备份恢复与故障演练脚本，但：

- 单元测试或 Mock 通过，不等于真实外部服务联调通过；
- `docker compose config` 成功，不等于容器已启动并健康；
- 本机短时冒烟不是生产容量基准，不能外推 QPS 或 P95/P99；
- 历史 CI 不能证明当前未推送修改已经通过；
- 当前 CI 的前端 job 未构建正式 `vs/`，不能据此证明当前演示前端可复现；
- 完整发布结论必须来自目标版本在目标 Linux、MySQL、Redis、媒体工具和真实外部服务上的实际门禁；
- 本机前后端构建与冒烟通过仍不等于目标生产环境部署验证。

截至 2026-09-17 的本地验证证明了 Refresh Token、MySQL/Flyway、Redis、Spring Boot 与 Nginx 认证链。2026-09-18 当前未提交工作区的 `vs/` 自动测试为 23/23、生产构建通过，手机号认证定向 Java 测试为 22/22；手机号浏览器 E2E、V15 真实 MySQL 迁移、真实 Redis 链和短信发送均未由这些结果证明。HTTPS、目标生产部署、多实例、云数据库、外部 AI/OSS 和真实媒体全链路仍为 `NOT VERIFIED`，本仓库不宣称已经完成公网生产发布或容量认证。

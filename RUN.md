# 智韵教声运行指南

## 最快启动

后端可通过 IDEA 的共享 `TtsApplication (dev)` 配置启动，也可在 PowerShell 中运行：

```powershell
.\launch.ps1
```

- 启动前必须存在 `config/application-local.yml`，其中提供 MySQL 与 JWT 配置。
- 缺少配置或 MySQL 不可连接时启动失败，不会切换到内存存储。

`launch.ps1` 负责后端，不等于完整 Web 工作台已经启动。日常开发/演示应按 [本地开发与演示启动](docs/LOCAL_DEVELOPMENT.md) 启动 MySQL/Redis、后端和前端；统一页面入口是 http://127.0.0.1:8080，后端 API/WS 端口为 8081。

需要安装 JDK 17 和 Maven 3.9+，并确保 `java`、`mvn` 命令已加入 PATH。

## 在 IDEA 中运行

1. 用 IDEA 打开项目根目录，并以 Maven 项目加载 `pom.xml`。
2. Project SDK 选择 JDK 17。
3. 复制并填写 `config/application-local.yml.example`，使用仓库中的 `TtsApplication (dev)` 运行配置启动 `com.a09.tts.TtsApplication`。

IDEA 启动同样必须能连接 MySQL。需要 Redis 时，在 IDEA 的 Run Configuration → Environment variables 中加入：

```text
REDIS_ENABLED=true;REDIS_HOST=127.0.0.1;REDIS_PASSWORD=你的Redis密码;REDIS_DATABASE=9
```

## MySQL 与 Flyway

先在 MySQL 中创建数据库：

```sql
CREATE DATABASE IF NOT EXISTS zhiyunjiaos
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;
```

复制：

```text
config/application-local.yml.example
```

并重命名为：

```text
config/application-local.yml
```

可以直接使用环境变量配置数据库和 JWT：

```powershell
$env:DB_HOST='127.0.0.1'
$env:DB_PORT='3306'
$env:DB_NAME='zhiyunjiaos'
$env:DB_USERNAME='你的MySQL用户名'
$env:DB_PASSWORD='你的MySQL密码'
$env:JWT_SECRET='至少32位的随机字符串'
$env:JWT_ACCESS_TOKEN_EXPIRATION_SECONDS='1800'
$env:JWT_REFRESH_TOKEN_EXPIRATION_SECONDS='604800'
.\launch.ps1
```

该本地配置已被 `.gitignore` 忽略，不会提交密码或密钥。
也可以在本地配置文件中填写同名 Spring 配置。

Flyway 会在第一次连接全新空库时自动执行
`src/main/resources/db/migration` 下的迁移，创建项目所需表结构；后续启动只校验并执行新增版本。
不会自动创建管理员或其他默认用户。首次使用可通过 `/auth/register` 创建 USER，或在演示模式下通过手机号验证码首次登录自动创建 USER；ADMIN 只能通过受控数据库流程授予，客户端提交 `role` 或 `permission` 不会完成提权。

已有表但没有 `flyway_schema_history` 的旧数据库默认会拒绝自动迁移。请先备份并确认其结构与
`V1__init_schema.sql` 一致，再仅为首次受控启动设置
`FLYWAY_BASELINE_ON_MIGRATE=true`；成功生成历史记录后立即取消该变量。

启动后端：

```powershell
.\launch.ps1
```

MySQL 是唯一业务持久化来源。用户、Refresh Token、声音元数据、口语历史、课件项目、异步任务、对象元数据和文件清理队列都写入数据库；数据库不可用时不会返回伪造成功结果。

## 可选功能

这些服务未配置时只影响对应功能，不影响基础页面和登录：

| 功能 | 默认地址或配置 |
|---|---|
| TTS 语音合成 | `http://127.0.0.1:9880/tts` |
| ASR 语音识别 | `http://127.0.0.1:9977/asr` |
| 阿里云方言合成 | `ALIYUN_NLS_APP_KEY`、`ALIYUN_AK_ID`、`ALIYUN_AK_SECRET` |
| 阿里云声音复刻 | 上述三项；参考音频须为公网可访问的 HTTPS URL |
| GPT-SoVITS 声音克隆 | `http://127.0.0.1:9880/tts`，启动脚本会自动检测并启动 |
| Moonshot/Kimi | 在本地配置中填写 `moonshot.api.key` |

### 阿里云 NLS Token 自动刷新

NLS Token 只有约 36–48 小时有效期，不能配置为永久 Token。项目会使用 RAM
AccessKey 调用 `CreateToken`，缓存结果并在过期前 5 分钟自动刷新：

```powershell
$env:ALIYUN_NLS_APP_KEY='你的 AppKey'
$env:ALIYUN_AK_ID='RAM 用户 AccessKey ID'
$env:ALIYUN_AK_SECRET='RAM 用户 AccessKey Secret'
.\launch.ps1
```

配置 RAM AccessKey 后不需要再设置 `ALIYUN_NLS_TOKEN`。该变量仅用于没有
AccessKey 时临时兼容手工 Token。不要把 AccessKey 写入仓库或提交到 Git。

## Redis（基础功能可选，手机号登录必需）

Redis 用于缓存音色列表、保存 30 分钟的多轮对话会话，并保存手机号验证码及发送冷却窗口。音色缓存与对话会话未启用 Redis 时可使用进程内降级，但手机号验证码服务直接依赖 Redis；Redis 不可连接时应改用密码登录，不能把手机号登录标记为可用。

当前手机号验证码是本地演示实现：`POST /auth/phone/code` 会把 6 位验证码直接放在响应 `mockCode` 中，默认有效 120 秒、同一手机号 60 秒内不可重复获取。它没有发送真实短信，生产前必须替换为短信通道，并停止向客户端返回验证码。

可使用Docker启动Redis：

```powershell
docker run -d --name zhiyun-redis -p 6379:6379 redis:7-alpine
```

然后在 `config/application-local.yml` 中配置：

```properties
app.redis.enabled=true
spring.data.redis.host=127.0.0.1
spring.data.redis.port=6379
spring.data.redis.password=
spring.data.redis.database=9
```

也可以通过环境变量启用：

```powershell
$env:REDIS_ENABLED='true'
$env:REDIS_HOST='127.0.0.1'
$env:REDIS_PASSWORD='你的Redis密码'
$env:REDIS_DATABASE='9'
.\launch.ps1
```

## 验证命令

```powershell
mvn -o test
mvn -o package
Set-Location vs
pnpm install --frozen-lockfile
pnpm test
pnpm run build
```

首次下载 Maven 依赖时去掉 `-o`。前端测试和构建只验证 `vs/` 源码与本地 Node/pnpm 环境，不代表真实外部语音服务已经联调。

## Docker Compose

要求 Docker Engine 与 Docker Compose v2。先创建本地环境文件：

```powershell
Copy-Item .env.example .env
```

将 `.env` 中的数据库、Redis 和 JWT 占位值替换为本地随机值，然后执行：

```powershell
docker compose config
docker compose up --build -d
docker compose ps
```

Compose 会启动 MySQL、Redis 和后端，三者都有 healthcheck，数据库、Redis 和上传目录使用持久卷。停止服务：

```powershell
docker compose down
```

只有明确需要删除本地容器数据时才使用 `docker compose down -v`。

## Python ASR

推荐 Python 3.12。创建干净环境并安装仓库中实际使用的依赖：

```powershell
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install --upgrade pip
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe -m pytest -q scripts/test_asr_server.py
```

启动服务需要提前准备 FunASR 模型目录：

```powershell
.\.venv\Scripts\python.exe scripts\asr_server.py --model-root D:\models\funasr
```

`--model-root` 下必须包含代码中列出的 ASR、VAD 和标点模型。依赖安装和单元测试不下载模型；服务加载测试需要模型文件，缺少时应标记为外部前置条件未满足。

## 前端工程状态

`vs/` 是本地开发和 Nginx 演示所使用的正式 Vue 3/Vite 前端，包含 `package.json`、`pnpm-lock.yaml`、组件源码、自动测试和构建配置。`pnpm run dev` 提供 Vite/HMR；`scripts/start-web.ps1` 和 `build-and-deploy.bat` 以锁文件安装依赖、构建 `vs/dist`，并在部署前保留旧 Nginx 页面备份。

`src/main/resources/static` 与 `frontend/` 是历史前端资产，不是当前 Nginx 演示入口。不要把旧 bundle 或旧 `frontend/` 构建结果当成 `vs/` 的当前页面证据。

## CI

`.github/workflows/ci.yml` 分别验证：

- Java 全量测试与打包；
- Python 依赖安装与 pytest；
- Docker Compose 配置解析与后端镜像构建。
- Linux Compose、Redis/MySQL 故障恢复、短时负载、备份销毁恢复和持久化检查。

当前 `frontend` job 仍以 `frontend/` 为工作目录并上传 `frontend/dist`，没有构建正式 `vs/`。因此只有本地执行 `cd vs; pnpm test; pnpm run build` 或后续将 CI 切换到 `vs/` 后的成功记录，才能证明当前前端源码通过自动门禁。

## 基础负载冒烟测试

`scripts/load_smoke.py` 仅使用 Python 标准库，用于在可控环境中重现轻量 HTTP 负载测试。非健康检查场景需通过环境变量提供专用测试账号：

```powershell
$env:LOAD_TEST_USERNAME='load-test-user'
$env:LOAD_TEST_PASSWORD='replace-with-local-test-password'
python scripts\load_smoke.py --base-url http://127.0.0.1:8081 --scenario login --requests 50 --concurrency 5
python scripts\load_smoke.py --base-url http://127.0.0.1:8081 --scenario voices --requests 200 --concurrency 20
python scripts\load_smoke.py --base-url http://127.0.0.1:8081 --scenario task --task-id <task-id> --requests 200 --concurrency 20
```

输出包含状态码分布、成功率、吞吐量以及 p50/p95/p99 延迟。这是本机短时冒烟数据，不能替代持续压测或用于外推生产容量。

## Production Gate / Phase 9

Keep the application and management ports separate in production. The Docker management port is 9091 and exposes only health, info, and Prometheus.

- `/actuator/health/liveness` reports process liveness.
- `/actuator/health/readiness` includes database, Redis, GPT-SoVITS, and FunASR readiness.
- `/actuator/prometheus` exports Prometheus text metrics.
- `fctts_external_service_up{service="gpt-sovits|funasr"}` reports external speech service availability.

Set `EXTERNAL_SERVICES_REQUIRED=true` for the production gate. It remains false by default so missing speech services do not block backend development; this setting does not make MySQL optional.

~~~powershell
Copy-Item .env.example .env
docker compose --profile observability config
docker compose --profile observability up --build -d
docker compose --profile observability ps
~~~

Prometheus binds only to host `127.0.0.1:9090`. Linux Compose maps `host.docker.internal` through `host-gateway` so the backend container can reach host GPT-SoVITS and FunASR services.

Run the live dependency and metrics probe:

~~~powershell
python scripts\production_gate.py probe --management-url http://127.0.0.1:9091 --tts-url http://127.0.0.1:9880/tts --asr-health-url http://127.0.0.1:9977/health --output target/phase9/production-probe.json
~~~

Run the bounded stability gate with a dedicated test account:

~~~powershell
$env:LOAD_TEST_USERNAME='load-test-user'
$env:LOAD_TEST_PASSWORD='replace-with-local-test-password'
python scripts\production_gate.py stability --base-url http://127.0.0.1:8081 --scenario mixed --duration-seconds 1800 --concurrency 20 --min-requests 1000 --max-error-rate 0.005 --output target/phase9/stability.json
~~~

The MySQL backup script passes passwords through `MYSQL_PWD`, not process arguments. Restore verification accepts only a dedicated `tts_restore_verify_` schema and removes it in the cleanup path.

~~~powershell
python scripts\mysql_backup.py backup --output D:\backups\fctts.sql
python scripts\mysql_backup.py verify --backup D:\backups\fctts.sql
~~~

Required variables are `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, and `DB_PASSWORD`. Optional administrator variables are `DB_ADMIN_USERNAME` and `DB_ADMIN_PASSWORD`. Set `MYSQL_CLIENT` and `MYSQLDUMP_CLIENT` when the clients are not on PATH.

The Docker fault drill stops and restores Redis/MySQL. Run it only against an explicitly isolated Compose project:

~~~powershell
python scripts\docker_fault_drill.py --project-name fctts-phase9-drill --compose-file docker-compose.yml --confirm-isolated-stack
~~~

The drill checks that overall health/readiness goes down while liveness stays UP and restores services in `finally`. Never run it against a shared or production Compose project.

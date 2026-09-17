# 本地开发与演示启动

本项目保留两种互不冲突的前端方式：修改代码时使用 Vite 热更新，日常运行/演示时使用 Windows nginx 托管生产构建，并由 IntelliJ IDEA 直接运行 Spring Boot。

## 前端开发模式

首次安装依赖：

```powershell
cd D:\code\fctts-main5\vs
pnpm install --frozen-lockfile
```

日常开发：

```powershell
cd D:\code\fctts-main5\vs
pnpm run dev
```

访问 `http://127.0.0.1:5173`。Vite 将 `/api/*` 去掉 `/api` 后转发到 `127.0.0.1:8081`，将 `/ws/*` 保留完整路径转发到同一后端，源码修改由 HMR 即时刷新。

## nginx 运行/演示模式

现有 nginx 目录为 `D:\code\webaicode\nginx-1.22.0-web`。修改前端后双击根目录 `build-and-deploy.bat`，脚本会在构建成功后备份旧 `nginx/html`、部署 `vs/dist`，并在 nginx 已运行时 reload。

启动时双击根目录 `start-nginx.bat`，或直接双击 nginx 目录中的 `nginx.exe`；正式入口是 `http://127.0.0.1:8080`，无需启动 Vite。

## 一次性准备

1. 复制 `config/dev-infra.env.example` 为 `config/dev-infra.env`，替换所有占位值。
2. 如果还没有 `config/application-local.yml`，复制 `config/application-local.yml.example` 并配置本地 AI 凭据。
3. `dev` profile 会同时读取上述两个本地文件；它们均被 Git 忽略，不得提交。

## 四步启动

1. 启动 GPT-SoVITS `127.0.0.1:9880` 和 FunASR `127.0.0.1:9977`。
2. 执行 `./scripts/start-infra.ps1`，然后在 IDEA 运行共享配置 `TtsApplication (dev)`。
3. 后端 `8081` 与 Management `9091` 就绪后，双击 `start-nginx.bat`，或直接双击 `D:\code\webaicode\nginx-1.22.0-web\nginx.exe`。
4. 打开 `http://127.0.0.1:8080`。

统一检查：

```powershell
./scripts/check-dev-env.ps1
```

## 停止

```powershell
cd D:\code\webaicode\nginx-1.22.0-web
./nginx.exe -s quit
cd D:\code\fctts-main5
./scripts/stop-infra.ps1
```

停止基础设施只停止本项目 dev-infra 容器，不删除 MySQL/Redis 持久卷。IDEA 中的 Spring Boot 由开发者在 IDEA 内停止。

## 请求路径

- Web：`http://127.0.0.1:8080`
- REST/HTTP streaming：浏览器请求 `/api/...`，nginx 去掉入口 `/api` 后转发至 `127.0.0.1:8081`
- WebSocket：浏览器请求 `/ws/...`，nginx保留完整路径转发至 `127.0.0.1:8081`
- Management：仅 `http://127.0.0.1:9091/actuator/...`，不经过 nginx

生产 Compose、双 Backend、Prometheus、CI、故障演练和 production gate 保持独立；本流程不以本地验证替代生产验证。

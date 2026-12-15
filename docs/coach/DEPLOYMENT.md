# 本机部署和验收

工作目录为 D:\code\fctts-main5。Java 使用 JDK 17 和 IDEA 的 TtsApplication (dev)。Python 使用 3.12 与自己的虚拟环境。Vue 的生产构建位于 vs/dist。应用数据库为本机 3309 的 zhiyunjiaos，Java 启动时使用项目 Flyway。首次在已有库部署先备份并核对迁移历史。

### Agent

```powershell
py -3.12 -m venv coach_agent/.venv
& ./coach_agent/.venv/Scripts/python.exe -m pip install -r coach_agent/requirements.txt
& ./coach_agent/.venv/Scripts/python.exe coach_agent/run_local.py
```

已有虚拟环境可直接执行最后一行。PyCharm 解释器选择 coach_agent/.venv/Scripts/python.exe，运行脚本 coach_agent/run_local.py；可在 retrieve 或 generate_report 下断点。Agent 默认只监听 127.0.0.1:8094，健康检查为 /health。健康检查证明进程就绪，真实模型可用性通过计费调用验证。

| 配置 | 使用方与说明 |
| --- | --- |
| MOONSHOT_API_KEY、MOONSHOT_BASE_URL、MOONSHOT_MODEL | Python 推理配置。使用账号已授权模型及官方 HTTPS v1 地址；本机 launcher 可读取既有受保护的项目配置 |
| COACH_SERVICE_TOKEN | Java 与 Python 使用同一个随机服务凭据，放入受忽略的 config/.env.coach 或分别注入进程 |
| COACH_JAVA_URL | Python 回查 Java，默认 http://127.0.0.1:8081 |
| COACH_AGENT_URL / COACH_AGENT_PORT | Java 调 Agent 的地址 / 本机 launcher 监听的端口，端口改变时同步配置 |
| COACH_RABBIT_PASSWORD | 独立 broker 账号 coach 的初始密码，vhost 为 coach；本机配置已生成，首次建卷时生效 |
| COACH_RABBIT_PORT / COACH_RABBIT_MANAGEMENT_PORT | 默认 loopback 5678 / 15678 |
| COACH_REPORTS_ENABLED | 在 Java 进程设为 true 时启用发布器和消费者。默认关闭，待处理事件保留在库中 |

### VMware 专用 RabbitMQ

本机使用 VMware Workstation 中的 FcttsCoachRabbit。虚拟机文件位于 D:\VMware\FcttsCoachRabbit\FcttsCoachRabbit\FcttsCoachRabbit.vmx。来宾为 Ubuntu Server 24.04，分配 2 核、2 GiB 内存、20 GB 稀疏磁盘和 VMnet8 NAT。Docker Engine 29.1.3 和 Compose 2.40.3 安装在来宾内。Windows 运行 Java、Agent、Nginx 和 3309 MySQL。

在项目根目录运行下面的命令可在宿主机重启后恢复 broker 和 SSH 转发。脚本会查询 VMware Tools 获取当前来宾地址，已在运行的服务可重复执行。

```powershell
cd D:\code\fctts-main5
& ./coach_agent/.venv/Scripts/python.exe coach_agent/vm_broker.py start
```

来宾内的 Compose 项目 fctts-coach 仅包含 RabbitMQ，使用命名卷 fctts-coach_coach_rabbit_data。Docker 随来宾启动，容器配置 restart: unless-stopped。Windows 访问 AMQP 使用 127.0.0.1:5678，管理页为 http://127.0.0.1:15678。broker 的两个端口在来宾也只绑定回环；Windows 通过专用 SSH 密钥与固定主机公钥转发。本机首次分配的来宾地址为 VM_HOST。

启动脚本向来宾发送 Compose 文件和三个 COACH_RABBIT_* 参数。本地受忽略的 config/.env.coach 保存 broker 密码和 COACH_REPORTS_ENABLED=true。关闭 Windows 后重新运行启动脚本可恢复转发。虚拟机移动时可设置 COACH_VM_PATH。Windows 用户的 .ssh 目录保存 fctts-coach-vm 身份文件与 fctts-coach-known-hosts 主机公钥记录，固定别名为 fctts-coach-rabbit-vm。若重建虚拟机，需要先从新来宾控制台核实其主机公钥，再更新该专用记录。

本次从现有 Ubuntu OVA 创建独立磁盘，VMware 验证了镜像清单。RabbitMQ 为 4.2.9。来宾直连 Docker Hub 失败后，使用 Docker Hub 官方 amd64 清单摘要，从 AWS Public ECR 的 Docker Official Images 副本拉取并复用项目标签。此次摘要为 sha256:80b734eee447186a8cf25213ab1991fbea90771b6facfacf8af3bf1e68a0c796，后续升级先重新核对官方摘要。

### 工作台

在已有虚拟环境启动 coach_agent/run_local.py，在 IDEA 运行 TtsApplication (dev)，然后在另一个 PowerShell 中运行项目已有的 ./scripts/start-web.ps1。Nginx 直接提供 vs/dist，入口为 http://127.0.0.1:8080/#coach。浏览器使用 /api 路径；更换浏览器端口时将精确 Origin 配进项目 CORS 白名单。

### 可复跑验收

```powershell
mvn -o -q -DskipTests package
npm --prefix vs run build
$env:PYTHONUTF8='1'
$env:COACH_VERIFY_MYSQL_DEFAULTS='D:/MySQL84-Local/voice/admin-client.ini'
& ./coach_agent/.venv/Scripts/python.exe coach_agent/verify_stack.py
& ./coach_agent/.venv/Scripts/python.exe coach_agent/verify_report.py
```

两个脚本使用专用 3309 上随机的隔离数据库并清理自身夹具。verify_report.py 用真实 Kimi 和 MySQL 核验报告及引用，作为可独立运行的组件测试。浏览器验收额外安装 requirements-browser.txt，需要本机 Edge 和项目 Windows Nginx。它使用全新浏览器上下文。

```powershell
$env:COACH_VERIFY_NGINX='1'
& ./coach_agent/.venv/Scripts/python.exe coach_agent/verify_stack.py
```

真实自动复盘与故障演练分别运行以下命令。故障脚本在同一专用虚拟机上创建随机命名的第二套 Compose 项目、卷和端口，使用独立测试库，结束时只清理自己的夹具。真实推理会消耗账号额度。

```powershell
$env:COACH_VERIFY_REPORT='1'
& ./coach_agent/.venv/Scripts/python.exe coach_agent/verify_stack.py
$env:COACH_VERIFY_VMWARE='1'
& ./coach_agent/.venv/Scripts/python.exe coach_agent/verify_broker.py
```

实际验收结果见 [TEST_REPORT.md](TEST_REPORT.md)。

### 分别检查历史授权和报告页面

运行 verify_report.py --history-only 可单独验证九轮上下文、旧句查询、用户隔离与授权过期，不消耗模型额度。在 COACH_VERIFY_NGINX=1 的测试环境中设置 COACH_VERIFY_DIRECT_REPORT=1，可直接从 Java 触发真实模型复盘，并验证 Nginx 页面实际展示和刷新；此模式与 COACH_VERIFY_REPORT=1 互斥。验证 RabbitMQ 最终闭环时应清除 COACH_VERIFY_DIRECT_REPORT，使用真实 broker 模式。

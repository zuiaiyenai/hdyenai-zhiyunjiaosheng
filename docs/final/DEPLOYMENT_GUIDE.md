# Windows 本机恢复手册

适用于已有工作树 D:\code\fctts-main5 和已配置的开发机。全新机器还需准备受保护配置、模型文件与专用来宾。当前 Git HEAD 缺少未提交的陪练代码。整机重启状态见 [冷启动验收](COLD_START_ACCEPTANCE.md)。

## 1. 工作目录与凭据

```powershell
Set-Location D:\code\fctts-main5
Get-NetTCPConnection -State Listen | Where-Object LocalPort -in 3309,6379,5678,15678,9880,9977,8081,9091,8094,8080 | Select-Object LocalAddress,LocalPort,OwningProcess
```

IDEA 用 JDK 17，PyCharm 用 coach_agent/.venv/Scripts/python.exe，语音模型另用自带解释器。dev 读取 config/dev-infra.env、config/application-local.yml 和 config/.env.coach。准备数据库、Redis、JWT、COACH_SERVICE_TOKEN、COACH_RABBIT_PASSWORD。Python 需要 MOONSHOT_API_KEY、MOONSHOT_BASE_URL、MOONSHOT_MODEL，run_local.py 支持既有本机配置映射。Java 与 Agent 的服务令牌须一致，COACH_REPORTS_ENABLED=true 开启复盘。

## 2. VMware 与数据依赖

```powershell
& ./coach_agent/.venv/Scripts/python.exe ./coach_agent/vm_broker.py start
& ./scripts/start-infra.ps1
```

VMX 位于 D:\VMware\FcttsCoachRabbit\FcttsCoachRabbit\FcttsCoachRabbit.vmx。脚本获取来宾现 IP、通过 SSH 转发回环、在来宾执行 Compose。AMQP 5678、管理 15678、vhost coach。MySQL 使用本项目 3309，Redis 6379。启动 Java 前核对目标库及备份，存量库 V1 为 BASELINE。

## 3. 语音服务与 Java

完整环境空闲时在项目根执行 `./launch.ps1`，脚本启动缺失的 GPT-SoVITS 和 FunASR，再以前台 dev 配置运行 Maven。使用 IDEA 的 TtsApplication (dev) 时，可先在两个独立终端分别执行以下语音命令，再运行 IDEA 配置。每个服务只启动一次。

```powershell
Set-Location D:\BaiduNetdiskDownload\GPT-SoVITS-v2-240821
& ./runtime/python.exe api_v2.py -a 127.0.0.1 -p 9880 -c GPT_SoVITS/configs/tts_infer.yaml
```

```powershell
Set-Location D:\BaiduNetdiskDownload\GPT-SoVITS-v2-240821
& ./runtime/python.exe D:\code\fctts-main5\scripts\asr_server.py --model-root ./tools/asr/models --host 127.0.0.1 --port 9977
```

ASR 依赖 Paraformer、VAD、标点三个模型，等待 /health。9880 用有效音频请求验收。Java 8081，管理端 9091。

## 4. Agent 与 Web

以下两段分别在项目根的独立终端执行。首次安装可先执行 `py -3.12 -m venv coach_agent/.venv` 和 `./coach_agent/.venv/Scripts/python.exe -m pip install -r coach_agent/requirements.txt`。

```powershell
& ./coach_agent/.venv/Scripts/python.exe ./coach_agent/run_local.py
```

```powershell
& ./scripts/start-web.ps1
Invoke-RestMethod http://127.0.0.1:8094/health
Invoke-RestMethod http://127.0.0.1:9091/actuator/health
Invoke-RestMethod http://127.0.0.1:9977/health
```

start-web.ps1 检查 8081、Node 和 pnpm，按需构建 vs，启动开发 Nginx。[打开陪练](http://127.0.0.1:8080/#coach)。密码登录后选择旅游咨询。前台服务在各自终端退出，IDEA 停止对应运行配置；Web 有 scripts/stop-web.ps1。共享 MySQL、Redis 及常驻队列停机前先核实使用方。测试脚本的夹具清理行为见 [既有部署记录](../coach/DEPLOYMENT.md)。

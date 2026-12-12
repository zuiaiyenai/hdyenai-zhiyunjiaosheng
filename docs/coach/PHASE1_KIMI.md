# Phase 1 · 真实模型链路

- 2026-12-08，官方中国端点的模型列表和余额接口均返回 HTTP 200，余额为正。项目配置的模型在该账号的模型列表中。此次实测模型为 kimi-k2.6；服务从 MOONSHOT_MODEL 读取模型名。
- 带虚构练习句的原始推理请求返回 HTTP 200，收到 7 个非空文本片段，结束原因 stop。随后使用项目 LangGraph 完成两次真实生成，普通练习 84 个文本片段；历史改写 82 个文本片段，模型实际发出一次 search_session_turns 工具调用并使用返回的车站原句。
- 此阶段的工具数据来自明确标识的合成记录。Java 的会话权限和数据库检索列入 Phase 2 验收。
- 独立 Python 3.12 环境通过 pip check，本地 5 项测试通过。LangGraph 依赖提示未来序列化默认设置将变化；该图不使用检查点存储。运行 live_smoke.py 会调用真实计费服务。
- 通过环境变量 MOONSHOT_API_KEY、MOONSHOT_BASE_URL、MOONSHOT_MODEL、COACH_SERVICE_TOKEN、COACH_JAVA_URL 配置；在 PyCharm 选 coach_agent/.venv/Scripts/python.exe，工作目录 coach_agent，模块 uvicorn，参数 coach:app --host 127.0.0.1 --port 8094。外部服务凭据仅在本机进程内使用。
- 数据库仍为 V15。原有 Java、Vue 路由和迁移未在本阶段改动。

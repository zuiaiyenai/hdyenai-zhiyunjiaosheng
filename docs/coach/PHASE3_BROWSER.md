# Phase 3 · Nginx 浏览器验收

2026-12-08，使用项目 standalone Nginx 配置、Vue 生产构建、Spring Boot、3309 上的专用随机库和实际 FastAPI/Kimi。在临时目录替换监听端口、Java 上游地址和静态目录，并将该浏览器的精确 Origin 加入测试 Java 进程白名单。

- 隔离 Edge 通过真实密码表单登录，加载四个场景，选择旅游咨询，经 /api 入口提交四轮；每次校验响应 Content-Type 为 text/event-stream。
- 第三轮后刷新同一网址，登录态恢复，页面重新显示六条消息；第四轮查询真实第一句，核对 Java 工具返回的 messageId 和 Kimi 引文。
- 结束后展示复盘等待状态，再刷新仍可查看。浏览器验收脚本退出 0，无捕获到的页面脚本异常。
- npm test 28/28 通过，包括 UTF-8 中文每字节拆包、CRLF 分隔以及残缺事件；Vite 生产构建通过。Java 默认 Maven 全套测试退出 0。另外使用独立 MySQL 账号与随机测试库运行 FlywayMySqlIntegrationTest，三项通过。
- 初次隔离前缀缺少 Windows Nginx 的 temp 目录；第二次临时 Origin 未列入白名单，登录未完成。以上两项均在验收环境修复，最终通过。未使用个人浏览器登录态。

所有测试数据均由验收脚本创建。正式 broker 与报告质量在 Phase 4 验证。

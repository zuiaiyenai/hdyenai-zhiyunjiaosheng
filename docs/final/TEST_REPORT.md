# 证据索引与可复现性

|证据时间与对象|覆盖|使用边界|
|---|---|---|
|2026-12-09，本轮本机工作树|默认 Maven、Vue、Agent 单测，九轮历史真实 MySQL，真实 Kimi/浏览器/复盘，VMware 故障演练，原有媒体与登录|本轮有效，详见 [完整回归结果](REGRESSION_TEST_REPORT.md)|
|2026-12-09，本轮常驻与隔离环境|专用 VM 转发恢复、语音服务从未监听到实推、常驻 8080 与隔离 Nginx|Windows 未重启；见 [启动验收](COLD_START_ACCEPTANCE.md)|
|2026-12-08 至 09，前一轮陪练开发|模型能力、V15 副本升级、空库迁移、浏览器、VMware 报告等|此前四轮两条纠错；本轮四轮一条。[历史报告](../coach/TEST_REPORT.md)|
|2026-09，旧生产门禁|运行环境、故障恢复、备份、历史压力测试、旧前端资格|旧报告记录 Backend CONDITIONAL GO、Full Product NO-GO；分支、负载和前端不同。[原始门禁](../verification/FCTTS_FINAL_PRODUCTION_RELEASE_GATE_2026-09-04.md)|
|容量与专项历史|负载模型、限流、长任务、存储、媒体及多实例|逐份看服务范围、样本和时间；不引用为当前陪练吞吐。[性能资料](../performance) · [可扩展性资料](../scalability)|

**本轮复现入口。** Java 默认套件使用 Maven 离线 package；Vue 使用 npm --prefix vs test 和 build；Python 使用独立虚拟环境运行 unittest test_coach。浏览器入口使用 verify_stack.py、verify_nginx.py，设置 COACH_VERIFY_NGINX=1、COACH_VERIFY_REPORT=1；故障使用 verify_broker.py 与 COACH_VERIFY_VMWARE=1。全链路不启用 DIRECT_REPORT。原脚本默认清理自己的测试库及卷，本轮保留夹具并锁定账号，业务断言沿用现有脚本。涉及删除前核实授权。

**发布判断。** 上述是求职展示证据。实时云 ASR 的有效权限已过期，整机重启和部署到全新电脑未演练。正式库容灾、视频全链路及 OSS 云端读写本轮没有重复验收。版本门禁与面试可展示性应分别决定。

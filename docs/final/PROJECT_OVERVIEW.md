# 智韵教声
面向教师的课件讲稿、语音合成与视频加工，以及面向学生的情景口语练习，共用登录、权限和业务数据。教师上传 PPT 可提交后台任务、查看进度并下载结果；学生在原有情景对话工作台选择角色，输入英文，查看逐步生成的回复和课后复盘。
## 从一轮练习看项目
学生输入住在车站附近，再补充只有一个下午。Java 将两轮分别落库，Python 将最近完整轮次传给 Kimi。需要改写第一句话时，Agent 调用受限的 Java 查询，拿到这位学生的原句和消息 ID。关闭会话后，报告任务独立执行，页面刷新后仍能查看结果。
## 技术与归属
- 平台基础包括 Java 17、Spring Boot 3.4.1、MyBatis/JDBC、MySQL/Flyway、Redis、FFmpeg、GPT-SoVITS、FunASR 和 NLS 接口。权限、媒体任务和文件存储都有独立模块。
- 当前工作树的陪练升级复用 Vue 3 对话工作台和 JWT，引入 FastAPI、LangGraph、按需历史检索以及独立 VMware RabbitMQ。Java 拥有业务数据库写权限，Python 承担推理。文本练习可评价表达，发音评估属于独立语音流程。
- 岗位展示可从一次消息重复提交或一次不可靠模型引用切入，沿源码说明如何得到唯一有效结果。个人职责需由本人按真实分工认领。[简历素材](RESUME_BULLETS.md)
## 读者入口
首次运行看 [部署](DEPLOYMENT_GUIDE.md)，现场讲解看 [五分钟脚本](DEMO_SCRIPT.md)，核查结论看 [最终验收](FINAL_ACCEPTANCE_REPORT.md)。

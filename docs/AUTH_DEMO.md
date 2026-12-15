# USER / ADMIN 认证授权面试演示

## 演示边界

- 浏览器唯一入口：`http://127.0.0.1:8080`
- Nginx：提供 `vs/dist`，将 `/api/**` 去掉 `/api` 前缀后转发到 Spring Boot，将 `/ws/**` 原样转发
- Spring Boot：`127.0.0.1:8081`，仅提供 API / WebSocket；`/`、`/index.html` 和旧静态资源返回 404
- Access Token：只保存在前端内存中，通过 `Authorization: Bearer <JWT>` 发送
- Refresh Token：只放在 `HttpOnly`、`SameSite=Strict` Cookie 中，服务端保存其 SHA-256 哈希
- 手机号验证码：当前使用 Redis 保存并一次性消费，接口直接返回 `mockCode` 供本地演示；未接入真实短信，不属于生产能力

## 启动顺序

1. 启动 GPT-SoVITS（9880）与 FunASR（9977）；只演示认证时两者不可用不影响认证结论。
2. 执行 `./scripts/start-infra.ps1`，确认 MySQL 3306、Redis 6379 可用。
3. 在 IDEA 启动 `TtsApplication (dev)`，确认后端 8081、Management 9091 就绪。
4. 执行 `./scripts/start-web.ps1` 或启动 Windows Nginx，打开 `http://127.0.0.1:8080`。

## 三分钟讲解主线

```text
登录
  -> AuthenticationController
  -> AuthenticationService 校验账号、BCrypt 密码、用户状态
  -> 返回短期 Access Token
  -> 设置长期 Refresh Token HttpOnly Cookie

受保护请求
  -> JwtAuthenticationInterceptor 验证签名和过期时间
  -> CurrentUser(userId, username, role) 写入当前请求
  -> AuthorizationInterceptor 校验 @RequireRole
  -> Service 使用 userId 做资源所有权判断，ADMIN 可按规则越权管理

Access Token 过期
  -> 前端识别 401 TOKEN_EXPIRED
  -> single-flight 调用一次 /auth/refresh
  -> 服务端校验 Refresh Token 哈希、撤销状态、到期时间和当前用户状态/角色
  -> rotation：旧 Token 撤销并关联新 Token
  -> 返回新 Access Token 与新 Refresh Cookie
  -> 原请求最多重试一次
```

## 建议现场验证

1. 无 Token 请求 `/api/admin/auth/me`：401。
2. USER 登录后请求同一接口：403；ADMIN 登录：200。
3. 注册请求恶意附带 `role=ADMIN`、`permission=true`：新用户仍为 USER。
4. USER A 操作自己的 Voice：成功；操作 USER B 的 Voice：403；ADMIN 可管理二者。
5. 刷新一次得到 Refresh Token B，再重放 A：401。
6. logout 后继续刷新：401，Cookie 被清理。
7. 将 ADMIN 改为 USER 后刷新：新 Access Token 的角色为 USER，管理员接口变为 403。
8. 禁用用户后：login 与 refresh 都失败。
9. 对 `/auth/refresh` 异常高频请求：429，错误码 `REFRESH_RATE_LIMITED`。
10. 调用 `/auth/phone/code` 获取演示验证码，首次 `/auth/phone/login` 自动创建 USER；重复使用同一验证码失败，同一手机号冷却期内再次取码返回 429。

## 面试时强调的取舍

- 权限来源是数据库角色与受签名保护的 JWT，不是 `username == admin`。
- 资源隔离使用稳定的 `ownerUserId`，不用可变用户名。
- Refresh Token rotation 降低长期令牌重放风险；前端 single-flight 避免并发 401 触发多次刷新。
- 本项目只实现 USER/ADMIN 两级角色，没有声称是完整 RBAC。
- `mockCode` 回传是为了本地面试演示；生产设计必须接入短信服务并禁止在响应或日志中暴露验证码。
- 本地自动化测试和 smoke 只能证明当前环境，不等同于公网生产认证。

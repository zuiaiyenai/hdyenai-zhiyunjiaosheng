# FCTTS Refresh Token 一致性与真实环境验证报告（2026-09-17）

审计范围是当前未提交工作区中的 Refresh Token rotation、token family、replay detection、MySQL/Flyway、Redis 和本地真实 HTTP 链。基线为 `b305a8fa5af903bc2fa4db94136dee1f219b5e2b`。当前工作区在本轮开始前已经包含大量混合修改，因此本报告只说明可验证事实，不把整个 dirty worktree 归因于本轮。

| 严重度 | 未解决数量 |
| --- | ---: |
| CRITICAL | 0 |
| HIGH | 0 |
| MEDIUM | 1 |
| LOW | 2 |

**当前建议：CONDITIONAL APPROVE。** Refresh Token 数据库一致性和本地真实认证链通过；完整生产环境仍未验证，不能给出生产 GO。

## 1. Refresh 改造前的问题

改造前的 rotation 由多个独立存储动作组成：消费 A、创建 B、记录 `A.replaced_by=B` 不在同一数据库事务中。中间失败可能留下“A 已撤销但 B 未保存”或“B 已保存但 replacement 关系缺失”的半完成状态。

原模型没有 `family_id`。已消费 A 再次出现时只能返回 401，不能把同一登录会话中的 B/C 一并撤销；不同登录会话也没有稳定的隔离标识。

并发请求可能同时读取 A 为 active。仅依赖 Java 进程内同步不能保证多实例一致性，必须由 MySQL 行锁和条件更新裁决。

本轮真实 MySQL 还发现一个此前未暴露的 MySQL 5.7 问题：V13 的首个 `TIMESTAMP` 列 `expires_at` 在 `explicit_defaults_for_timestamp` 关闭时被隐式赋予 `ON UPDATE CURRENT_TIMESTAMP`。更新 replacement 会把原本 7 天后的过期时间改成当前时间，使 Token 立即过期。V14 已显式取消该自动更新行为。

## 2. Refresh 最终数据模型

真实 V14 表结构：

| 字段 | 类型 | 约束/用途 |
| --- | --- | --- |
| `token_id` | `CHAR(36)` | 主键，单个 Refresh Token 的 UUID |
| `user_id` | `INT` | 用户外键 |
| `family_id` | `CHAR(36)` | NOT NULL，同一次登录及其所有 rotation 共用 |
| `token_hash` | `CHAR(64)` | UNIQUE，只保存 256-bit 随机 Token 的 SHA-256 哈希 |
| `expires_at` | `TIMESTAMP(6)` | NOT NULL；显式默认值，无 `ON UPDATE` |
| `created_at` | `TIMESTAMP(6)` | 创建时间 |
| `revoked_at` | `TIMESTAMP(6)` | NULL 表示 active |
| `replaced_by_token_id` | `CHAR(36)` | 指向该 Token 的 replacement id |

索引包括唯一 `token_hash`、用户索引、过期时间索引以及 V14 新增的 `(family_id, revoked_at)`。

新登录生成独立 UUID family；A→B→C 始终继承同一个 family。V13 旧数据采用 `family_id=token_id` 的保守回填：不会误把不同旧会话合并，但无法重建历史 replacement 链，这是明确的兼容边界。

## 3. Rotation Transaction

事务入口是 `AuthenticationService.refresh()`：

```text
SELECT A BY token_hash FOR UPDATE
  -> 校验 expires/revoked
  -> 条件 UPDATE 消费 A
  -> INSERT replacement B（继承 family）
  -> UPDATE A.replaced_by_token_id=B
  -> COMMIT
```

`@Transactional(noRollbackFor = RefreshTokenReplayException.class)` 覆盖 `RefreshTokenMapper` 的所有 MyBatis 操作。普通异常继续回滚；只有 replay 异常不回滚，从而保证 replay 分支的整族撤销能够提交。

故障注入在 replacement INSERT 前创建 MySQL trigger 强制失败，验证 A 的 `revoked_at` 和 `replaced_by_token_id` 均回滚，之后 A 仍可正常 refresh。结果：PASS。

## 4. Replay Detection

```text
A -> 正常 refresh -> B
\
 replay A
   -> 识别 A.revoked_at != null 且 A.replaced_by_token_id != null
   -> revoke family F1 中全部 active Token
   -> 返回统一 401 REFRESH_TOKEN_INVALID
   -> B 再 refresh 仍为 401
   -> 必须重新登录
```

过期 Token、logout 后撤销但没有 replacement 的 Token，不会被误判成 replay。外部响应不暴露 Token 是否泄露或 family 内部状态。

自动化和真实 HTTP 均验证 A replay 后 B 失效。另一个登录 session 的 F2 仍可继续 refresh，未发生“一台设备泄露导致所有设备退出”。

## 5. Concurrent Refresh

MySQL 使用唯一 `token_hash` 定位并通过 `SELECT ... FOR UPDATE` 串行化同一 A；`consume` 仍带 `revoked_at IS NULL` 条件作为第二道保护。

真实 MySQL 并发测试对同一个 A 同时发起两个请求：

- 成功：1；
- 失败：1；
- replacement 分支：1；
- 后到请求被识别为 replay 并撤销 family；
- family active Token：0。

因此不会产生 A→B 与 A→C 两个有效分支。该测试验证的是数据库/事务边界，不依赖单 JVM `synchronized`。

## 6. MySQL / Flyway

| 项目 | 真实结果 |
| --- | --- |
| MySQL | `5.7.26`，`127.0.0.1:3306` |
| 专用库 | `tts_phase2_verify_refresh_family`；测试仅允许 `tts_phase2_verify_*` |
| 空库 | V1→V14 PASS，并验证第二次启动 |
| 旧库 | V12→V14 PASS，permission/owner 数据正确回填 |
| Refresh 旧库 | V13→V14 PASS，两条旧 Token 分别回填独立 family |
| V14 schema | `family_id NOT NULL`；`expires_at` 无 `ON UPDATE` |
| Refresh 生命周期 | rotation、replay、family isolation PASS |
| rollback | 强制 INSERT 失败后完整回滚 PASS |

迁移没有修改 V13。V14 顺序是新增 nullable family、修正 `expires_at`、回填旧行、改为 NOT NULL、创建 family active 索引。

## 7. Redis

**状态：PASS。** Windows Service `redis` 为 Running，`127.0.0.1:6379` 可达，认证后 PING 返回 PONG。密码只从现有服务配置读入当前进程，没有输出或写入项目。

`RedisRateLimitIntegrationTest` 真实结果 1/1 PASS，覆盖：

- 40 个并发 Lua 请求只能通过 10 个；
- 登录失败计数达到阈值后阻断；
- `voiceById` 缓存 put/get/miss/evict；
- Micrometer cache hit/miss 指标。

无密码的首次诊断真实得到 `NOAUTH`，随后使用服务配置完成认证验证；这证明测试没有误连到无认证 Redis。

## 8. HTTP Smoke

真实链：MySQL 5.7 → Redis → Spring Boot `:8081` → Nginx `:8080`。后端使用专用验证库与本地对象存储；验证结束后 8080/8081/9091 均已停止。

| 场景 | HTTP | 结果 |
| --- | ---: | --- |
| Nginx 前端入口 | 200 | PASS |
| 注册 USER1 / USER2 / ADMIN 测试账号 | 201 / 201 / 201 | PASS |
| 登录 USER1 / USER2 / ADMIN | 200 / 200 / 200 | PASS |
| USER 访问 `/admin/auth/me` | 403 | PASS |
| ADMIN 访问 `/admin/auth/me` | 200 | PASS |
| refresh A→B | 200 | PASS |
| 重放 A | 401 | PASS |
| replay 后使用 B | 401 | PASS |
| logout | 204 | PASS |
| logout 后 refresh | 401 | PASS |
| owner 上传/读取私有 Voice | 201 / 200 | PASS |
| non-owner 读取/删除私有 Voice | 403 / 403 | PASS |
| owner 删除私有 Voice | 200 | PASS |

共 21 个状态断言，21 PASS。Access/Refresh Token、Cookie 和数据库/Redis密码均未写入报告。

## 9. Test Results

| 命令/测试 | 结果 |
| --- | --- |
| `AuthenticationServiceTest` | 10 run，0 failure，0 error |
| `JwtUtilTest` | 3 run，0 failure，0 error；篡改用例改为必然修改签名有效位 |
| `RefreshTokenMySqlIntegrationTest` + `FlywayMySqlIntegrationTest` | 6 run，0 failure，0 error |
| `RedisRateLimitIntegrationTest` | 1 run，0 failure，0 error |
| `mvn test` | 190 run，0 failure，0 error，17 skipped |
| `mvn -DskipTests package` | BUILD SUCCESS |
| `pnpm test` | 3 pass，0 fail |
| `pnpm run build` | Vite build PASS |
| `git diff --check` | PASS；仅 CRLF 转换 warning |

全量 Maven 中 17 个 skipped 包含需要显式 live 环境开关的 MySQL/Redis/OSS/容量类测试；本报告列出的 MySQL Refresh/Flyway 与 Redis 用例已在单独命令中启用并真实通过，不能把 skipped 误写成未验证。

## 10. External Services

| 服务 | 状态 | 证据边界 |
| --- | --- | --- |
| GPT-SoVITS `:9880` | NOT VERIFIED | 当前未监听；认证 smoke 不依赖它 |
| FunASR `:9977` | NOT VERIFIED | 当前未监听；认证 smoke 不依赖它 |
| Docker | NOT VERIFIED | 当前没有 Docker CLI |
| Aliyun OSS | NOT VERIFIED | HTTP smoke 使用本地对象存储，没有调用 OSS |

Voice ownership 验证的是后端授权与本地文件链，不是云对象存储或外部语音生成验收。

## 11. Git

- Branch：`main`
- HEAD：`b305a8fa5af903bc2fa4db94136dee1f219b5e2b`
- 状态：**NOT COMMITTED / NOT PUSHED**
- 没有执行 `git add .`、commit、push、reset 或 clean。

本次 Refresh 加固直接相关文件：

- `src/main/java/com/a09/tts/auth/AuthenticationService.java`
- `src/main/java/com/a09/tts/auth/RefreshTokenRecord.java`
- `src/main/java/com/a09/tts/auth/RefreshTokenStore.java`
- `src/main/java/com/a09/tts/auth/MySqlRefreshTokenStore.java`
- `src/main/java/com/a09/tts/auth/InMemoryRefreshTokenStore.java`
- `src/main/java/com/a09/tts/mapper/RefreshTokenMapper.java`
- `src/main/resources/db/migration/V14__refresh_token_family.sql`
- `src/test/java/com/a09/tts/auth/AuthenticationServiceTest.java`
- `src/test/java/com/a09/tts/auth/JwtUtilTest.java`
- `src/test/java/com/a09/tts/auth/RefreshTokenMySqlIntegrationTest.java`
- `src/test/java/com/a09/tts/FlywayMySqlIntegrationTest.java`
- `FCTTS_DIFFERENTIAL_REVIEW_2026-09-17.md`

整个工作区仍包含此前 USER/ADMIN、前端、Nginx、文档和其他 mixed dirty 修改；不得据此自动选择提交范围。

## 12. 剩余风险与差异安全审计

### MEDIUM：生产环境与本地证据不等价

本轮证明的是 Windows 本机 MySQL 5.7、Redis、Spring Boot 和 Nginx 链。未证明 HTTPS/Secure Cookie、生产反向代理、多实例并发、真实备份恢复、云数据库参数或外部 AI/OSS。生产前必须在目标环境设置 Secure Cookie 并重复 E2E/故障演练。

### LOW：V13 历史 replacement 链无法重建 family

V14 对每条旧 Token 使用自身 token_id 作为 family。该策略避免错误扩大撤销范围，但旧 A 的 replay 无法自动撤销迁移前已存在的 B。若上线时 V13 已存在长期 Token，最安全的发布策略是让旧 Token 统一失效并要求重新登录，或先做经审计的链式回填。

### LOW：NAT 共享 IP 的 Refresh 限流可能短时互相影响

现有 IP + Token 指纹限流可抵御 spraying，但共享出口攻击者可能耗尽 IP 窗口。上线后应监控 refresh IP rejection 指标，再按真实流量调阈值，不应取消 Token 指纹限制。

### 审计方法与覆盖

- 风险等级：认证、Token 与数据库状态变化按 HIGH 风险路径深审；部署和测试按 MEDIUM/LOW 审查。
- 调用面：`/auth/refresh` 与 `/user/refresh` 两个别名进入同一 Controller/Service；Refresh 相关符号在当前源码和测试中有 71 处匹配。
- 攻击者模型：持有被盗旧 Refresh Token 的外部用户；并发/重试客户端；已认证普通用户尝试管理员和他人 Voice；无认证公网客户端。
- 历史：新增 auth/V13/V14 文件仍是未跟踪工作区内容，没有可用的逐行 Git blame；旧认证和 Voice 的安全检查未被本轮 Refresh 修改删除。
- 知识图限制：当前图索引未包含全部未跟踪 auth 新文件，因此新增路径使用源码、Mapper SQL、真实 MySQL 测试和 HTTP 状态交叉验证。
- 置信度：Refresh/MySQL/Flyway/Redis/本地 HTTP 为 HIGH；完整生产环境为 LOW。

本轮审计中发现并修复了 MySQL 5.7 隐式 `ON UPDATE` 这一真实高影响缺陷；最终验证范围内没有遗留 CRITICAL/HIGH 可复现漏洞。

## 13. 最终结论

| 领域 | 结论 | 说明 |
| --- | --- | --- |
| Authentication | PASS | 注册、登录、JWT、refresh、logout 本地真实链通过 |
| Authorization | PASS | USER/ADMIN 与 Voice ownership 状态码通过 |
| Refresh Token Consistency | PASS | 事务、rollback、family、replay、并发通过 |
| MySQL/Flyway | PASS | MySQL 5.7.26；空库、V12、V13→V14 通过 |
| Redis | PASS | 认证 PING、Lua 并发限流、缓存和指标通过 |
| Frontend | PASS | single-flight 3/3；Vite build；Nginx 入口 200 |
| Full Production | NOT VERIFIED | HTTPS/目标部署/多实例/外部 AI/OSS/Docker 未验证 |

最终结论：本轮 Refresh Token 加固目标已经完成，局部工程验收为 PASS；完整生产发布仍是 **NOT VERIFIED**。

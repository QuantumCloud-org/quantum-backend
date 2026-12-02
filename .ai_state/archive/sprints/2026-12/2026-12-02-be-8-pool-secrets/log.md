# Log — 2026-12-02-be-8-pool-secrets

- 2026-12-02 start: path=Refactor item=be-8-pool-secrets

## 2026-12-02 collect
- 合入 5 commit（stash 用户本地 application-dev.yml 改动 → ff → 恢复，用户改动仅 password 行，完好）
- 修订：时区改 JVM 默认（APP_TIME_ZONE），删 options -c TimeZone；FlexTransactionConfig 让 spring.transaction.default-timeout 应用到 FlexTransactionManager；QuantumApplication.java 纳入写集
- AC6 运行时待测：SHOW timezone、SHOW statement_timeout、pg_stat_activity.application_name、事务超时
- 遗留：nonce 满容量时 Caffeine 淘汰旧条目（上限 2M 远高于峰值）；受信代理 X-Forwarded-Port 非数字会 500
- 2026-12-02 review dc95ae2c: REWORK (4 findings)
- review REWORK（P1 事务默认超时无效）→ eb347e7 删除该配置与 FlexTransactionConfig，design AC2 同步修订
- 2026-12-02 review 7de40a44: PASS (1 findings)
- AC6 运行时（2026-12-02）：后端连开发库启动成功（UP），新配置下无报错；SHOW timezone 等 SQL 级核对随 x-1 联调后补
- 2026-12-02 shipped (evidence a23849715cfa, review 7de40a44-321a-4784-8b4d-7a716a291c39)

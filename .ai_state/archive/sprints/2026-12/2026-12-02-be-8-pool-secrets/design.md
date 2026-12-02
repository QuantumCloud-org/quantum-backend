---
sprint: "2026-12-02-be-8-pool-secrets"
path: "Refactor"
created: "2026-12-02"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-8-pool-secrets"
base_commit: "11c757b"
review_ignore: []
---

# Design — PG 连接参数 / 超时 / Hikari 单点 / 雪花 workerId / x-2 review 债务

## 背景
扫描 P1–P3 + D3 + D20：dev/prod JDBC URL 带 MySQL 参数（useUnicode、characterEncoding、serverTimezone、autoReconnect、rewriteBatchedStatements），PG 驱动忽略，批量插入未改写；无 statement/lock/idle-in-transaction 超时、无 spring.transaction.default-timeout；Hikari 在 dev/prod 各写一份，connection-test-query 多余、min-idle≠max、无 keepalive/泄漏检测/pool-name，connection-timeout 30s。时区按 D3/D20 通过连接参数固定。be-7：MyBatis-Flex 1.11.8 雪花生成器默认按 MAC 推导 workerId，不读配置。x-2 review：local 模式 nonce 独立 Caffeine 无上限；TrustedForwardedProtoFilter 未覆盖 getRequestURL/getServerPort。D8 作废：不动凭证。

## 方案
- Hikari 单点：`application.yml` 定义 `spring.datasource.hikari`（pool-name=quantum、maximum-pool-size=20、minimum-idle=20（固定池）、connection-timeout=5000、idle-timeout 随固定池可省略、max-lifetime=1800000、keepalive-time=300000、`data-source-properties`：reWriteBatchedInserts=true、ApplicationName=quantum-backend、`options=-c statement_timeout=30000 -c lock_timeout=10000 -c idle_in_transaction_session_timeout=60000`）；时区改由 QuantumApplication#main 在启动前设置 JVM 默认时区（APP_TIME_ZONE，默认 Asia/Shanghai）——pgjdbc 的 TimeZone 启动参数取自 JVM 默认并覆盖 options 中的 -c TimeZone（2026-12-02 修订）；dev 仅追加 leak-detection-threshold=10000；dev/prod 删除各自重复的 hikari 块与 connection-test-query。
- URL：dev/prod 只保留 host/库/currentSchema 与 PG 认可参数（prepareThreshold、stringtype），删除 MySQL 参数。**dev yml 只改 URL 行与 hikari 块，不碰任何 password/secret/host 行**（用户本地有未提交改动）。
- 雪花：quantum-common-orm 新增 `@ConfigurationProperties("quantum.id.snowflake")`（worker-id、datacenter-id，均 0–31，默认 0/0），启动时 `KeyGeneratorFactory.register("snowFlakeId", new SnowFlakeIDKeyGenerator(workerId, datacenterId))` 覆盖默认；application.yml 注释说明多实例须不同 worker-id（环境变量 QUANTUM_ID_WORKER_ID）。
- x-2 债务：LocalCacheClient nonce Caffeine 加 maximumSize（默认 2_000_000，配置项可调）；TrustedForwardedProtoFilter 包装器覆盖 getRequestURL / getServerPort（https 默认 443 或 X-Forwarded-Port 受信时采信）。
- 备选：保留各 profile 独立 Hikari。否决：重复配置漂移（已见 dev/prod 不一致风险）。

## 验收标准
- AC1: 生效配置中无 MySQL 参数；reWriteBatchedInserts、ApplicationName 与三类超时经 data-source-properties 生效，JVM 默认时区由 APP_TIME_ZONE 决定（Binder 加载 application.yml + dev/prod 断言）。验证: athena run --covers AC1,AC2 -- mvn -q -o -pl quantum-server -am test -Dtest='DatasourceConfigContractTest,ConfigBindingContractTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: Hikari 只在 application.yml 定义（dev 仅 leak-detection），无 connection-test-query；不设 spring.transaction.default-timeout（FlexTransactionManager 不读 defaultTimeout，且 30s 会误杀用户导入；由 PG statement_timeout / idle_in_transaction_session_timeout 兜底，需要上限处显式 @Transactional(timeout)，2026-12-02 review 修订）。验证: 同 AC1
- AC3: 雪花 workerId/datacenterId 来自配置并注册到 KeyGeneratorFactory；越界启动失败。验证: athena run --covers AC3 -- mvn -q -o -pl quantum-common/quantum-common-orm -am test -Dtest='SnowflakeIdConfigTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC4: nonce 缓存有上限；包装器 getRequestURL 为 https 且端口正确。验证: athena run --covers AC4 -- mvn -q -o -pl quantum-common/quantum-common-cache,quantum-common/quantum-common-security -am test -Dtest='LocalCacheClient*Test,TransportSecurityTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC5: 编译。验证: athena run --covers AC5 -- mvn -q -o -DskipTests compile
- AC6: 运行时：后端连开发库启动成功，批量导入走改写（日志/pg_stat_activity 可见 ApplicationName），主 agent 执行。

## 允许写集
quantum-server/src/main/resources/application*.yml（dev 仅 URL 行与 hikari 块）、quantum-server/src/test/**、quantum-common/quantum-common-orm/**、quantum-common/quantum-common-cache/**、quantum-common/quantum-common-security/**

## 不做
凭证外部化（D8 作废）；timestamptz（D20）。

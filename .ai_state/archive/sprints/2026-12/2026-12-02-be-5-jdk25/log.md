# Log — 2026-12-02-be-5-jdk25

- 2026-12-02 start: path=Refactor item=be-5-jdk25

## 2026-12-02 collect + runtime (AC6)
- rebase+ff 合入 8 commit（含追加：UserContext 改普通 ThreadLocal 5f6424c、类型错误 400 锁定 a5e111e、类型错误提示脱敏 b1b41de）
- 真实 jar dev 启动 UP；请求线程名 tomcat-handler-N（Tomcat 虚拟线程命名），无 http-nio-exec 平台线程
- record 例外：8 个分页查询类（继承 PageQuery）保留 class
- 行为微变：LoginRequest 显式 rememberMe:null → false；类型错误提示统一为「字段: 参数格式不正确」
- 2026-12-02 review b1e6d896: CONCERNS (5 findings)
- 记录（review P3）：XSS 残留开标签规则实际为「原文存在 ≥2 个开标签时转义」——单个未闭合开标签与普通文本不可区分故保留；显式 HTML 字段调用方须按整段内容渲染
- 记录（review P3）：aa78cc6 为用户要求的配置提交（application-dev.yml 用户改动、prod refresh-cookie-path 随前端 VITE_API_BASE_URL=/baseweb 调整、README），不属本刀写集
- review P2 修复 edb73b6：RequestConcurrencyFilter（公平信号量，server.request-concurrency.max=200 / acquire-timeout=10s，超时 503，health 旁路），删除失效的 tomcat.threads.*；真实 jar 重启 UP
- 2026-12-02 review 48dc5848: PASS (2 findings)
- 2026-12-02 shipped (evidence 50a6019574c5, review 48dc5848-5d26-426e-89fd-586ab19b66e5)

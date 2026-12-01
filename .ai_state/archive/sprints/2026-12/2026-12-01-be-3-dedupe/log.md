# Log — 2026-12-01-be-3-dedupe

- 2026-12-01 start: path=Refactor item=be-3-dedupe

## 2026-12-01 collect
- rebase+ff 合入 5 commit（含 add638a 锁 key 单一 quantum: 命名空间）
- AC1 实际无需改接口：3 个 void 均为流式下载/导出；MCP 控制器返回协议原始体（白名单）
- 可见变化：/monitor/cache/list 缓存名 sys:dict: → sys:dict；Redis key 全部改名，升级后在线用户需重新登录一次（运行期缓存自动重建）
- 遗留：StartupDependencyVerifier 仍用 Environment.getProperty（不在写集，读 cache/redis 前缀）
- 2026-12-01 review de5bdccb: PASS (1 findings)
- 2026-12-01 shipped (evidence 0536995cb9db, review de5bdccb-c5c5-4052-87d7-fea2af4f4921)

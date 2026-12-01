# Log — 2026-12-01-be-15-file-hardening

- 2026-12-01 start: path=Bugfix item=be-15-file-hardening

## 2026-12-01 collect
- rebase+ff 合入 5 commit
- 主 agent 裁定接受：批量删除任一不可见/不存在 → 整批 404（替代旧"静默跳过"）；改密成功清零失败计数；MCP 拦截返回 HTTP 403 + 40301
- 前端可见变化：文件 GET/download/preview 不存在或范围外统一 404（原不存在为 400）；instant 扩展名不符 400；改密旧密码错误计入锁定，锁定后 403 ACCOUNT_LOCKED
- 新组件 LoginFailureLimiter（登录与改密共用 auth:fail:<username>）；FileUtils.validateExtension 单点
- 2026-12-01 review 4709a96c: PASS (0 findings)
- 2026-12-01 shipped (evidence 2700e5d6df68, review 4709a96c-e1c5-4873-8030-a89e310078d3)

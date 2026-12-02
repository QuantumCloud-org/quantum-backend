# Log — 2026-12-02-be-6-sql

- 2026-12-02 start: path=Refactor item=be-6-sql

## 2026-12-02 collect
- rebase+ff 合入 6 commit；SQL 次数见写者报告（导入 BCrypt 1000→1、角色删除 5–7N→7、字典删除 2N+1→3、菜单父链 d→1、MCP 60s 代际缓存、日志清理分批 5000 + Redisson tryLock）
- 可见变化：日志默认最近 30 天、前缀匹配（ipaddr 仍包含）；批量删除 ids>500 → 400；MCP 角色/菜单变更最多延迟 60s（禁用/改密/强制下线即时）
- 越写集：CacheKeyConstant 新增 quantum:job-lock:log-retention；6 个控制器类级 @Validated（让 ids 上限走 ConstraintViolationException→400）
- init.sql 新增 3 个 varchar_pattern_ops 索引（随下次整库导入生效）
- 遗留：字典 canReadType、部门 child/user count、countUserByRoleId 仍 COUNT；登录日志清理分批独立提交
- 2026-12-02 review c7065034: REWORK (5 findings)
- REWORK 修复：9b0ae3a（Redisson 可选，local 模式无锁清理 + 上下文守卫）、3259127（同批重复新用户内存合并）、f44f0bd（去类级 @Validated，GlobalExceptionHandler 映射 HandlerMethodValidationException→400）、f14378e（MCP 缓存本实例按 UserCacheRefreshEvent 失效 + 深拷贝）
- 运行时：真实 jar 以默认 dev profile（cache.mode=local，无 Redisson）启动 → UP，无 UnsatisfiedDependency
- 2026-12-02 review bdf1f0b7: PASS (1 findings)
- 2026-12-02 shipped (evidence 2c10d0655138, review bdf1f0b7-5796-40cf-b308-58979ad76884)

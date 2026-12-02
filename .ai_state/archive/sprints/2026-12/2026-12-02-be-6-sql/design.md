---
sprint: "2026-12-02-be-6-sql"
path: "Refactor"
created: "2026-12-02"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-6-sql"
base_commit: "dd34c86"
review_ignore: []
---

# Design — SQL 优化：N+1 / 逐行处理 / SELECT * / IN 上限 / 查重 / 日志表

## 背景
2026-12-01 数据层扫描（行号以当时为准，先按符号重新定位）：
- #2 SysUserServiceImpl 导入：每行 BCrypt（同一初始密码算 1000 次）+ 逐行 save + 角色/部门校验，单事务数千条 SQL。
- #4 SysRoleServiceImpl 删除角色逐个 getById×2 + count + delete×2。
- #5 RoleDelegationPolicy 循环逐个 selectDeptIdsByRoleId / selectChildDeptIds（已有 selectDeptIdsByRoleIds）。
- #6 SysDictTypeServiceImpl 删除逐个 getById + deleteByQuery。
- #7 SysMenuServiceImpl 父链校验每层一次 SELECT … FOR UPDATE。
- #8 UserSessionInvalidationService → TokenService 角色/菜单变更后同步逐用户刷新（每人约 5 SQL）。
- #9 OAuthTokenService 每个 MCP 请求 loadUserById 无缓存。
- #11 操作/登录日志 `LIKE '%x%'` + OFFSET + COUNT。
- #12 LogRetentionScheduler 单条大 DELETE、多实例无锁。
- #14 SysUserMapper/SysRoleMapper/SysMenuMapper XML `SELECT *`；菜单递归 CTE 整行 UNION。
- #17 批量删除 IN 列表无上限。
- #18 字典取数先 COUNT；check*Exists 用 COUNT。
约束：init.sql 为唯一 schema 源，可加索引（如 pg_trgm 需评估扩展可用性，框架默认不启用扩展）。D26：最终会删除测试，但本刀仍先写测试验证。

## 方案
- 导入：初始密码在事务外编码一次复用；角色/部门存在性一次预加载；逐行校验在内存完成；插入改用批量（saveBatch / 批量 mapper，借 reWriteBatchedInserts），保持逐行错误报告语义不变。
- 角色删除、字典类型删除：批量 IN 查询与删除；保留被引用检查语义与错误消息。
- RoleDelegationPolicy：改用 selectDeptIdsByRoleIds 一次查，子部门一次算。
- 菜单父链：一条递归 CTE 取祖先链并对链上行 FOR UPDATE（或锁定目标行 + CTE 校验环），保持并发防环语义。
- 会话刷新：受影响用户批量加载角色与权限（一次 IN 查询），仍在 AFTER_COMMIT；不改为异步（避免与 be-13 强制下线顺序竞争），只消除 N+1。
- MCP loadUserById：按 userId + sessionGeneration 做短 TTL（60s）本地缓存，强制下线/改密时随代际变化自然失效。
- 日志查询：用户名/标题改前缀匹配（`LIKE 'x%'`，可走 btree），并为日志列表强制时间范围默认值（最近 30 天，可放宽但需显式）；保留 OFFSET（管理端翻页深度有限），COUNT 仅在首页或筛选变化时（前端已缓存 total）——只改后端：COUNT 保留，避免改变接口契约。
- 保留期清理：按主键分批删除（每批 5000，循环至完成），Redisson 分布式锁防多实例重复执行（项目已有 Redisson，不引 ShedLock）。
- SELECT *：XML 改显式列；菜单递归 CTE 只传 id/parent_id，最后 JOIN 取列。
- IN 上限：批量删除类接口 Controller 层 @Size(max=500)（用户输入边界）。
- 查重/取数：check*Exists / checkUnique 改 `exists`（selectExists 或 LIMIT 1）；字典取数去掉前置 COUNT。
- 备选：引入 pg_trgm GIN 支持 `%x%`。否决：框架默认不要求扩展，前缀匹配已满足管理端检索。

## 验收标准
- AC1: 导入 1000 行时 BCrypt 调用 1 次、角色/部门校验查询常数次、插入为批量；逐行错误报告不变。验证: athena run --covers AC1 -- mvn -q -o -pl quantum-biz-system -am test -Dtest='UserImport*Test,SysUserServiceImpl*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: 角色删除、字典类型删除、委派策略、会话刷新的 SQL 次数与 N 无关（计数断言）。验证: athena run --covers AC2,AC3 -- mvn -q -o -pl quantum-biz-system -am test -Dtest='SysRoleServiceImpl*Test,SysDict*Test,RoleDelegation*Test,UserSessionInvalidation*Test,SysMenu*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC3: 菜单父链校验单条 CTE，仍防环。验证: 同 AC2
- AC4: MCP 用户加载缓存命中且代际变化后失效。验证: athena run --covers AC4 -- mvn -q -o -pl quantum-mcp -am test -Dtest='OAuthTokenService*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC5: 日志查询前缀匹配 + 默认时间范围；保留期清理分批 + 分布式锁。验证: athena run --covers AC5 -- mvn -q -o -pl quantum-biz-system -am test -Dtest='SysOperLog*Test,SysLoginLog*Test,LogRetention*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC6: mapper XML 无 `SELECT *`；批量删除接口 ids 上限 500；check*/查重用 exists。验证: athena run --covers AC6 -- mvn -q -o -pl quantum-biz-system,quantum-server -am test -Dtest='MapperSqlContractTest,ControllerInputLimitTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC7: 编译。验证: athena run --covers AC7 -- mvn -q -o -DskipTests compile

## 允许写集
quantum-biz-system/**、quantum-mcp/**、quantum-common/quantum-common-security/**、quantum-common/quantum-common-logging/**、quantum-server/src/test/**、deploy/init.sql（仅索引）

## 不做
pg_trgm；分区表；前端分页改造。

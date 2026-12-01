# Log — 2026-12-01-be-11-datascope-dept

- 2026-12-01 start: path=Refactor item=be-11-datascope-dept

## 2026-12-01 collect
- ff 合入 7 commit（含补修 24e8beb：sys_oper_log.oper_user_id 替代 matchUsername 开关，单一归属规则）
- VisibleUsers 保留，仅登录日志按用户名使用（D17）
- 响应体：RoleVO/SysFile/SysOperLog +deptId，SysOperLog +operUserId，SysUser -dataScope
- init.sql 新增 oper_user_id：与 be-12/be-13 schema 变更攒批，用户再导入一次
- 2026-12-01 review d13bd908: PASS (3 findings)
- 2026-12-01 shipped (evidence 52a0b78e071e, review d13bd908-4bf6-4f73-acc8-4fb5d300a10e)

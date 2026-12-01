# Log — 2026-12-01-be-1-p0-fixes

- 2026-12-01 start: path=Bugfix item=be-1-p0-fixes

## 2026-12-01 impl 派工
- 写者：Opus generator（用户裁定本会话全用 Opus，不用 codex；review 用独立 Opus 实例，偏离 models.md 异族规则，用户授权）
- worktree：/Users/mi_manchi/workspace/quantum/.worktrees/be-1
- 下一步：collect → 主仓复跑 AC → review

## 2026-12-01 collect
- 合入 9 commit（6 首轮 + 3 补修：用户列表含本人、SELF 部门树含本部门、嵌套 DataScope 恢复上下文）
- B1 机制：Service 显式 applyDataScope + DataScopeAspect(@Around) 上下文；无 dept 列的表经 VisibleUsers 子查询
- B3 实际现象：空集合生成 IN () → PG 语法错 500（非全量泄露）
- 待用户：Q1 角色列表数据范围语义（推荐不过滤，仅菜单权限）；Q2 日志按用户名关联（推荐维持）
- 工作区 application-dev.yml 为用户本地改动，不随本刀提交
- 2026-12-01 review e0fb4d84: CONCERNS (5 findings)
- 2026-12-01 shipped (evidence 5fd886f4933a, review e0fb4d84-d870-4601-910a-a957705f0abf)

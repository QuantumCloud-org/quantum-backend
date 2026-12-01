---
sprint: "2026-12-01-be-11-datascope-dept"
path: "Refactor"
created: "2026-12-01"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-11-datascope-dept"
base_commit: "98483c9"
review_ignore: []
---

# Design — 数据范围统一为「部门 + 角色」（D15 / D17）

## 背景
D15：范围只由角色决定；数据归属统一为 dept_id + create_by。be-7 已在 schema 加 sys_role.dept_id、sys_file.dept_id、sys_oper_log.dept_id，删 sys_user.data_scope。be-1 对无 dept 列的表用 VisibleUsers 子查询（创建人在范围内）作过渡；本刀改为直接按 dept_id。

## 方案
- 实体：SysRole、SysFile、SysOperLog 加 `deptId`；SysUser 删 `dataScope`；相关 DTO/VO 同步（角色 VO 返回 deptId 供前端展示可选）。
- 写入：新建角色、上传文件时 deptId 取当前登录用户 deptId（服务层统一设置，不信任请求体）；操作日志在 LogAspect 产生事件时记录操作人当时 deptId。
- 过滤：角色列表、文件列表、操作日志列表的 @DataScope 改为 `deptField = "dept_id"`、`userField = "create_by"`（日志为对应操作人字段），走 applyDataScope 统一路径；VisibleUsers 对这三表的使用移除；登录日志维持按用户名（D17）。若 VisibleUsers 再无调用方则删除。
- 登录解析：删除 UserDetailsServiceImpl.resolveFallbackUserScope 与对 user.getDataScope 的读取；无角色或角色未配范围 → SELF。
- 防越权：RoleDelegationPolicy 行为不变（非管理员不能分配超出自身范围的角色），补测试锁定。
- be-7 债务：SysDeptServiceImpl.selectDeptTree 无上下文时不 NPE（保持拒绝）。
- 备选：保留 VisibleUsers 子查询并额外加 dept_id 条件。否决：两套归属语义并存，违背 D15 单一规则。

## 验收标准
- AC1: 新建角色/上传文件写入创建人 deptId，请求体中的 deptId 被忽略。验证: athena run --covers AC1,AC4 -- mvn -q -o -pl quantum-biz-system -am test -Dtest='SysRoleServiceImplRoleMappingTest,SysFileServiceImplTest,RoleDelegation*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: 角色/文件/操作日志列表按 dept_id ∈ 可见部门过滤，SELF 按 create_by；ALL/超管不过滤。验证: athena run --covers AC2,AC5 -- mvn -q -o -pl quantum-common/quantum-common-orm,quantum-common/quantum-common-logging,quantum-biz-system -am test -Dtest='DataScopeListQueryTest,DataPermissionInterceptorTest,LogAspect*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC3: SysUser 无 dataScope 字段；登录解析无用户级兜底，无角色范围 → SELF。验证: athena run --covers AC3 -- mvn -q -o -pl quantum-biz-system -am test -Dtest='UserDetailsServiceImplDataScopeTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC4: RoleDelegationPolicy 防越权保持。验证: 同 AC1
- AC5: 操作日志写入操作人 deptId。验证: 同 AC2
- AC6: selectDeptTree 无上下文返回空且不抛异常。验证: athena run --covers AC6 -- mvn -q -o -pl quantum-biz-system -am test -Dtest=SysDeptServiceImplTest -Dsurefire.failIfNoSpecifiedTests=false
- AC7: 编译。验证: athena run --covers AC7 -- mvn -q -o -DskipTests compile

## 允许写集
quantum-biz-system/**、quantum-common/quantum-common-orm/**、quantum-common/quantum-common-logging/**、quantum-common/quantum-common-security/**、quantum-mcp/**（仅为编译适配）

## 不做
前端角色/文件页面展示 deptId（后续需要时另开）；文件去重（be-12）。

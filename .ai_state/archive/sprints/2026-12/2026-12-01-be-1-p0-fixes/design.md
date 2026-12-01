---
sprint: "2026-12-01-be-1-p0-fixes"
path: "Bugfix"
created: "2026-12-01"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-1-p0-fixes"
base_commit: "637bc95"
repro_test: ""
review_ignore: []
---

# Bugfix — P0 修复：DataScope/上传事务/空IN/ancestors/缓存提交后清除/部门刷新会话

## 当前行为
| # | 证据 | 现象 |
|---|---|---|
| B1 | quantum-common-orm `DataPermissionInterceptor.applyDataScope` 仅测试调用；`@DataScope` 9 处 | 部门/角色/文件/日志列表无数据权限过滤；仅用户列表靠 `restrictUserVisibility` 自实现 |
| B2 | `SysFileServiceImpl.java:44-73` upload/uploadBatch `@Transactional` | 存储 IO（≤50MB/200MB）全程占 DB 连接 |
| B3 | `SysUserServiceImpl.java:489-493` | `selectChildDeptIds` 为空时 `in()` 被忽略，返回全部可见用户（待复现） |
| B4 | `SysDeptMapper.xml:52-56` REPLACE；`SysDeptServiceImpl.java:115` `contains(id)` | ancestors 子串误替换；祖先判断子串误判；无 deleted 过滤 |
| B5 | `SysDictTypeServiceImpl.java:56-116`、`SysDictDataServiceImpl.java:68,93` | `@CacheEvict` 与 `@Transactional` 顺序不定，提交前清缓存，旧值可回写 24h |
| B6 | `SysDeptServiceImpl.java:57-188` | 部门增改删不发 `UserCacheRefreshEvent`，在线 `LoginUser.deptIds` 过期 |

## 期望行为
- B1 `@DataScope` 标注的查询按 DataScopeType（ALL/DEPT/DEPT_AND_CHILD/SELF/CUSTOM）过滤；用户列表改走同一机制，删除自实现。超管不过滤。
- B2 存储上传在事务外；DB 落库短事务；落库失败补偿删除已存文件。
- B3 子部门集合为空 → 结果为空。
- B4 ancestors 按前缀精确替换（`#{new} || substr(ancestors, length(#{old})+1)` 且 `ancestors = old OR ancestors LIKE old || ',%'`），带 deleted 过滤；祖先判断按逗号分段比较。
- B5 字典缓存在事务提交后清除（复用现有 `evictAfterCommit`）。
- B6 部门增改删提交后刷新受影响在线用户。

## 不变行为
- 超管看到全部数据。
- 文件上传成功路径返回体不变；存储失败不写库。
- 现有部门树、字典读取、用户导入导出接口契约不变。

## 方案
- B1 备选：(a) MyBatis-Flex 拦截器/切面在 `@DataScope` 方法上下文内自动给 QueryWrapper 加条件；(b) Service 内显式调用 `applyDataScope(wrapper, alias)`。选与现有 `DataScopeAspect`/上下文设计一致、调用方改动最少者，在 log.md 记选择理由；只留一种机制。
- B2 用已注入的 `PlatformTransactionManager`/TransactionTemplate 包落库段，去掉方法级 `@Transactional`。

## 验收标准
- AC1: B1 部门/角色/文件/操作日志/登录日志/用户列表按数据范围过滤，旧 `restrictUserVisibility` 删除。验证: athena run --covers AC1 -- mvn -q -pl quantum-common/quantum-common-orm,quantum-biz-system -am test -Dtest='DataScope*Test,DataPermissionInterceptorTest,UserDetailsServiceImplDataScopeTest,SysUserServiceImplSecurityTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: B2 存储调用发生时无活动事务；落库失败触发补偿删除。验证: athena run --covers AC2 -- mvn -q -pl quantum-biz-system -am test -Dtest=SysFileServiceImplTest -Dsurefire.failIfNoSpecifiedTests=false
- AC3: B3 空子部门集合返回空页。验证: 同 AC1 中 SysUserServiceImplSecurityTest
- AC4: B4 ancestors 替换与祖先判断不误伤相似前缀。验证: athena run --covers AC4 -- mvn -q -pl quantum-biz-system -am test -Dtest='SysDeptServiceImplTest,SysDeptMapper*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC5: B5 缓存清除注册为 afterCommit；B6 部门变更发布刷新事件。验证: athena run --covers AC5,AC6 -- mvn -q -pl quantum-biz-system -am test -Dtest='SysDict*Test,SysDeptServiceImplTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC6: B6 见 AC5。
- AC7: 编译通过（typecheck）。验证: athena run --covers AC7 -- mvn -q -DskipTests compile

## 允许写集
quantum-common/quantum-common-orm/**、quantum-common/quantum-common-security/**、quantum-biz-system/**

## 不做
schema / 唯一约束（be-7）；N+1 与索引（be-6）。

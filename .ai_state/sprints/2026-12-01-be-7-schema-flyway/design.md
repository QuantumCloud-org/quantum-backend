---
sprint: "2026-12-01-be-7-schema-flyway"
path: "System"
created: "2026-12-01"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-7-schema-flyway"
base_commit: "59f8f8b"
review_ignore: []
status: "paused"
resume_when: "用户导入新 init.sql 到开发库后做 AC7 运行时验证"
paused_stage: "impl"
---

# Design — init.sql 结构修正（无迁移；用户手动导入开发库）

## 背景
本项目是基础开发框架，无线上库（D2 作废）。`deploy/init.sql` 是唯一 schema 源。扫描 S3/S4/S5/S7/S8/#13 + be-1 review 债务。

## 方案
- init.sql 去掉 Navicat 痕迹中会误伤的部分（`OWNER TO admin` 改为不指定 owner；保留 DROP TABLE IF EXISTS 以便重复导入），种子数据保留。
- 唯一约束 → 部分唯一索引 `WHERE deleted = 0`：username、role_key、dict_type；并为代码已有 check*Unique 的语义补齐：role_name、(parent_id, menu_name)、(parent_id, dept_name)、phone / email（另加 `IS NOT NULL AND <> ''`）。
- 关联表 FK（D4）：sys_user_role(user_id→sys_user, role_id→sys_role)、sys_role_menu(role_id, menu_id)、sys_role_dept 若存在，均 ON DELETE CASCADE。
- NOT NULL + DEFAULT：deleted、version、status、create_time；D-001 login_location DEFAULT ''。
- 索引：补 sys_user_role(role_id)、sys_role_menu(menu_id)、sys_file(file_path)、sys_user(phone)、sys_user(email)（与上面部分唯一合并则不重复建）；删 idx_oper_log_status、idx_oper_log_business。
- sys_config 表：代码无实体、无引用（issue D-003）→ 从 init.sql 删除。
- 种子：部门 102 的 ancestors/parent_id 与存在的部门一致（S8）。
- `deploy/migrations/2026-11-18-sync-init-columns.sql` 核对已并入后删除；init.md 同步说明。
- 雪花 workerId（S7）：MyBatis-Flex 雪花按配置项读取 workerId/dataCenterId，application.yml 给出配置键与默认值，注释说明多实例需不同值。
- be-1 债务：SysFileServiceImpl 开启事务失败（CannotCreateTransactionException 等在进入回调前抛出）时补偿删除已存文件；DataPermissionInterceptor / VisibleUsers / applyVisibility 在缺少 DataPermissionContext 时 fail-closed（加 1=0），超管与系统逃生门仍由切面注入 ALL。
- 备选：保留全局唯一约束、在代码层做软删后改名（如 username 追加 #id）。否决：污染业务数据，且导出/审计看到被改的值。

## 验收标准
- AC1: migrations/ 目录删除，内容已在 init.sql；init.sql 无 sys_config、无 OWNER TO。验证: athena run --covers AC1,AC2,AC3 -- mvn -q -o -pl quantum-server -am test -Dtest=InitSqlContractTest -Dsurefire.failIfNoSpecifiedTests=false
- AC2: init.sql 中唯一性均为 `WHERE deleted = 0` 的部分唯一索引，覆盖上述 8 组；关联表 FK 存在；关键列 NOT NULL。验证: 同 AC1（InitSqlContractTest 对 init.sql 文本断言）
- AC3: 补齐 5 个索引，删除 2 个低选择性索引；种子部门 ancestors 与 parent 链一致（测试解析 INSERT 校验）。验证: 同 AC1
- AC4: 开启事务失败时已存文件被删除。验证: athena run --covers AC4 -- mvn -q -o -pl quantum-biz-system -am test -Dtest=SysFileServiceImplTest -Dsurefire.failIfNoSpecifiedTests=false
- AC5: 缺少数据权限上下文时列表查询 fail-closed。验证: athena run --covers AC5 -- mvn -q -o -pl quantum-common/quantum-common-orm,quantum-biz-system -am test -Dtest='DataPermissionInterceptorTest,DataScopeListQueryTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC6: 编译通过。验证: athena run --covers AC6 -- mvn -q -o -DskipTests compile
- AC7: 运行时：用户在开发库导入新 init.sql 后，主 agent 启动后端验证：软删除后重建同名用户/角色/字典类型成功；数据权限列表、上传接口正常。

## 允许写集
deploy/**、quantum-server/src/test/**、quantum-server/src/main/resources/application.yml、quantum-common/quantum-common-orm/**、quantum-biz-system/src/main/java/com/alpha/system/service/impl/SysFileServiceImpl.java、quantum-biz-system/src/main/java/com/alpha/system/support/**、quantum-biz-system/src/main/java/com/alpha/system/service/impl/SysUserServiceImpl.java、quantum-biz-system/src/test/**

## 不做
连接池/JDBC 参数（be-8）；N+1 与 SELECT *（be-6）；timestamptz（D3 延后）。

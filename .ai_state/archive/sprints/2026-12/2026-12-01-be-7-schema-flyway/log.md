# Log — 2026-12-01-be-7-schema-flyway

- 2026-12-01 start: path=System item=be-7-schema-flyway

## 2026-12-01 collect
- ff 合入 10 commit（含主 agent 清理 init.sql 的 Navicat 头（内网 IP/库名）与开发者 oper_log 种子）
- S7 workerId 未做：Flex 1.11.8 SnowFlakeIDKeyGenerator 不读配置，转 be-8 AC3
- md5 列为原有列且被写入，保留；be-12 AC5 删除
- SysDeptServiceImpl.selectDeptTree 无上下文 NPE（仍拒绝，不泄露）→ be-11 AC6
- AC7 待用户导入新 init.sql 后运行时验证
- 2026-12-01 review 40a71ddf: PASS (2 findings)
- 2026-12-01 paused at impl (head 98483c9956141ac58eab5ce6ed05f60979a2d7ae): resume when 用户导入新 init.sql 到开发库后做 AC7 运行时验证
- 2026-12-01 resumed at impl (head 2b81232dd67d495f1bed569c569f6d3324b383c5)

## 2026-12-01 runtime-verify (AC7)
- 用户导入 be-7 init.sql 并按 {bcrypt} 前缀重置 admin 密码；main@2b81232（含 be-11）构建，第二实例 :18081 关验证码 + file.local.base-path=/tmp
- 软删除后重建同名：dict_type / role / user 三类均 200
- 数据权限：SELF 用户 rv_user1 → 用户列表仅自己、部门树仅本部门、角色 0、文件仅自己上传的 1；admin 全量
- 上传：200，deptId=上传人部门，文件落盘 1 个
- 发现：pre-be-11 jar 的 SysUser.dataScope 与 be-7 schema 不匹配致用户列表 500（be-11 已修；be-7 review 关于 SELECT * 的判断不成立，Flex 列表查询显式列名）
- 发现：导入库缺 be-11 的 sys_oper_log.oper_user_id → 操作日志异步落库失败（业务不受影响）；随 be-12/be-13 合并 init.sql 再导入解决
- 环境：dev 默认 file.local.base-path=/opt/application 本机不可写（部署环境配置，非代码问题）
- 清理：rv_ 文件/用户/角色/字典类型已删除（软删除）
- 2026-12-01 review 76a7ae6a: PASS (2 findings)
- 2026-12-01 shipped (evidence 6694bb188be5, review 76a7ae6a-a08a-4f4c-aab0-d815465d9c1e)
